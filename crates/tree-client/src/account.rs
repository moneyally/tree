//! The account's own profile, privacy rules with exceptions, the default
//! auto-delete timer and recent searches (wave B4; reference screens
//! `UserInfoActivity`, `PrivacySettingsActivity`, `PrivacyControlActivity`,
//! `AutoDeleteMessagesActivity`, `DialogsSearchAdapter`).
//!
//! **Profile.** First name, last name, bio and date of birth live only on
//! this device (and the account's own devices, through settings sync:
//! `profile/me`). The display name (first + last) goes inside every group
//! in the `profile` payload as before; bio and birthday go in the same
//! payload's `about`, but only to groups every other member of which the
//! matching privacy rule allows. Old apps ignore `about`; a `profile`
//! without `about` (from an old app) changes nothing on the receiver.
//! Limits as the reference: bio 70 characters, 140 with Premium
//! (`MessagesController.aboutLengthLimitDefault/Premium`, 1664-1665);
//! names 64 characters (server limit, `MAX_NAME`).
//!
//! **Privacy rules** (`PrivacyKind`): an audience (Everybody / My Contacts
//! / Nobody) and two exception lists of accounts, "Always Share With" and
//! "Never Share With", stored per device (`privacy/<kind>`, synced to own
//! devices). Where an engine feature already holds the audience it stays
//! the source of truth and is kept in step:
//!
//! | Kind | Engine | Enforced |
//! | --- | --- | --- |
//! | `last_seen` | `user.last_seen` (applied unless Nobody without exceptions) | `seen` goes only to groups every other member of which is allowed; others' last seen is shown only for members this rule allows (both ways, as the reference) |
//! | `photo` | `user.profile_photo_visibility` chats / contacts / nobody | the photo goes only to groups every other member of which is allowed (`profile.rs`) |
//! | `bio`, `birthday` | this module | `about` carries them only to allowed groups |
//! | `invites` | `user.group_add` (released = Everybody, contacts, nobody) | "never" declines an add by that account, "always" lets it past `user.group_add` (`requests.rs`) |
//! | `messages` | `user.stranger_block` (Everybody / My Contacts, no exceptions) | `requests.rs` |
//! | `forwards` | none: a forward never names its sender (`forward.rs`) | fixed Nobody |
//! | `calls` | this module | a ring from a member the rule refuses is declined without ringing ("privacy", `calls.rs`) |
//! | `p2p` | this module | a call connects directly only if both sides' rules allow the other; else relay only (`calls.rs`) |
//!
//! A group message reaches every member, so a group is "allowed" only if
//! each other member is: an account the device cannot vouch for counts as
//! a stranger (allowed only under Everybody, and never if its claimed
//! account is in "Never Share With").

use serde::{Deserialize, Serialize};
use tree_core::MemberId;

use crate::{accounts_key, Error, Event, GroupStatus, Session};

/// Longest first or last name (characters).
pub const MAX_NAME: usize = 64;
/// Bio length (reference `aboutLengthLimitDefault` = 70, Premium 140).
pub const BIO_LIMIT: usize = 70;
pub const BIO_LIMIT_PREMIUM: usize = 140;
/// Accounts in one exception list.
pub const MAX_EXCEPTIONS: usize = 1000;
/// Recent searches kept (chats tapped from search, newest first).
pub const MAX_RECENT: usize = 20;
/// Longest default auto-delete timer (the reference picker ends at a year).
pub const MAX_TTL: i64 = 365 * 86400;

pub(crate) const PROFILE_KEY: &str = "profile/me";
const PRIVACY: &str = "privacy/";
pub(crate) const TTL_KEY: &str = "autodelete/default";
const RECENT: &str = "search/recent";

/// A date of birth; the year may be hidden (reference `TL_birthday`).
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct Birthday {
    pub d: u8,
    pub m: u8,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub y: Option<u16>,
}

impl Birthday {
    /// A real day; without a year 29 February counts (the reference picker
    /// uses a leap year then, `AlertsCreator.createBirthdayPickerDialog`).
    pub fn valid(&self) -> bool {
        let leap = |y: u16| (y % 4 == 0 && y % 100 != 0) || y % 400 == 0;
        let days = match self.m {
            1 | 3 | 5 | 7 | 8 | 10 | 12 => 31,
            4 | 6 | 9 | 11 => 30,
            2 if self.y.is_none_or(leap) => 29,
            2 => 28,
            _ => return false,
        };
        self.d >= 1 && self.d <= days && self.y.is_none_or(|y| (1800..=9999).contains(&y))
    }
}

/// What a `profile` payload carries beyond the name.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct About {
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub bio: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub bday: Option<Birthday>,
}

impl About {
    fn is_empty(&self) -> bool {
        self.bio.is_none() && self.bday.is_none()
    }
}

/// This account's own profile (Edit Profile screen).
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct MyProfile {
    pub first: String,
    #[serde(default)]
    pub last: String,
    #[serde(default)]
    pub bio: String,
    #[serde(default)]
    pub birthday: Option<Birthday>,
}

impl MyProfile {
    /// First and last name as others see it.
    pub fn display_name(&self) -> String {
        let (f, l) = (self.first.trim(), self.last.trim());
        if l.is_empty() { f.to_string() } else { format!("{f} {l}") }
    }
}

/// Who a privacy rule shares with (reference `TYPE_EVERYBODY/CONTACTS/NOBODY`).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Audience {
    Everybody,
    Contacts,
    Nobody,
}

/// The privacy rules this engine supports (reference
/// `PRIVACY_RULES_TYPE_*`: LASTSEEN 0, PHOTO 4, BIO 9, BIRTHDAY 11,
/// INVITE 1, MESSAGES 10, FORWARDS 5).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PrivacyKind {
    LastSeen,
    Photo,
    Bio,
    Birthday,
    Invites,
    Messages,
    Forwards,
    /// Who can call me (reference `PRIVACY_RULES_TYPE_CALLS`).
    Calls,
    /// Peer-to-Peer in calls (`PRIVACY_RULES_TYPE_P2P`): with whom a call
    /// may connect directly; others go through the relay (`calls.rs`).
    P2p,
}

impl PrivacyKind {
    pub const ALL: [PrivacyKind; 9] = [Self::LastSeen, Self::Photo, Self::Forwards, Self::Calls, Self::P2p, Self::Messages, Self::Birthday, Self::Bio, Self::Invites];

    pub fn key(self) -> &'static str {
        match self {
            Self::LastSeen => "last_seen",
            Self::Photo => "photo",
            Self::Bio => "bio",
            Self::Birthday => "birthday",
            Self::Invites => "invites",
            Self::Messages => "messages",
            Self::Forwards => "forwards",
            Self::Calls => "calls",
            Self::P2p => "p2p",
        }
    }

    pub fn parse(s: &str) -> Option<Self> {
        Self::ALL.into_iter().find(|k| k.key() == s)
    }

    /// Whether the rule takes exception lists (the reference's messages rule
    /// only with paid messages, which Secretgram does not have).
    pub fn has_exceptions(self) -> bool {
        !matches!(self, Self::Messages | Self::Forwards)
    }
}

/// A rule as the privacy screen shows it.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PrivacyRule {
    pub audience: Audience,
    pub always: Vec<String>,
    pub never: Vec<String>,
}

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
struct StoredRule {
    #[serde(default)]
    audience: Option<Audience>,
    #[serde(default)]
    always: Vec<String>,
    #[serde(default)]
    never: Vec<String>,
    /// Last seen only: "Hide Read Time" (`HideReadTime`).
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    hide_read: bool,
}

/// What a group was last sent of bio and birthday, and its members then.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
struct AboutShared {
    about: About,
    members: Vec<String>,
}

fn g(gid: &[u8]) -> String {
    hex::encode(gid)
}

fn clean_list(v: Vec<String>, me: &str) -> Vec<String> {
    let mut out: Vec<String> = Vec::new();
    for a in v.into_iter().map(|a| a.trim().to_string()) {
        if !a.is_empty() && a != me && a.len() <= 128 && !out.contains(&a) {
            out.push(a);
        }
    }
    out.truncate(MAX_EXCEPTIONS);
    out
}

/// Duration option for `chat.disappearing` (`1d`, `7d`, or seconds).
pub fn ttl_option(secs: i64) -> String {
    if secs % 86400 == 0 { format!("{}d", secs / 86400) } else { secs.to_string() }
}

impl Session {
    // --- profile ---

    /// This account's profile; before it was ever edited, the display
    /// name chosen at sign-up as the first name.
    pub fn my_profile(&self) -> Result<MyProfile, Error> {
        Ok(self.app_get::<MyProfile>(PROFILE_KEY)?.unwrap_or_else(|| MyProfile { first: self.name().to_string(), ..Default::default() }))
    }

    /// The bio limit for this account (Premium doubles it).
    pub fn bio_limit(&self) -> Result<usize, Error> {
        Ok(if self.premium()?.active() { BIO_LIMIT_PREMIUM } else { BIO_LIMIT })
    }

    /// Saves the profile (reference `UserInfoActivity.processDone`): a new
    /// name goes to every chat, bio and birthday to the chats their rules
    /// allow.
    pub fn set_my_profile(&mut self, first: &str, last: &str, bio: &str, birthday: Option<Birthday>) -> Result<(), Error> {
        let p = MyProfile { first: first.trim().to_string(), last: last.trim().to_string(), bio: bio.trim().to_string(), birthday };
        if p.first.is_empty() {
            return Err(Error::Usage("the first name is required".into()));
        }
        if p.first.chars().count() > MAX_NAME || p.last.chars().count() > MAX_NAME {
            return Err(Error::Usage(format!("a name is at most {MAX_NAME} characters")));
        }
        let limit = self.bio_limit()?;
        if p.bio.chars().count() > limit {
            return Err(Error::Usage(format!("the bio is at most {limit} characters")));
        }
        if p.bio.contains('\n') && p.bio.lines().count() > 5 {
            return Err(Error::Usage("the bio has too many lines".into()));
        }
        if birthday.is_some_and(|b| !b.valid()) {
            return Err(Error::Usage("not a date".into()));
        }
        self.app_put(PROFILE_KEY, Some(&p))?;
        self.apply_profile()
    }

    /// Brings the device name and every chat in line with `profile/me`
    /// (after a local edit or a sync from an own device).
    pub(crate) fn apply_profile(&mut self) -> Result<(), Error> {
        let Some(p) = self.app_get::<MyProfile>(PROFILE_KEY)? else { return Ok(()) };
        let name = p.display_name();
        if name.is_empty() {
            return Ok(());
        }
        if name != self.name() {
            self.client.set_name(&name)?;
            for gid in self.group_ids()? {
                if !self.group(&gid)?.is_member() || self.is_self_group(&gid)? {
                    continue;
                }
                let (n, chat) = self.profile_name_for(&gid)?;
                // A refused send stays in the outbox (retry / cancel there).
                let _ = self.announce_name(&gid, n, chat);
            }
        }
        self.share_about()
    }

    /// Bio and birthday this group may get under the rules.
    pub(crate) fn about_for(&mut self, gid: &[u8]) -> Result<About, Error> {
        let p = self.my_profile()?;
        let bio = if !p.bio.is_empty() && self.group_allows(PrivacyKind::Bio, gid)? { Some(p.bio) } else { None };
        let bday = match p.birthday {
            Some(b) if self.group_allows(PrivacyKind::Birthday, gid)? => Some(b),
            _ => None,
        };
        Ok(About { bio, bday })
    }

    pub(crate) fn note_about_shared(&mut self, gid: &[u8], about: &About) -> Result<(), Error> {
        let mut members: Vec<String> = self.group(gid)?.members().iter().map(MemberId::to_hex).collect();
        members.sort();
        self.app_put(&format!("aboutshared/{}", g(gid)), Some(&AboutShared { about: about.clone(), members }))
    }

    /// Sends bio and birthday where they changed, became allowed or no
    /// longer are, and to new members. Runs after every sync.
    pub(crate) fn share_about(&mut self) -> Result<(), Error> {
        for gid in self.group_ids()? {
            if !self.group(&gid)?.is_member() || self.group_status(&gid)? != GroupStatus::Accepted || self.other_devices(&gid)?.is_empty() || self.is_self_group(&gid)? {
                continue;
            }
            let target = self.about_for(&gid)?;
            let mut members: Vec<String> = self.group(&gid)?.members().iter().map(MemberId::to_hex).collect();
            members.sort();
            let last = self.app_get::<AboutShared>(&format!("aboutshared/{}", g(&gid)))?;
            let same = match &last {
                None => target.is_empty(),
                Some(l) => l.about == target && (target.is_empty() || members.iter().all(|m| l.members.contains(m))),
            };
            if same {
                continue;
            }
            let (name, chat) = self.profile_name_for(&gid)?;
            let _ = self.send_payload(&gid, &crate::Payload::Profile { name, chat, about: Some(target.clone()) });
            self.app_put(&format!("aboutshared/{}", g(&gid)), Some(&AboutShared { about: target, members }))?;
        }
        Ok(())
    }

    pub(crate) fn on_about(&mut self, gid: &[u8], from: MemberId, a: About, events: &mut Vec<Event>) -> Result<(), Error> {
        let bad_bio = a.bio.as_ref().is_some_and(|b| b.trim().is_empty() || b.chars().count() > BIO_LIMIT_PREMIUM);
        if bad_bio || a.bday.is_some_and(|b| !b.valid()) {
            events.push(Event::Dropped { reason: "malformed bio or birthday".into() });
            return Ok(());
        }
        let key = format!("about/{}/{}", g(gid), from.to_hex());
        self.app_put(&key, (!a.is_empty()).then_some(&a))
    }

    /// A member's bio and birthday as they shared them here (this
    /// device's own member: the profile).
    pub fn member_about(&self, gid: &[u8], member: &MemberId) -> Result<Option<About>, Error> {
        if *member == self.member_id() {
            let p = self.my_profile()?;
            let a = About { bio: Some(p.bio).filter(|b| !b.is_empty()), bday: p.birthday };
            return Ok((!a.is_empty()).then_some(a));
        }
        self.app_get::<About>(&format!("about/{}/{}", g(gid), member.to_hex()))
    }

    // --- privacy rules ---

    /// A rule as it stands (audience from the engine feature where one
    /// holds it).
    pub fn privacy_rule(&self, kind: PrivacyKind) -> Result<PrivacyRule, Error> {
        use tree_core::features::State::Applied;
        let st = self.app_get::<StoredRule>(&format!("{PRIVACY}{}", kind.key()))?.unwrap_or_default();
        let audience = match kind {
            PrivacyKind::LastSeen => {
                if !self.is_applied("user.last_seen")? {
                    Audience::Nobody
                } else {
                    match st.audience {
                        // Applied again elsewhere (Advanced, sync): Everybody.
                        Some(Audience::Nobody) if st.always.is_empty() => Audience::Everybody,
                        Some(a) => a,
                        None => Audience::Everybody,
                    }
                }
            }
            PrivacyKind::Photo => {
                let f = self.feature(crate::profile::VISIBILITY)?;
                match (f.state, f.option.as_deref()) {
                    (Applied, Some("contacts")) => Audience::Contacts,
                    (Applied, Some("nobody")) => Audience::Nobody,
                    (Applied, _) => Audience::Everybody,
                    _ => Audience::Nobody,
                }
            }
            PrivacyKind::Invites => {
                let f = self.feature("user.group_add")?;
                match (f.state, f.option.as_deref()) {
                    (Applied, Some("nobody")) => Audience::Nobody,
                    (Applied, _) => Audience::Contacts,
                    _ => Audience::Everybody,
                }
            }
            PrivacyKind::Messages => {
                if self.is_applied("user.stranger_block")? { Audience::Contacts } else { Audience::Everybody }
            }
            PrivacyKind::Bio => st.audience.unwrap_or(Audience::Everybody),
            // The reference's default for a new birthday is My Contacts
            // (`EditProfileBirthdayInfoContacts`, UserInfoActivity.java:377).
            PrivacyKind::Birthday => st.audience.unwrap_or(Audience::Contacts),
            PrivacyKind::Forwards => Audience::Nobody,
            // Calls: the reference's default is Everybody (its server's
            // default, not in the app source). P2P: My Contacts — the
            // reference's FAQ default; its app source does not set it.
            PrivacyKind::Calls => st.audience.unwrap_or(Audience::Everybody),
            PrivacyKind::P2p => st.audience.unwrap_or(Audience::Contacts),
        };
        let (always, never) = if kind.has_exceptions() { (st.always, st.never) } else { (Vec::new(), Vec::new()) };
        Ok(PrivacyRule { audience, always, never })
    }

    /// Sets a rule (reference `PrivacyControlActivity.applyCurrentPrivacySettings`).
    /// An account in both lists stays in the one for the chosen audience's
    /// exception ("always" under Nobody / Contacts, "never" under Everybody).
    pub fn set_privacy_rule(&mut self, kind: PrivacyKind, audience: Audience, always: Vec<String>, never: Vec<String>) -> Result<PrivacyRule, Error> {
        if kind == PrivacyKind::Forwards && audience != Audience::Nobody {
            return Err(Error::Usage("a forwarded message never names its sender in Secretgram".into()));
        }
        let me = self.account_id().to_string();
        let (mut always, mut never) = if kind.has_exceptions() { (clean_list(always, &me), clean_list(never, &me)) } else { (Vec::new(), Vec::new()) };
        // The reference shows only the lists that mean something for the
        // audience (updateRows: always under Nobody / Contacts, never under
        // Everybody / Contacts); the hidden one is cleared.
        if audience == Audience::Everybody {
            always.clear();
        }
        if audience == Audience::Nobody {
            never.clear();
        }
        never.retain(|a| !always.contains(a));
        match kind {
            PrivacyKind::LastSeen => {
                let on = audience != Audience::Nobody || !always.is_empty();
                if on { self.apply_feature("user.last_seen", None)? } else { self.release_feature("user.last_seen")? };
            }
            PrivacyKind::Photo => {
                let o = match audience {
                    Audience::Everybody => "chats",
                    Audience::Contacts => "contacts",
                    Audience::Nobody => "nobody",
                };
                self.apply_feature(crate::profile::VISIBILITY, Some(o.into()))?;
            }
            PrivacyKind::Invites => {
                match audience {
                    Audience::Everybody => self.release_feature("user.group_add")?,
                    Audience::Contacts => self.apply_feature("user.group_add", Some("contacts".into()))?,
                    Audience::Nobody => self.apply_feature("user.group_add", Some("nobody".into()))?,
                };
            }
            PrivacyKind::Messages => {
                match audience {
                    Audience::Everybody => self.release_feature("user.stranger_block")?,
                    _ => self.apply_feature("user.stranger_block", None)?,
                };
            }
            _ => {}
        }
        let hide_read = self.app_get::<StoredRule>(&format!("{PRIVACY}{}", kind.key()))?.is_some_and(|r| r.hide_read);
        let st = StoredRule { audience: Some(audience), always, never, hide_read };
        self.app_put(&format!("{PRIVACY}{}", kind.key()), Some(&st))?;
        match kind {
            PrivacyKind::Photo => {
                let _ = self.share_profiles();
            }
            PrivacyKind::Bio | PrivacyKind::Birthday => {
                let _ = self.share_about();
            }
            _ => {}
        }
        self.privacy_rule(kind)
    }

    /// Does the rule allow this account (an exception first, then the
    /// audience; My Contacts: an accepted, unblocked contact)?
    pub fn privacy_allows(&self, kind: PrivacyKind, account: &str) -> Result<bool, Error> {
        let r = self.privacy_rule(kind)?;
        self.rule_allows(&r, account)
    }

    fn rule_allows(&self, r: &PrivacyRule, account: &str) -> Result<bool, Error> {
        if account == self.account_id() {
            return Ok(true);
        }
        if r.never.iter().any(|a| a == account) {
            return Ok(false);
        }
        if r.always.iter().any(|a| a == account) {
            return Ok(true);
        }
        Ok(match r.audience {
            Audience::Everybody => true,
            Audience::Contacts => self.contact(account)?.is_some_and(|c| c.accepted && !c.blocked),
            Audience::Nobody => false,
        })
    }

    /// Does the rule allow one member of this group? An account this
    /// device cannot vouch for is a stranger.
    pub(crate) fn privacy_allows_member(&self, kind: PrivacyKind, gid: &[u8], m: &MemberId) -> Result<bool, Error> {
        if self.is_own_device(m)? {
            return Ok(true);
        }
        let r = self.privacy_rule(kind)?;
        match self.vouched_account(gid, m)? {
            Some(a) => self.rule_allows(&r, &a),
            None => {
                let claimed = self.map(&accounts_key(gid))?.get(&m.to_hex()).cloned();
                Ok(r.audience == Audience::Everybody && !claimed.is_some_and(|a| r.never.contains(&a)))
            }
        }
    }

    /// Does the rule allow every other member of the group (a group
    /// message reaches them all)?
    pub(crate) fn group_allows(&mut self, kind: PrivacyKind, gid: &[u8]) -> Result<bool, Error> {
        for m in self.group(gid)?.members() {
            if !self.privacy_allows_member(kind, gid, &m)? {
                return Ok(false);
            }
        }
        Ok(true)
    }

    /// For `requests.rs`: an exception of the invites rule for the account
    /// that added this device to a group (`Some(true)`: always allow;
    /// `Some(false)`: never allow). "Always" counts only for an account
    /// the device vouches for.
    pub(crate) fn invite_exception(&self, adder: &str, vouched: bool) -> Result<Option<bool>, Error> {
        let r = self.privacy_rule(PrivacyKind::Invites)?;
        if r.never.iter().any(|a| a == adder) {
            return Ok(Some(false));
        }
        if vouched && r.always.iter().any(|a| a == adder) {
            return Ok(Some(true));
        }
        Ok(None)
    }

    /// "Hide Read Time" (reference PrivacyControlActivity `readRow`,
    /// `HideReadTimeInfo`): in 1:1 chats with people the last-seen rule
    /// does not allow, no read receipts go out, and theirs are not shown
    /// here either. Group chats are not affected.
    pub fn hide_read_time(&self) -> Result<bool, Error> {
        Ok(self.app_get::<StoredRule>(&format!("{PRIVACY}last_seen"))?.is_some_and(|r| r.hide_read))
    }

    pub fn set_hide_read_time(&self, on: bool) -> Result<(), Error> {
        let key = format!("{PRIVACY}last_seen");
        let mut r = self.app_get::<StoredRule>(&key)?.unwrap_or_default();
        r.hide_read = on;
        self.app_put(&key, Some(&r))
    }

    /// Whether read receipts with this 1:1 chat are hidden by "Hide Read
    /// Time" (`organize.rs`).
    pub(crate) fn read_time_hidden(&mut self, gid: &[u8]) -> Result<bool, Error> {
        if !self.hide_read_time()? {
            return Ok(false);
        }
        let accounts = self.map(&accounts_key(gid))?;
        let mut others: Vec<String> = Vec::new();
        for m in self.group(gid)?.members() {
            if self.is_own_device(&m)? {
                continue;
            }
            let a = accounts.get(&m.to_hex()).cloned().unwrap_or_else(|| m.to_hex());
            if !others.contains(&a) {
                others.push(a);
            }
        }
        if others.len() != 1 {
            return Ok(false);
        }
        Ok(!self.group_allows(PrivacyKind::LastSeen, gid)?)
    }

    // --- default auto-delete timer ---

    /// The timer for new chats this user starts (seconds), if one is set
    /// (reference `AutoDeleteMessagesActivity`, `getGlobalTTl`).
    pub fn default_ttl(&self) -> Result<Option<i64>, Error> {
        #[derive(Deserialize)]
        struct T {
            s: i64,
        }
        Ok(self.app_get::<T>(TTL_KEY)?.map(|t| t.s).filter(|s| *s > 0))
    }

    /// Sets (or with `None` / 0 turns off) the default timer.
    pub fn set_default_ttl(&self, secs: Option<i64>) -> Result<(), Error> {
        match secs.filter(|s| *s > 0) {
            Some(s) if s > MAX_TTL => Err(Error::Usage("at most a year".into())),
            Some(s) => self.app_put(TTL_KEY, Some(&serde_json::json!({ "s": s }))),
            None => self.app_put::<serde_json::Value>(TTL_KEY, None),
        }
    }

    /// A chat this user just started gets the default timer
    /// (`chat.disappearing`), if one is set. Returns whether it did.
    pub fn apply_default_ttl(&mut self, gid: &[u8]) -> Result<bool, Error> {
        let Some(s) = self.default_ttl()? else { return Ok(false) };
        self.set_chat_feature(gid, "chat.disappearing", true, Some(ttl_option(s)))?;
        Ok(true)
    }

    // --- recent searches ---

    /// Chats opened from search, newest first (reference "Recent").
    pub fn search_recent(&self) -> Result<Vec<String>, Error> {
        Ok(self.app_get::<Vec<String>>(RECENT)?.unwrap_or_default())
    }

    pub fn note_search_recent(&self, gid: &[u8]) -> Result<(), Error> {
        let h = g(gid);
        let mut v = self.search_recent()?;
        v.retain(|x| *x != h);
        v.insert(0, h);
        v.truncate(MAX_RECENT);
        self.app_put(RECENT, Some(&v))
    }

    /// Forgets one recent search, or all of them (reference "Clear").
    pub fn clear_search_recent(&self, gid: Option<&[u8]>) -> Result<(), Error> {
        match gid {
            Some(gid) => {
                let h = g(gid);
                let mut v = self.search_recent()?;
                v.retain(|x| *x != h);
                self.app_put(RECENT, Some(&v))
            }
            None => self.app_put::<Vec<String>>(RECENT, None),
        }
    }
}
