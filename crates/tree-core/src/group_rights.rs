//! Admin rights, member permissions and their commit rules (PROTOCOL.md
//! 6.11.4; reference `ChatRightsEditActivity`, `ChatUsersActivity`,
//! `TL_chatAdminRights`, `TL_chatBannedRights`).
//!
//! Everything here is part of the group settings (the MLS group context
//! extension), so every member's device holds the same values, and every
//! device judges each commit by [`authorize`] against the settings before
//! it: a commit that changes something its committer may not change is
//! refused by all of them, whatever the committer's app showed.
//!
//! * Admin rights: one bit per right ([`right::ADMIN`], the reference's
//!   names). An admin without an entry (groups made before this wave) has
//!   every right but "remain anonymous"; the owner always has every right.
//!   An admin grants only rights it holds itself, and edits only admins it
//!   promoted (or any, as the owner) — the reference's `can_edit`.
//! * Member permissions ("What can members of this group do?"): bits of
//!   [`right::MEMBER`] that members may not use. Absent: the defaults
//!   [`DEFAULT_MEMBER_DENY`]. Admins are never held back by them.
//! * Exceptions: per member, more bits denied, until a time (0: forever).
//!   For commit rules (who may change what) an exception counts whatever
//!   its time, so every device judges a commit the same whatever its clock;
//!   for messages the time counts.

use std::collections::BTreeMap;

use serde::{Deserialize, Serialize};

use crate::group::MemberId;
use crate::group_settings::GroupSettings;

/// Right names, in bit order. Bits are fixed forever; new rights go at the end.
pub mod right {
    // Admin rights (TL_chatAdminRights).
    pub const CHANGE_INFO: &str = "change_info";
    pub const POST_MESSAGES: &str = "post_messages";
    pub const EDIT_MESSAGES: &str = "edit_messages";
    pub const DELETE_MESSAGES: &str = "delete_messages";
    pub const BAN_USERS: &str = "ban_users";
    pub const INVITE_USERS: &str = "invite_users";
    pub const PIN_MESSAGES: &str = "pin_messages";
    pub const MANAGE_RANKS: &str = "manage_ranks";
    pub const MANAGE_WELCOME: &str = "manage_welcome_messages";
    pub const MANAGE_CALL: &str = "manage_call";
    pub const ADD_ADMINS: &str = "add_admins";
    pub const ANONYMOUS: &str = "anonymous";
    pub const MANAGE_TOPICS: &str = "manage_topics";
    /// Channel stories (reference `ChannelManageStories`:
    /// `EditAdminPostStories`, `EditAdminEditStories`, `EditAdminDeleteStories`;
    /// TL_chatAdminRights `post_stories`, `edit_stories`, `delete_stories`).
    pub const POST_STORIES: &str = "post_stories";
    pub const EDIT_STORIES: &str = "edit_stories";
    pub const DELETE_STORIES: &str = "delete_stories";
    /// Admin rights in bit order.
    pub const ADMIN: [&str; 16] = [
        CHANGE_INFO, POST_MESSAGES, EDIT_MESSAGES, DELETE_MESSAGES, BAN_USERS, INVITE_USERS, PIN_MESSAGES,
        MANAGE_RANKS, MANAGE_WELCOME, MANAGE_CALL, ADD_ADMINS, ANONYMOUS, MANAGE_TOPICS, POST_STORIES,
        EDIT_STORIES, DELETE_STORIES,
    ];

    // Member permissions (TL_chatBannedRights).
    pub const SEND_PLAIN: &str = "send_plain";
    pub const SEND_PHOTOS: &str = "send_photos";
    pub const SEND_VIDEOS: &str = "send_videos";
    pub const SEND_DOCS: &str = "send_docs";
    pub const SEND_AUDIOS: &str = "send_audios";
    pub const SEND_VOICES: &str = "send_voices";
    pub const SEND_ROUNDVIDEOS: &str = "send_roundvideos";
    pub const SEND_STICKERS: &str = "send_stickers";
    pub const SEND_POLLS: &str = "send_polls";
    pub const EMBED_LINKS: &str = "embed_links";
    pub const SEND_REACTIONS: &str = "send_reactions";
    pub const EDIT_RANK: &str = "edit_rank";
    /// Member permissions in bit order (`invite_users`, `pin_messages`,
    /// `change_info` and `manage_topics` are shared names).
    pub const MEMBER: [&str; 16] = [
        SEND_PLAIN, SEND_PHOTOS, SEND_VIDEOS, SEND_DOCS, SEND_AUDIOS, SEND_VOICES, SEND_ROUNDVIDEOS,
        SEND_STICKERS, SEND_POLLS, EMBED_LINKS, SEND_REACTIONS, INVITE_USERS, PIN_MESSAGES, EDIT_RANK,
        CHANGE_INFO, MANAGE_TOPICS,
    ];
    /// The media group of the reference's "Send Media" (ChatRightsEditActivity.java:1452).
    pub const MEDIA: [&str; 10] = [
        SEND_PHOTOS, SEND_VIDEOS, SEND_DOCS, SEND_AUDIOS, SEND_VOICES, SEND_ROUNDVIDEOS, SEND_STICKERS,
        SEND_POLLS, EMBED_LINKS, SEND_REACTIONS,
    ];
}

/// Longest admin title (reference `MAX_RANK_LENGTH`, ChatRightsEditActivity.java:1736).
pub const MAX_TITLE: usize = 16;
/// Admin entries per group.
pub const MAX_ADMIN_ENTRIES: usize = 50;
/// Member exceptions per group.
pub const MAX_EXCEPTIONS: usize = 50;

/// Bit mask of rights from `table`.
pub fn mask(table: &[&str], names: &[&str]) -> u32 {
    names.iter().filter_map(|n| table.iter().position(|t| t == n)).fold(0, |m, i| m | (1 << i))
}

/// Names of the bits of `m` in `table` (unknown bits are left out).
pub fn names(table: &[&'static str], m: u32) -> Vec<&'static str> {
    table.iter().enumerate().filter(|(i, _)| m & (1 << i) != 0).map(|(_, n)| *n).collect()
}

fn bit(table: &[&str], name: &str) -> u32 {
    table.iter().position(|t| *t == name).map_or(0, |i| 1 << i)
}

/// Every admin right.
pub const ALL_ADMIN: u32 = (1 << right::ADMIN.len()) - 1;
/// Every member permission.
pub const ALL_MEMBER: u32 = (1 << right::MEMBER.len()) - 1;

/// What members may not do when the admins never set it: pin, change the
/// group info, create topics and edit their own tags stay with admins (the
/// rules before this wave). Reference defaults come from its server
/// (기준 소스에 없음); these keep what groups already had.
pub fn default_member_deny() -> u32 {
    mask(&right::MEMBER, &[right::PIN_MESSAGES, right::CHANGE_INFO, right::MANAGE_TOPICS, right::EDIT_RANK])
}

/// One admin's rights, title and who promoted it.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct AdminEntry {
    /// Bits of [`right::ADMIN`].
    #[serde(rename = "r")]
    pub rights: u32,
    /// Custom title ("Custom title", at most [`MAX_TITLE`] characters).
    #[serde(rename = "t", default, skip_serializing_if = "Option::is_none")]
    pub title: Option<String>,
    /// Who promoted it (only it and the owner edit this admin).
    #[serde(rename = "b", default, skip_serializing_if = "Option::is_none")]
    pub by: Option<MemberId>,
}

/// A member's exception: more permissions denied, until a time.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Exception {
    /// Bits of [`right::MEMBER`] denied to this member.
    #[serde(rename = "d")]
    pub deny: u32,
    /// Unix seconds; 0: forever ("Forever", UserRestrictionsUntilForever).
    #[serde(rename = "u", default)]
    pub until: i64,
}

impl Exception {
    pub fn active(&self, now: i64) -> bool {
        self.until == 0 || self.until > now
    }
}

/// Group appearance (reference `GroupColorActivity` / `ChannelColorActivity`):
/// colour indexes of the reference's peer colours and plain emoji.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct Look {
    /// Name and reply colour (index into the peer colours, 0..=20).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub name_color: Option<u8>,
    /// Profile cover colour (index into the profile colours, 0..=15).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub profile_color: Option<u8>,
    /// "Reply Logo": an emoji drawn on replies' backgrounds.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub reply_emoji: Option<String>,
    /// "Profile Logo": an emoji drawn on the profile cover.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub profile_emoji: Option<String>,
    /// "Emoji Status" next to the name.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub status_emoji: Option<String>,
    /// The group photo ("Set Photo or Video"): an encrypted attachment
    /// reference `id.key.size.sha256.v`; members fetch and check it.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub photo: Option<String>,
}

impl Look {
    pub fn check(&self) -> Result<(), String> {
        if self.name_color.is_some_and(|c| c > 20) || self.profile_color.is_some_and(|c| c > 15) {
            return Err("look colours are 0..=20 (name) and 0..=15 (profile)".into());
        }
        for e in [&self.reply_emoji, &self.profile_emoji, &self.status_emoji].into_iter().flatten() {
            if e.is_empty() || e.len() > 32 || e.chars().any(char::is_control) {
                return Err("a look emoji is 1 to 32 bytes".into());
            }
        }
        if self.photo.as_ref().is_some_and(|p| p.is_empty() || p.len() > 256 || !p.bytes().all(|b| b.is_ascii_alphanumeric() || b"-_.=+/".contains(&b))) {
            return Err("a group photo is an attachment reference".into());
        }
        Ok(())
    }
}

impl GroupSettings {
    /// The admin rights `m` holds (0: not an admin).
    pub fn admin_rights(&self, m: &MemberId) -> u32 {
        if !self.is_admin(m) {
            return 0;
        }
        let entry = self.admin_entries.get(m);
        if self.owner == Some(*m) {
            // The owner holds every right; anonymity is its own choice.
            let anon = bit(&right::ADMIN, right::ANONYMOUS);
            return (ALL_ADMIN & !anon) | entry.map_or(0, |e| e.rights & anon);
        }
        match entry {
            Some(e) => e.rights & ALL_ADMIN,
            None => ALL_ADMIN & !bit(&right::ADMIN, right::ANONYMOUS),
        }
    }

    /// The rights `m` may grant: its own; the owner every right.
    pub fn grantable(&self, m: &MemberId) -> u32 {
        if self.owner == Some(*m) && self.is_admin(m) {
            ALL_ADMIN
        } else {
            self.admin_rights(m)
        }
    }

    /// Whether admin `m` holds admin right `r`.
    pub fn admin_has(&self, m: &MemberId, r: &str) -> bool {
        let b = bit(&right::ADMIN, r);
        b != 0 && self.admin_rights(m) & b != 0
    }

    /// The members' denied permissions (the defaults while never set).
    pub fn member_deny_mask(&self) -> u32 {
        self.member_deny.unwrap_or_else(default_member_deny)
    }

    /// Whether `m` is held back from member permission `r` at `now`
    /// (`None`: any exception counts, whatever its time — for commit
    /// rules). Admins never are. `embed_links` also needs `send_plain`.
    pub fn member_denied(&self, m: &MemberId, r: &str, now: Option<i64>) -> bool {
        if self.is_admin(m) {
            return false;
        }
        let deny = self.member_deny_mask()
            | self.exceptions.get(m).filter(|e| now.is_none_or(|t| e.active(t))).map_or(0, |e| e.deny);
        let b = bit(&right::MEMBER, r);
        let plain = bit(&right::MEMBER, right::SEND_PLAIN);
        deny & b != 0 || (r == right::EMBED_LINKS && deny & plain != 0)
    }

    /// The admin title of `m`, if it has one.
    pub fn admin_title(&self, m: &MemberId) -> Option<&str> {
        self.admin_entries.get(m).and_then(|e| e.title.as_deref()).filter(|_| self.is_admin(m))
    }

    /// May `by` edit admin `target` (its rights, title, or dismiss it)?
    /// The owner edits every admin but itself; others with `add_admins`
    /// edit the admins they promoted (reference `can_edit`).
    pub fn may_edit_admin(&self, by: &MemberId, target: &MemberId) -> bool {
        if self.owner == Some(*target) {
            return by == target;
        }
        if self.owner == Some(*by) {
            return true;
        }
        self.admin_has(by, right::ADD_ADMINS)
            && (!self.is_admin(target) || self.admin_entries.get(target).is_some_and(|e| e.by == Some(*by)))
    }

    /// Limits of the fields of this module.
    pub fn check_rights(&self) -> Result<(), String> {
        if self.admin_entries.len() > MAX_ADMIN_ENTRIES {
            return Err(format!("at most {MAX_ADMIN_ENTRIES} admin entries"));
        }
        for e in self.admin_entries.values() {
            if e.title.as_ref().is_some_and(|t| t.chars().count() > MAX_TITLE || t.chars().any(char::is_control)) {
                return Err(format!("an admin title is at most {MAX_TITLE} characters"));
            }
        }
        if self.exceptions.len() > MAX_EXCEPTIONS {
            return Err(format!("at most {MAX_EXCEPTIONS} member exceptions"));
        }
        if self.exceptions.keys().any(|m| self.admins.contains(m)) {
            return Err("an admin has no member exception".into());
        }
        if let Some(l) = &self.look {
            l.check()?;
        }
        Ok(())
    }
}

/// The parts of the settings, by who may change them.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum Part {
    /// Name, description, appearance (`change_info`; members too while not denied).
    Info,
    /// Other group settings: features, reactions, broadcast, community (`change_info`).
    Settings,
    /// Removed users, restrictions, exceptions, member permissions, slow
    /// mode, hidden members (`ban_users`).
    Bans,
    /// Roles and who holds them (`manage_ranks`).
    Ranks,
}

/// Feature keys the reference keeps on the Permissions screen (ban_users).
const BAN_FEATURES: [&str; 2] = ["chat.slow_mode", "chat.restrict"];

/// Decides whether `by` may make the settings change `before` -> `after`.
/// Both are as they read for the members after the commit (`members`), so
/// that entries dropped with a removed member are not counted as changes.
/// Ownership has its own rules (`group.rs`); this judges everything else.
pub fn authorize(before: &GroupSettings, after: &GroupSettings, by: &MemberId, members: &[MemberId]) -> Result<(), String> {
    let b = before.clone().only_members(members);
    let a = after.clone().effective().only_members(members);
    if a == b {
        return Ok(());
    }
    let admin = before.is_admin(by);
    let need = |ok: bool, what: &str| if ok { Ok(()) } else { Err(format!("{what} needs a right the committer lacks")) };

    // Admins: added, dismissed, or their rights or titles changed.
    let mut touched: Vec<MemberId> = Vec::new();
    for m in a.admins.iter().chain(b.admins.iter()) {
        let changed = a.admins.contains(m) != b.admins.contains(m) || a.admin_entries.get(m) != b.admin_entries.get(m);
        if changed && !touched.contains(m) {
            touched.push(*m);
        }
    }
    for m in a.admin_entries.keys().chain(b.admin_entries.keys()) {
        if a.admin_entries.get(m) != b.admin_entries.get(m) && !touched.contains(m) {
            touched.push(*m);
        }
    }
    if !admin && !touched.is_empty() {
        return Err("only an admin may change the admins".into());
    }
    let owner_claim = |m: &MemberId| before.owner_among(members).is_none() && a.owner == Some(*m) && m == by;
    for m in &touched {
        // The ownership rules cover the owner's own entry and a transfer.
        if a.owner == Some(*m) {
            if b.owner == Some(*m) {
                if m == by {
                    continue;
                }
                return Err("only the owner edits the owner".into());
            }
            if before.owner == Some(*by) || owner_claim(m) {
                continue;
            }
        }
        if m == by && b.is_admin(m) && !a.is_admin(m) {
            // An admin may step down itself (reference: leaving the admins).
            continue;
        }
        if m == by && a.is_admin(m) && b.is_admin(m) && only_anonymity_changed(&b, &a, m) {
            continue;
        }
        if !before.may_edit_admin(by, m) {
            return Err("only the owner, or the admin who promoted it, edits an admin".into());
        }
        // An admin grants only what it holds itself.
        let granted = a.admin_rights(m);
        if granted & !before.grantable(by) != 0 {
            return Err("an admin grants only rights it holds".into());
        }
        // A new admin's promoter is the committer.
        if !b.is_admin(m) && a.is_admin(m) && a.admin_entries.get(m).is_some_and(|e| e.by.is_some_and(|x| x != *by)) {
            return Err("a new admin names its promoter".into());
        }
    }

    // The rest, part by part, with the admin fields set equal.
    let mut rest_a = a.clone();
    rest_a.admins = b.admins.clone();
    rest_a.admin_entries = b.admin_entries.clone();
    rest_a.owner = b.owner;
    let mut parts: Vec<Part> = Vec::new();
    let mut probe = b.clone();
    macro_rules! part {
        ($p:expr, $($f:ident),+) => {
            if $(rest_a.$f != probe.$f)||+ {
                parts.push($p);
                $(probe.$f = rest_a.$f.clone();)+
            }
        };
    }
    part!(Part::Info, name, about, look);
    part!(Part::Bans, banned, restricted, exceptions, member_deny, hide_members);
    part!(Part::Ranks, roles, member_roles);
    // Features: the Permissions ones are bans, the others settings.
    let keys: std::collections::BTreeSet<&String> = rest_a.features.keys().chain(probe.features.keys()).collect();
    let mut feature_parts = Vec::new();
    for k in keys {
        if rest_a.features.get(k) != probe.features.get(k) {
            feature_parts.push(if BAN_FEATURES.contains(&k.as_str()) { Part::Bans } else { Part::Settings });
        }
    }
    parts.extend(feature_parts);
    probe.features = rest_a.features.clone();
    // Anything else (reactions, broadcast, community, newer fields) is a setting.
    if probe != rest_a {
        parts.push(Part::Settings);
    }

    // Ranks: a member may change its own roles while `edit_rank` is not
    // denied; else `manage_ranks`.
    let own_ranks_only = || {
        rest_a.roles == b.roles
            && rest_a.member_roles.keys().chain(b.member_roles.keys()).all(|m| m == by || rest_a.member_roles.get(m) == b.member_roles.get(m))
    };
    for p in parts {
        match p {
            Part::Info => need(before.admin_has(by, right::CHANGE_INFO) || (!admin && !before.member_denied(by, right::CHANGE_INFO, None)), "changing the group info")?,
            Part::Settings => need(before.admin_has(by, right::CHANGE_INFO), "changing the group settings")?,
            Part::Bans => need(before.admin_has(by, right::BAN_USERS), "changing permissions or removed users")?,
            Part::Ranks => need(
                before.admin_has(by, right::MANAGE_RANKS) || (!admin && own_ranks_only() && !before.member_denied(by, right::EDIT_RANK, None)),
                "changing member tags",
            )?,
        }
    }
    Ok(())
}

fn only_anonymity_changed(b: &GroupSettings, a: &GroupSettings, m: &MemberId) -> bool {
    let anon = bit(&right::ADMIN, right::ANONYMOUS);
    let rb = b.admin_rights(m);
    let ra = a.admin_rights(m);
    let (eb, ea) = (b.admin_entries.get(m), a.admin_entries.get(m));
    (rb & !anon) == (ra & !anon) && eb.and_then(|e| e.title.clone()) == ea.and_then(|e| e.title.clone())
}

/// Map type of the admin entries (for the settings struct).
pub type AdminEntries = BTreeMap<MemberId, AdminEntry>;
/// Map type of the exceptions.
pub type Exceptions = BTreeMap<MemberId, Exception>;

#[cfg(test)]
mod tests {
    use super::right::*;
    use super::*;
    use crate::group_settings::ChatSetting;

    fn id(b: u8) -> MemberId {
        MemberId([b; 32])
    }

    /// Owner 1, admins 2 (all rights, no entry), 3 (change_info only, by 1),
    /// 4 (add_admins + change_info + pin, by 1); members 5, 6.
    fn base() -> (GroupSettings, Vec<MemberId>) {
        let mut s = GroupSettings { admins: vec![id(1), id(2), id(3), id(4)], owner: Some(id(1)), ..Default::default() };
        s.admin_entries.insert(id(3), AdminEntry { rights: mask(&ADMIN, &[CHANGE_INFO]), title: None, by: Some(id(1)) });
        s.admin_entries.insert(id(4), AdminEntry { rights: mask(&ADMIN, &[ADD_ADMINS, CHANGE_INFO, PIN_MESSAGES]), title: Some("mod".into()), by: Some(id(1)) });
        (s, (1..=6).map(id).collect())
    }

    #[test]
    fn rights_and_defaults() {
        let (s, m) = base();
        assert!(s.check(&m).is_ok());
        assert_eq!(s.admin_rights(&id(1)), ALL_ADMIN & !mask(&ADMIN, &[ANONYMOUS]), "owner: all but anonymity");
        assert!(s.admin_has(&id(2), BAN_USERS) && !s.admin_has(&id(2), ANONYMOUS), "no entry: all but anonymity");
        assert!(s.admin_has(&id(3), CHANGE_INFO) && !s.admin_has(&id(3), PIN_MESSAGES));
        assert!(!s.admin_has(&id(5), CHANGE_INFO), "members hold no admin right");
        assert!(s.may(&id(4), crate::group_settings::perm::PIN) && !s.may(&id(3), crate::group_settings::perm::PIN));
        // Members: defaults deny pin, info, topics, own tags; sending is allowed.
        assert!(s.member_denied(&id(5), PIN_MESSAGES, Some(0)) && !s.member_denied(&id(5), SEND_PHOTOS, Some(0)));
        assert!(!s.member_denied(&id(3), PIN_MESSAGES, Some(0)), "admins never");
        let mut e = s.clone();
        e.member_deny = Some(mask(&MEMBER, &[SEND_PLAIN]));
        assert!(e.member_denied(&id(5), EMBED_LINKS, Some(0)), "links need text");
        assert!(!e.member_denied(&id(5), PIN_MESSAGES, Some(0)), "explicit: only what is set");
        e.exceptions.insert(id(6), Exception { deny: mask(&MEMBER, &[SEND_VOICES]), until: 100 });
        assert!(e.member_denied(&id(6), SEND_VOICES, Some(99)) && !e.member_denied(&id(6), SEND_VOICES, Some(100)));
        assert!(e.member_denied(&id(6), SEND_VOICES, None), "commit rules: whatever the time");
        assert_eq!(e.admin_title(&id(4)), Some("mod"));
        // Adds follow invite_users.
        assert!(e.may_add(&id(5)));
        e.exceptions.insert(id(5), Exception { deny: mask(&MEMBER, &[INVITE_USERS]), until: 0 });
        assert!(!e.may_add(&id(5)) && e.may_add(&id(3)), "admins add while members may");
        // Limits.
        let mut bad = s.clone();
        bad.admin_entries.get_mut(&id(4)).unwrap().title = Some("x".repeat(MAX_TITLE + 1));
        assert!(bad.check(&m).is_err());
        let mut bad = s.clone();
        bad.exceptions.insert(id(2), Exception { deny: 1, until: 0 });
        assert!(bad.check(&m).is_err(), "no exception for an admin");
        let mut bad = s.clone();
        bad.look = Some(Look { name_color: Some(21), ..Default::default() });
        assert!(bad.check(&m).is_err());
        // Round trip, and older settings carry none of it.
        let enc = s.encode().unwrap();
        assert_eq!(GroupSettings::decode(&enc).unwrap(), s);
        assert!(!String::from_utf8(GroupSettings { admins: vec![id(1)], ..Default::default() }.encode().unwrap()).unwrap().contains("admin_rights"));
    }

    #[test]
    fn who_may_change_what() {
        let (s, m) = base();
        let ok = |a: &GroupSettings, by: u8| authorize(&s, a, &id(by), &m).is_ok();
        // Info: change_info admins; members only while not denied.
        let mut renamed = s.clone();
        renamed.name = Some("new".into());
        assert!(ok(&renamed, 1) && ok(&renamed, 2) && ok(&renamed, 3));
        assert!(!ok(&renamed, 5), "members: change_info denied by default");
        let mut open = s.clone();
        open.member_deny = Some(0);
        let mut open_renamed = open.clone();
        open_renamed.name = Some("new".into());
        assert!(authorize(&open, &open_renamed, &id(5), &m).is_ok(), "members may change info when allowed");
        let mut open_feature = open.clone();
        open_feature.features.insert("chat.media".into(), ChatSetting { applied: false, option: None });
        assert!(authorize(&open, &open_feature, &id(5), &m).is_err(), "but no other setting");
        // Bans: ban_users only.
        let mut banned = s.clone();
        banned.banned.insert("acct".into());
        assert!(ok(&banned, 2) && !ok(&banned, 3) && !ok(&banned, 4));
        let mut slow = s.clone();
        slow.features.insert("chat.slow_mode".into(), ChatSetting { applied: true, option: Some("1m".into()) });
        assert!(ok(&slow, 2) && !ok(&slow, 3), "slow mode is a Permissions setting");
        let mut deny = s.clone();
        deny.member_deny = Some(mask(&MEMBER, &[SEND_PHOTOS]));
        assert!(!ok(&deny, 4));
        // Admins: add_admins, only rights one holds, only one's own admins.
        let mut promote = s.clone();
        promote.admins.push(id(5));
        promote.admin_entries.insert(id(5), AdminEntry { rights: mask(&ADMIN, &[PIN_MESSAGES]), title: None, by: Some(id(4)) });
        assert!(ok(&promote, 4), "4 grants what it holds");
        assert!(!ok(&promote, 3), "3 has no add_admins");
        let mut too_much = promote.clone();
        too_much.admin_entries.get_mut(&id(5)).unwrap().rights = mask(&ADMIN, &[BAN_USERS]);
        assert!(!ok(&too_much, 4), "4 cannot grant ban_users");
        let mut wrong_by = promote.clone();
        wrong_by.admin_entries.get_mut(&id(5)).unwrap().by = Some(id(1));
        assert!(!ok(&wrong_by, 4), "the promoter is the committer");
        let mut dismiss3 = s.clone();
        dismiss3.admins.retain(|a| *a != id(3));
        assert!(ok(&dismiss3, 1) && !ok(&dismiss3, 4), "4 did not promote 3");
        assert!(ok(&dismiss3, 3), "3 steps down itself");
        let mut after_promote = promote.clone();
        let dismiss5 = { let mut d = after_promote.clone(); d.admins.retain(|a| *a != id(5)); d };
        assert!(authorize(&after_promote, &dismiss5, &id(4), &m).is_ok(), "4 dismisses its own admin");
        after_promote.admin_entries.get_mut(&id(5)).unwrap().title = Some("t".into());
        assert!(authorize(&promote, &after_promote, &id(4), &m).is_ok(), "and titles it");
        let mut owner_edit = s.clone();
        owner_edit.admin_entries.insert(id(1), AdminEntry { rights: 0, title: Some("boss".into()), by: None });
        assert!(ok(&owner_edit, 1) && !ok(&owner_edit, 2), "only the owner edits the owner");
        // Anonymity is one's own choice.
        let mut anon = s.clone();
        anon.admin_entries.get_mut(&id(4)).unwrap().rights |= mask(&ADMIN, &[ANONYMOUS]);
        assert!(ok(&anon, 4) && !ok(&anon, 3));
        // Members never touch admins.
        assert!(!ok(&promote, 5) && !ok(&promote, 6));
        // Ranks: manage_ranks, or one's own roles while edit_rank is allowed.
        let mut roles = s.clone();
        roles.roles.insert("r".into(), crate::group_settings::Role { name: "x".into(), color: "#112233".into(), perms: Default::default() });
        assert!(ok(&roles, 2) && !ok(&roles, 3));
        let mut own = roles.clone();
        own.member_deny = Some(0);
        let mut own_after = own.clone();
        own_after.member_roles.insert(id(5), ["r".to_string()].into());
        assert!(authorize(&own, &own_after, &id(5), &m).is_ok(), "own tag");
        assert!(authorize(&own, &own_after, &id(6), &m).is_err(), "not another's");
        // A removed member's entries are no change.
        let gone: Vec<MemberId> = m.iter().copied().filter(|x| *x != id(3)).collect();
        assert!(authorize(&s, &s, &id(4), &gone).is_ok());
    }
}
