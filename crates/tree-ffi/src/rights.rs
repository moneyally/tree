//! Admin rights, member permissions, exceptions, the group's look, invite
//! link editing, topic icons and pins, channel post edits (wave 6b). Only
//! type conversions; the behaviour is in `tree_client::rights`,
//! `invites`, `topics`.

use tree_core::group_rights::{right, Look};

use crate::{member, unhex, InviteLinkInfo, JoinedViaInfo, TreeSession, R};

/// One admin: rights (names from `admin_right_names()`), custom title,
/// who promoted it, whether this device may edit it.
#[derive(Debug, Clone, uniffi::Record)]
pub struct AdminInfo {
    pub member: String,
    pub rights: Vec<String>,
    pub title: Option<String>,
    pub by: Option<String>,
    pub owner: bool,
    pub editable: bool,
}

/// A member's exception: permissions denied (names from
/// `member_right_names()`) until `until` (0: forever).
#[derive(Debug, Clone, uniffi::Record)]
pub struct ExceptionInfo {
    pub member: String,
    pub denied: Vec<String>,
    pub until: i64,
}

/// The group's appearance.
#[derive(Debug, Clone, uniffi::Record)]
pub struct GroupLook {
    pub name_color: Option<u8>,
    pub profile_color: Option<u8>,
    pub reply_emoji: Option<String>,
    pub profile_emoji: Option<String>,
    pub status_emoji: Option<String>,
    /// Whether a group photo is set (fetch it with `group_photo`).
    pub has_photo: bool,
}

impl From<Look> for GroupLook {
    fn from(l: Look) -> Self {
        GroupLook { has_photo: l.photo.is_some(), name_color: l.name_color, profile_color: l.profile_color, reply_emoji: l.reply_emoji, profile_emoji: l.profile_emoji, status_emoji: l.status_emoji }
    }
}

/// Admin right names, in the engine's order.
#[uniffi::export]
pub fn admin_right_names() -> Vec<String> {
    right::ADMIN.iter().map(|s| s.to_string()).collect()
}

/// Member permission names, in the engine's order.
#[uniffi::export]
pub fn member_right_names() -> Vec<String> {
    right::MEMBER.iter().map(|s| s.to_string()).collect()
}

/// The reference's topic icon colours (0xRRGGBB).
#[uniffi::export]
pub fn topic_colors() -> Vec<u32> {
    tree_client::topics::TOPIC_COLORS.to_vec()
}

fn link_info(id: String, l: tree_client::invites::InviteLink) -> InviteLinkInfo {
    InviteLinkInfo {
        requests: 0,
        id,
        name: l.name,
        link: l.link,
        expires_at: l.expires_at,
        max_uses: l.max_uses,
        created_at: l.created_at,
        approve: l.approve,
        uses: l.uses,
        revoked: l.revoked,
        primary: l.primary,
        joined: l.joined.into_iter().map(|j| JoinedViaInfo { account: j.account, at: j.at }).collect(),
    }
}

#[uniffi::export]
impl TreeSession {
    pub fn my_admin_rights(&self, group: String) -> R<Vec<String>> {
        Ok(self.s().my_admin_rights(&unhex(&group, "group")?)?)
    }

    pub fn default_admin_rights(&self, group: String) -> R<Vec<String>> {
        Ok(self.s().default_admin_rights(&unhex(&group, "group")?)?)
    }

    pub fn admins(&self, group: String) -> R<Vec<AdminInfo>> {
        Ok(self
            .s()
            .admins(&unhex(&group, "group")?)?
            .into_iter()
            .map(|a| AdminInfo { member: a.member.to_hex(), rights: a.rights, title: a.title, by: a.by.map(|b| b.to_hex()), owner: a.owner, editable: a.editable })
            .collect())
    }

    /// Promotes or edits an admin (rights and custom title).
    pub fn set_admin(&self, group: String, member_id: String, rights: Vec<String>, title: Option<String>) -> R<()> {
        Ok(self.s().set_admin(&unhex(&group, "group")?, &member(&member_id)?, &rights, title.as_deref())?)
    }

    pub fn dismiss_admin(&self, group: String, member_id: String) -> R<()> {
        Ok(self.s().dismiss_admin(&unhex(&group, "group")?, &member(&member_id)?)?)
    }

    pub fn member_permissions_denied(&self, group: String) -> R<Vec<String>> {
        Ok(self.s().member_permissions_denied(&unhex(&group, "group")?)?)
    }

    pub fn set_member_permissions(&self, group: String, denied: Vec<String>) -> R<()> {
        Ok(self.s().set_member_permissions(&unhex(&group, "group")?, &denied)?)
    }

    pub fn exceptions(&self, group: String) -> R<Vec<ExceptionInfo>> {
        Ok(self
            .s()
            .exceptions(&unhex(&group, "group")?)?
            .into_iter()
            .map(|(m, denied, until)| ExceptionInfo { member: m.to_hex(), denied, until })
            .collect())
    }

    /// Restricts one member (`denied` empty lifts it; `until` 0: forever).
    pub fn set_exception(&self, group: String, member_id: String, denied: Vec<String>, until: i64) -> R<()> {
        Ok(self.s().set_exception(&unhex(&group, "group")?, &member(&member_id)?, &denied, until)?)
    }

    pub fn group_look(&self, group: String) -> R<GroupLook> {
        Ok(self.s().group_look(&unhex(&group, "group")?)?.into())
    }

    pub fn set_group_look(&self, group: String, look: GroupLook) -> R<()> {
        let gid = unhex(&group, "group")?;
        let mut s = self.s();
        let photo = s.group_look(&gid)?.photo;
        let l = Look { name_color: look.name_color, profile_color: look.profile_color, reply_emoji: look.reply_emoji, profile_emoji: look.profile_emoji, status_emoji: look.status_emoji, photo };
        Ok(s.set_group_look(&gid, l)?)
    }

    /// Sets (or with null removes) the group photo.
    pub fn set_group_photo(&self, group: String, bytes: Option<Vec<u8>>) -> R<()> {
        Ok(self.s().set_group_photo(&unhex(&group, "group")?, bytes.as_deref())?)
    }

    pub fn group_photo(&self, group: String) -> R<Option<Vec<u8>>> {
        Ok(self.s().group_photo(&unhex(&group, "group")?)?)
    }

    // --- invite links ---

    pub fn edit_invite_link(&self, group: String, id: String, name: Option<String>, expires_at: i64, max_uses: u32, approve: bool) -> R<()> {
        Ok(self.s().edit_invite_link(&unhex(&group, "group")?, &id, name.as_deref(), expires_at, max_uses, approve)?)
    }

    pub fn delete_revoked_links(&self, group: String) -> R<()> {
        Ok(self.s().delete_revoked_links(&unhex(&group, "group")?)?)
    }

    pub fn primary_invite_link(&self, group: String) -> R<InviteLinkInfo> {
        let (id, l) = self.s().primary_invite_link(&unhex(&group, "group")?)?;
        Ok(link_info(id, l))
    }

    pub fn replace_primary_invite_link(&self, group: String) -> R<InviteLinkInfo> {
        let (id, l) = self.s().replace_primary_invite_link(&unhex(&group, "group")?)?;
        Ok(link_info(id, l))
    }

    // --- topics ---

    pub fn create_topic_with(&self, group: String, name: String, color: u32, icon: Option<String>) -> R<String> {
        Ok(self.s().create_topic_with(&unhex(&group, "group")?, &name, color, icon.as_deref())?)
    }

    pub fn edit_topic(&self, group: String, id: String, name: String, color: u32, icon: Option<String>) -> R<()> {
        Ok(self.s().edit_topic(&unhex(&group, "group")?, &id, &name, color, icon.as_deref())?)
    }

    pub fn pin_topic(&self, group: String, id: String, pinned: bool) -> R<()> {
        Ok(self.s().pin_topic(&unhex(&group, "group")?, &id, pinned)?)
    }

    pub fn hide_general_topic(&self, group: String, hidden: bool) -> R<()> {
        Ok(self.s().hide_general_topic(&unhex(&group, "group")?, hidden)?)
    }

    pub fn general_hidden(&self, group: String) -> R<bool> {
        Ok(self.s().general_hidden(&unhex(&group, "group")?)?)
    }

    pub fn delete_topic(&self, group: String, id: String) -> R<()> {
        Ok(self.s().delete_topic(&unhex(&group, "group")?, &id)?)
    }

    // --- channels ---

    /// Edits a post (one's own, or another admin's with "Edit Messages of Others").
    pub fn edit_post(&self, group: String, id: String, text: String) -> R<()> {
        Ok(self.s().edit_post(&unhex(&group, "group")?, &id, &text)?)
    }
}
