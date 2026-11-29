//! Group and channel management, wave 6 (PROTOCOL.md 6.11.3; reference
//! `ChatEditActivity`, `ChatUsersActivity`, `ChatReactionsEditActivity`,
//! `GigagroupConvert*`): description, ownership transfer, removed users,
//! hidden member list, allowed reactions, broadcast groups and deleting a
//! group for everyone.
//!
//! All of it lives in the group settings (MLS group context), so every
//! member's device holds the same values and checks them:
//!
//! * the description is at most 255 characters;
//! * the owner is an admin; only the owner hands ownership to another
//!   admin, or claims an ownerless group (tree-core `group.rs`);
//! * removed accounts are not added again (by invite or link approval)
//!   until an admin takes them off the list; removing also takes their
//!   devices out of the group;
//! * "hide members" is a display rule for the apps: every member's device
//!   still knows the MLS members (it hides nothing from a modified app);
//! * allowed reactions are checked when sent and when received;
//! * a broadcast group lets only admins send, and cannot go back;
//! * "delete for everyone": the owner (or, in an ownerless group, an admin)
//!   sends `dissolve`; every device hides the chat and drops what still
//!   arrives for it. The MLS group and the server mailbox stay until the
//!   members' devices leave (they do, quietly, on receipt).

use std::collections::BTreeSet;

use tree_core::MemberId;

use crate::payload::Payload;
use crate::{CommitOutcome, Error, Event, Session};

fn dissolved_key(gid: &[u8]) -> String {
    format!("dissolved/{}", hex::encode(gid))
}

impl Session {
    fn admin_only(&mut self, gid: &[u8]) -> Result<(), Error> {
        let me = self.member_id();
        if !self.group(gid)?.is_admin(&me) {
            return Err(Error::Feature("NOT_ADMIN".into()));
        }
        Ok(())
    }

    /// This device holds admin right `r` (`NOT_ADMIN` otherwise; every
    /// device checks it again, `group_rights::authorize`).
    fn need_right(&mut self, gid: &[u8], r: &str) -> Result<(), Error> {
        if !self.has_admin_right(gid, r)? {
            return Err(Error::Feature("NOT_ADMIN".into()));
        }
        Ok(())
    }

    fn lost(o: CommitOutcome) -> Result<(), Error> {
        match o {
            CommitOutcome::Lost => Err(Error::Usage("the group changed meanwhile; sync and try again".into())),
            _ => Ok(()),
        }
    }

    /// The group's description (admins; `None` or empty removes it).
    pub fn set_group_about(&mut self, gid: &[u8], about: Option<&str>) -> Result<(), Error> {
        // Admins with change_info, or members while it is allowed (authorize).
        let mut s = self.group_settings(gid)?;
        s.about = about.map(|a| a.trim().to_string()).filter(|a| !a.is_empty());
        Self::lost(self.change_group_settings(gid, &s)?)
    }

    /// The owner, if still a member.
    pub fn group_owner(&mut self, gid: &[u8]) -> Result<Option<MemberId>, Error> {
        let members = self.group(gid)?.members();
        Ok(self.group_settings(gid)?.owner_among(&members))
    }

    /// The owner gives ownership to another member (made an admin if it is
    /// not one). In an ownerless group an admin first takes it for itself.
    pub fn transfer_ownership(&mut self, gid: &[u8], to: MemberId) -> Result<(), Error> {
        self.admin_only(gid)?;
        let me = self.member_id();
        let members = self.group(gid)?.members();
        if !members.contains(&to) {
            return Err(Error::Usage("ownership goes to a member".into()));
        }
        let mut s = self.group_settings(gid)?;
        match s.owner_among(&members) {
            Some(o) if o != me => return Err(Error::Feature("NOT_OWNER".into())),
            None if to != me => {
                // Claim it first (one commit), then hand it over.
                s.owner = Some(me);
                Self::lost(self.change_group_settings(gid, &s)?)?;
                s = self.group_settings(gid)?;
            }
            _ => {}
        }
        if !s.admins.contains(&to) {
            s.admins.push(to);
        }
        s.owner = Some(to);
        Self::lost(self.change_group_settings(gid, &s)?)
    }

    /// Accounts removed for good.
    pub fn banned(&mut self, gid: &[u8]) -> Result<Vec<String>, Error> {
        Ok(self.group_settings(gid)?.banned.into_iter().collect())
    }

    pub(crate) fn is_banned(&mut self, gid: &[u8], account: &str) -> Result<bool, Error> {
        Ok(self.group_settings(gid)?.banned.contains(account))
    }

    /// Removes an account for good: its devices leave the group and it is
    /// not added again until [`Session::unban`].
    pub fn ban(&mut self, gid: &[u8], account: &str) -> Result<(), Error> {
        self.need_right(gid, tree_core::group_rights::right::BAN_USERS)?;
        let mut s = self.group_settings(gid)?;
        let devices: Vec<MemberId> = self.members(gid)?.into_iter().filter(|m| m.account.as_deref() == Some(account)).map(|m| m.id).collect();
        if devices.iter().any(|d| s.owner == Some(*d)) {
            return Err(Error::Usage("the owner cannot be removed".into()));
        }
        s.banned.insert(account.to_string());
        s.admins.retain(|a| !devices.contains(a));
        s.restricted.retain(|m, _| !devices.contains(m));
        s.member_roles.retain(|m, _| !devices.contains(m));
        Self::lost(self.change_group_settings(gid, &s)?)?;
        if !devices.is_empty() {
            Self::lost(self.remove(gid, &devices)?)?;
        }
        Ok(())
    }

    pub fn unban(&mut self, gid: &[u8], account: &str) -> Result<(), Error> {
        self.need_right(gid, tree_core::group_rights::right::BAN_USERS)?;
        let mut s = self.group_settings(gid)?;
        if !s.banned.remove(account) {
            return Ok(());
        }
        Self::lost(self.change_group_settings(gid, &s)?)
    }

    /// Apps show the member list to admins only (a display rule).
    pub fn set_hide_members(&mut self, gid: &[u8], hide: bool) -> Result<(), Error> {
        self.need_right(gid, tree_core::group_rights::right::BAN_USERS)?;
        let mut s = self.group_settings(gid)?;
        s.hide_members = hide;
        Self::lost(self.change_group_settings(gid, &s)?)
    }

    /// Only these reactions (`None`: all). An empty list is the same as
    /// releasing `chat.reactions` and is refused here; release it instead.
    pub fn set_allowed_reactions(&mut self, gid: &[u8], allowed: Option<Vec<String>>) -> Result<(), Error> {
        self.need_right(gid, tree_core::group_rights::right::CHANGE_INFO)?;
        if allowed.as_ref().is_some_and(|a| a.is_empty()) {
            return Err(Error::Usage("no reactions at all: release chat.reactions".into()));
        }
        let mut s = self.group_settings(gid)?;
        s.reactions = allowed.map(|a| {
            let mut seen = BTreeSet::new();
            a.into_iter().filter(|e| seen.insert(e.clone())).collect()
        });
        Self::lost(self.change_group_settings(gid, &s)?)
    }

    pub(crate) fn reaction_allowed(&mut self, gid: &[u8], emoji: &str) -> Result<bool, Error> {
        Ok(self.group_settings(gid)?.reaction_allowed(emoji))
    }

    /// Makes the group a broadcast group: only admins send from now on.
    /// There is no way back (reference "Convert to Broadcast Group").
    pub fn make_broadcast(&mut self, gid: &[u8]) -> Result<(), Error> {
        self.need_right(gid, tree_core::group_rights::right::CHANGE_INFO)?;
        let mut s = self.group_settings(gid)?;
        if s.channel {
            return Err(Error::Usage("a channel already lets only admins post".into()));
        }
        s.broadcast = true;
        Self::lost(self.change_group_settings(gid, &s)?)
    }

    /// Deletes the group for everyone (the owner; an admin if there is no owner).
    pub fn dissolve_group(&mut self, gid: &[u8]) -> Result<(), Error> {
        self.admin_only(gid)?;
        let me = self.member_id();
        if self.group_owner(gid)?.is_some_and(|o| o != me) {
            return Err(Error::Feature("NOT_OWNER".into()));
        }
        self.send_payload(gid, &Payload::Dissolve)?;
        self.client.set_app_data(&dissolved_key(gid), Some(b"1"))?;
        self.delete_chat(gid, false)?;
        Ok(())
    }

    /// The group was deleted for everyone: this device no longer shows it.
    pub fn is_dissolved(&self, gid: &[u8]) -> Result<bool, Error> {
        Ok(self.client.app_data(&dissolved_key(gid))?.is_some())
    }

    pub(crate) fn on_dissolve(&mut self, gid: &[u8], from: MemberId, events: &mut Vec<Event>) -> Result<(), Error> {
        let s = self.group_settings(gid)?;
        let members = self.group(gid)?.members();
        let allowed = match s.owner_among(&members) {
            Some(o) => o == from,
            None => s.is_admin(&from),
        };
        if !allowed {
            events.push(Event::Dropped { reason: "only the owner deletes the group for everyone".into() });
            return Ok(());
        }
        self.client.set_app_data(&dissolved_key(gid), Some(b"1"))?;
        self.delete_chat(gid, false)?;
        events.push(Event::Dissolved { group: gid.to_vec(), by: from });
        Ok(())
    }
}
