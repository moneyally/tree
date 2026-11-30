//! Admin rights, member permissions, exceptions and the group's look
//! (PROTOCOL.md 6.11.4; reference `ChatRightsEditActivity`,
//! `ChatUsersActivity`, `GroupColorActivity`). The values live in the group
//! settings (tree-core `group_rights.rs`), where every member's device
//! judges each commit; this module makes the changes and applies the
//! permissions to what members send, on the sending device and on every
//! receiving one.
//!
//! What a member's message needs (reference `TL_chatBannedRights`):
//!
//! | Message | Permission |
//! | --- | --- |
//! | text, location, contact, event | `send_plain` (+ `embed_links` with a link) |
//! | photo / video / file / music | `send_photos` / `send_videos` / `send_docs` / `send_audios` |
//! | voice / round video | `send_voices` / `send_roundvideos` |
//! | sticker, GIF | `send_stickers` |
//! | poll, checklist | `send_polls` |
//! | reaction | `send_reactions` |
//!
//! Location, contact and event under `send_plain`: 기준 소스에 없음 (the
//! reference app has no such permission for them; its server decides).

use tree_core::group_rights::{self, right, AdminEntry, Exception, Look};
use tree_core::MemberId;

use crate::messages::now;
use crate::payload::Payload;
use crate::{CommitOutcome, Error, Session};

/// The member permission a payload needs (`None`: none, e.g. plumbing,
/// votes, edits and deletions of one's own messages).
pub fn payload_right(p: &Payload) -> Option<&'static str> {
    Some(match p {
        Payload::Text { text, preview, .. } => {
            if preview.is_some() || has_link(text) {
                right::EMBED_LINKS
            } else {
                right::SEND_PLAIN
            }
        }
        Payload::File(f) => {
            if f.voice {
                right::SEND_VOICES
            } else if f.video_note {
                right::SEND_ROUNDVIDEOS
            } else if f.gif {
                right::SEND_STICKERS
            } else if f.mime.starts_with("image/") {
                right::SEND_PHOTOS
            } else if f.mime.starts_with("video/") {
                right::SEND_VIDEOS
            } else if f.mime.starts_with("audio/") {
                right::SEND_AUDIOS
            } else {
                right::SEND_DOCS
            }
        }
        Payload::Sticker { .. } => right::SEND_STICKERS,
        Payload::Poll(_) | Payload::Todo { .. } => right::SEND_POLLS,
        Payload::React { remove: false, .. } => right::SEND_REACTIONS,
        Payload::Location(_) | Payload::Contact { .. } | Payload::ChatEvent(_) => right::SEND_PLAIN,
        _ => return None,
    })
}

/// A link in a text (the reference's `embed_links` covers messages with links).
pub fn has_link(text: &str) -> bool {
    let t = text.to_ascii_lowercase();
    t.contains("http://") || t.contains("https://") || t.contains("www.") || t.contains("tree://")
}

/// One admin as the apps show it.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct AdminView {
    pub member: MemberId,
    pub rights: Vec<String>,
    pub title: Option<String>,
    pub by: Option<MemberId>,
    pub owner: bool,
    /// This device may edit it.
    pub editable: bool,
}

fn to_names(table: &[&'static str], m: u32) -> Vec<String> {
    group_rights::names(table, m).into_iter().map(str::to_string).collect()
}

fn to_mask(table: &[&str], names: &[String]) -> Result<u32, Error> {
    if let Some(bad) = names.iter().find(|n| !table.contains(&n.as_str())) {
        return Err(Error::Usage(format!("unknown right {bad}")));
    }
    let v: Vec<&str> = names.iter().map(String::as_str).collect();
    Ok(group_rights::mask(table, &v))
}

fn sha(s: &str) -> [u8; 32] {
    use sha2::{Digest, Sha256};
    Sha256::digest(s.as_bytes()).into()
}

fn accepted(o: CommitOutcome) -> Result<(), Error> {
    match o {
        CommitOutcome::Accepted { .. } => Ok(()),
        CommitOutcome::Lost => Err(crate::groups::changed_meanwhile()),
    }
}

impl Session {
    /// The admin rights this device holds in the group (empty: not an admin).
    pub fn my_admin_rights(&mut self, gid: &[u8]) -> Result<Vec<String>, Error> {
        let me = self.member_id();
        Ok(to_names(&right::ADMIN, self.group_settings(gid)?.admin_rights(&me)))
    }

    /// Whether this device holds admin right `r`.
    pub fn has_admin_right(&mut self, gid: &[u8], r: &str) -> Result<bool, Error> {
        let me = self.member_id();
        Ok(self.group_settings(gid)?.admin_has(&me, r))
    }

    /// The admins with their rights, titles and promoters.
    pub fn admins(&mut self, gid: &[u8]) -> Result<Vec<AdminView>, Error> {
        let s = self.group_settings(gid)?;
        let me = self.member_id();
        Ok(s.admins
            .iter()
            .map(|a| AdminView {
                member: *a,
                rights: to_names(&right::ADMIN, s.admin_rights(a)),
                title: s.admin_title(a).map(str::to_string),
                by: s.admin_entries.get(a).and_then(|e| e.by),
                owner: s.owner == Some(*a),
                editable: s.may_edit_admin(&me, a),
            })
            .collect())
    }

    /// Makes `member` an admin with `rights` and `title`, or changes them
    /// (reference "Save"). The owner may set only its own title and
    /// anonymity. Every device refuses rights the committer lacks.
    pub fn set_admin(&mut self, gid: &[u8], member: &MemberId, rights: &[String], title: Option<&str>) -> Result<(), Error> {
        let me = self.member_id();
        let mut s = self.group_settings(gid)?;
        if !self.group(gid)?.members().contains(member) {
            return Err(Error::Usage("not a member".into()));
        }
        if !s.may_edit_admin(&me, member) && !(member == &me && s.is_admin(&me)) {
            return Err(Error::Feature("NOT_ADMIN".into()));
        }
        let title = title.map(str::trim).filter(|t| !t.is_empty()).map(str::to_string);
        if title.as_ref().is_some_and(|t| t.chars().count() > group_rights::MAX_TITLE) {
            return Err(Error::Usage(format!("a title is at most {} characters", group_rights::MAX_TITLE)));
        }
        let mut mask = to_mask(&right::ADMIN, rights)?;
        if s.owner == Some(*member) {
            mask &= group_rights::mask(&right::ADMIN, &[right::ANONYMOUS]);
        } else if mask & !s.grantable(&me) != 0 {
            return Err(Error::Usage("an admin grants only rights it holds".into()));
        }
        let by = if s.is_admin(member) { s.admin_entries.get(member).and_then(|e| e.by) } else { Some(me) };
        if !s.admins.contains(member) {
            s.admins.push(*member);
        }
        s.restricted.remove(member);
        s.exceptions.remove(member);
        s.admin_entries.insert(*member, AdminEntry { rights: mask, title, by });
        accepted(self.change_group_settings(gid, &s)?)
    }

    /// The reference default rights for a new admin: what this device
    /// holds, without "Add New Admins" and "Remain Anonymous"
    /// (ChatRightsEditActivity.java:277-293).
    pub fn default_admin_rights(&mut self, gid: &[u8]) -> Result<Vec<String>, Error> {
        let mut v = self.my_admin_rights(gid)?;
        v.retain(|r| r != right::ADD_ADMINS && r != right::ANONYMOUS);
        Ok(v)
    }

    /// Dismisses an admin ("Dismiss Admin"); an admin may also step down.
    pub fn dismiss_admin(&mut self, gid: &[u8], member: &MemberId) -> Result<(), Error> {
        let me = self.member_id();
        let mut s = self.group_settings(gid)?;
        if s.owner == Some(*member) {
            return Err(Error::Usage("the owner is not dismissed; transfer ownership first".into()));
        }
        if member != &me && !s.may_edit_admin(&me, member) {
            return Err(Error::Feature("NOT_ADMIN".into()));
        }
        s.admins.retain(|a| a != member);
        s.admin_entries.remove(member);
        accepted(self.change_group_settings(gid, &s)?)
    }

    /// What members may not do (names of `right::MEMBER`).
    pub fn member_permissions_denied(&mut self, gid: &[u8]) -> Result<Vec<String>, Error> {
        Ok(to_names(&right::MEMBER, self.group_settings(gid)?.member_deny_mask()))
    }

    /// Sets what members may not do ("What can members of this group do?", `ban_users`).
    pub fn set_member_permissions(&mut self, gid: &[u8], denied: &[String]) -> Result<(), Error> {
        let mut s = self.group_settings(gid)?;
        s.member_deny = Some(to_mask(&right::MEMBER, denied)?);
        accepted(self.change_group_settings(gid, &s)?)
    }

    /// Members with exceptions: (member, denied, until; 0 = forever),
    /// including ones whose time is over (an admin lifts them).
    pub fn exceptions(&mut self, gid: &[u8]) -> Result<Vec<(MemberId, Vec<String>, i64)>, Error> {
        Ok(self.group_settings(gid)?.exceptions.iter().map(|(m, e)| (*m, to_names(&right::MEMBER, e.deny), e.until)).collect())
    }

    /// Restricts one member ("Add Exception"): `denied` on top of the
    /// group's, until `until` (0: forever). An empty list lifts it.
    pub fn set_exception(&mut self, gid: &[u8], member: &MemberId, denied: &[String], until: i64) -> Result<(), Error> {
        let mut s = self.group_settings(gid)?;
        if s.is_admin(member) {
            return Err(Error::Usage("an admin has no member exception".into()));
        }
        if !self.group(gid)?.members().contains(member) {
            return Err(Error::Usage("not a member".into()));
        }
        if until != 0 && until <= now() {
            return Err(Error::Usage("an exception ends in the future".into()));
        }
        let deny = to_mask(&right::MEMBER, denied)?;
        if deny == 0 {
            s.exceptions.remove(member);
        } else {
            s.exceptions.insert(*member, Exception { deny, until });
        }
        // Exceptions whose time is over go while we are at it.
        let t = now();
        s.exceptions.retain(|_, e| e.active(t));
        accepted(self.change_group_settings(gid, &s)?)
    }

    /// Whether member `who` may use permission `r` now.
    pub fn member_allowed(&mut self, gid: &[u8], who: &MemberId, r: &str) -> Result<bool, Error> {
        Ok(!self.group_settings(gid)?.member_denied(who, r, Some(now())))
    }

    /// The group's appearance.
    pub fn group_look(&mut self, gid: &[u8]) -> Result<Look, Error> {
        Ok(self.group_settings(gid)?.look.unwrap_or_default())
    }

    /// Sets the appearance (`change_info`).
    pub fn set_group_look(&mut self, gid: &[u8], look: Look) -> Result<(), Error> {
        look.check().map_err(Error::Usage)?;
        let mut s = self.group_settings(gid)?;
        s.look = Some(look).filter(|l| *l != Look::default());
        accepted(self.change_group_settings(gid, &s)?)
    }

    /// Whether `who` may use member permission `r` as members do (admins
    /// included: what members may, admins may too, as the reference shows
    /// an admin's switch on while members have it).
    pub(crate) fn as_member_allowed(&mut self, gid: &[u8], who: &MemberId, r: &str) -> Result<bool, Error> {
        let s = self.group_settings(gid)?;
        let t = now();
        let deny = s.member_deny_mask() | s.exceptions.get(who).filter(|e| e.active(t)).map_or(0, |e| e.deny);
        Ok(deny & group_rights::mask(&right::MEMBER, &[r]) == 0)
    }

    /// May `who` pin: one of two members, an admin or role with the pin
    /// right, or anyone while members may pin.
    pub(crate) fn may_pin_as(&mut self, gid: &[u8], who: &MemberId) -> Result<bool, Error> {
        if self.group(gid)?.members().len() <= 2 {
            return Ok(true);
        }
        Ok(self.group_settings(gid)?.may(who, tree_core::group_settings::perm::PIN) || self.as_member_allowed(gid, who, right::PIN_MESSAGES)?)
    }

    /// May `who` edit message `id` of another member: a channel post (not
    /// a comment) by an admin, and `who` holds "Edit Messages of Others".
    pub(crate) fn may_edit_post(&mut self, gid: &[u8], who: &MemberId, id: &str) -> Result<bool, Error> {
        let s = self.group_settings(gid)?;
        if !s.channel || !s.admin_has(who, right::EDIT_MESSAGES) {
            return Ok(false);
        }
        let Some(m) = self.client.message(gid, id)? else { return Ok(false) };
        let author = MemberId::from_hex(&m.sender);
        Ok(crate::channel::message_re(&m).is_none() && author.is_some_and(|a| s.is_admin(&a)))
    }

    /// A channel admin edits another admin's post (`edit_messages`).
    pub fn edit_post(&mut self, gid: &[u8], id: &str, text: &str) -> Result<(), Error> {
        let me = self.member_id();
        let own = self.client.message(gid, id)?.is_some_and(|m| m.sender == me.to_hex());
        if own {
            return self.edit(gid, id, text);
        }
        if !self.may_edit_post(gid, &me, id)? {
            return Err(Error::Feature("NOT_ADMIN".into()));
        }
        self.queue_payload(gid, &Payload::Edit { id: id.into(), text: text.into(), ents: Vec::new(), kb: None }, None, |s| {
            Ok(s.client.edit_message(gid, id, text, now(), None)?)
        })?;
        Ok(())
    }

    /// Sets the group photo (`change_info`): uploaded encrypted, its
    /// reference in the group settings. `None` removes it.
    pub fn set_group_photo(&mut self, gid: &[u8], bytes: Option<&[u8]>) -> Result<(), Error> {
        let mut look = self.group_look(gid)?;
        look.photo = match bytes {
            Some(b) => Some(self.upload_bot_picture(b)?),
            None => None,
        };
        self.set_group_look(gid, look)
    }

    /// The group photo, fetched once and kept on this device.
    pub fn group_photo(&mut self, gid: &[u8]) -> Result<Option<Vec<u8>>, Error> {
        let Some(r) = self.group_look(gid)?.photo else { return Ok(None) };
        let key = format!("gphoto/{}", hex::encode(gid));
        if let Some(c) = self.client.app_data(&key)? {
            if let Some((tag, bytes)) = c.split_first_chunk::<32>() {
                if *tag == sha(&r) {
                    return Ok(Some(bytes.to_vec()));
                }
            }
        }
        let bytes = self.bot_picture(&r)?;
        let mut c = sha(&r).to_vec();
        c.extend_from_slice(&bytes);
        self.client.set_app_data(&key, Some(&c))?;
        Ok(Some(bytes))
    }

    /// Whether `who`'s messages show as the group's ("Remain Anonymous").
    pub fn sender_anonymous(&mut self, gid: &[u8], who: &MemberId) -> Result<bool, Error> {
        Ok(self.group_settings(gid)?.admin_has(who, right::ANONYMOUS))
    }
}
