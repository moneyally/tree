//! The account's profile, privacy rules with exceptions, the default
//! auto-delete timer and recent searches (`tree_client::account`, wave B4).
//! Only type conversions.

use super::*;
use tree_client::account::{Audience, Birthday, PrivacyKind};

/// A date of birth; `year` may be hidden.
#[derive(Debug, Clone, uniffi::Record)]
pub struct BirthdayDate {
    pub day: u8,
    pub month: u8,
    pub year: Option<u16>,
}

/// This account's own profile (Edit Profile).
#[derive(Debug, Clone, uniffi::Record)]
pub struct MyProfileInfo {
    pub first: String,
    pub last: String,
    pub bio: String,
    pub birthday: Option<BirthdayDate>,
    /// The bio limit now (70, Premium 140).
    pub bio_limit: u32,
}

/// What a member shared of bio and birthday in a chat.
#[derive(Debug, Clone, uniffi::Record)]
pub struct MemberAboutInfo {
    pub bio: Option<String>,
    pub birthday: Option<BirthdayDate>,
}

/// A privacy rule: `audience` is `everybody`, `contacts` or `nobody`;
/// exceptions are account ids.
#[derive(Debug, Clone, uniffi::Record)]
pub struct PrivacyRuleInfo {
    pub kind: String,
    pub audience: String,
    pub always: Vec<String>,
    pub never: Vec<String>,
    /// The rule takes exception lists.
    pub exceptions: bool,
}

fn bday_in(b: Option<BirthdayDate>) -> Option<Birthday> {
    b.map(|b| Birthday { d: b.day, m: b.month, y: b.year })
}

fn bday_out(b: Option<Birthday>) -> Option<BirthdayDate> {
    b.map(|b| BirthdayDate { day: b.d, month: b.m, year: b.y })
}

fn kind(s: &str) -> R<PrivacyKind> {
    PrivacyKind::parse(s).ok_or_else(|| TreeError::Usage { reason: format!("unknown privacy rule {s}") })
}

fn audience(s: &str) -> R<Audience> {
    match s {
        "everybody" => Ok(Audience::Everybody),
        "contacts" => Ok(Audience::Contacts),
        "nobody" => Ok(Audience::Nobody),
        _ => Err(TreeError::Usage { reason: format!("unknown audience {s}") }),
    }
}

fn rule_out(k: PrivacyKind, r: tree_client::account::PrivacyRule) -> PrivacyRuleInfo {
    let a = match r.audience {
        Audience::Everybody => "everybody",
        Audience::Contacts => "contacts",
        Audience::Nobody => "nobody",
    };
    PrivacyRuleInfo { kind: k.key().into(), audience: a.into(), always: r.always, never: r.never, exceptions: k.has_exceptions() }
}

#[uniffi::export]
impl TreeSession {
    pub fn my_profile(&self) -> R<MyProfileInfo> {
        let s = self.s();
        let p = s.my_profile()?;
        Ok(MyProfileInfo { first: p.first, last: p.last, bio: p.bio, birthday: bday_out(p.birthday), bio_limit: s.bio_limit()? as u32 })
    }

    /// Saves first and last name, bio and birthday (null: none).
    pub fn set_my_profile(&self, first: String, last: String, bio: String, birthday: Option<BirthdayDate>) -> R<()> {
        Ok(self.s().set_my_profile(&first, &last, &bio, bday_in(birthday))?)
    }

    pub fn member_about(&self, group: String, member_id: String) -> R<Option<MemberAboutInfo>> {
        let a = self.s().member_about(&unhex(&group, "group")?, &member(&member_id)?)?;
        Ok(a.map(|a| MemberAboutInfo { bio: a.bio, birthday: bday_out(a.bday) }))
    }

    /// `kind`: last_seen, photo, bio, birthday, invites, messages, forwards.
    pub fn privacy_rule(&self, kind_name: String) -> R<PrivacyRuleInfo> {
        let k = kind(&kind_name)?;
        Ok(rule_out(k, self.s().privacy_rule(k)?))
    }

    pub fn set_privacy_rule(&self, kind_name: String, audience_name: String, always: Vec<String>, never: Vec<String>) -> R<PrivacyRuleInfo> {
        let k = kind(&kind_name)?;
        Ok(rule_out(k, self.s().set_privacy_rule(k, audience(&audience_name)?, always, never)?))
    }

    /// "Hide Read Time" of the last-seen rule.
    pub fn hide_read_time(&self) -> R<bool> {
        Ok(self.s().hide_read_time()?)
    }

    pub fn set_hide_read_time(&self, on: bool) -> R<()> {
        Ok(self.s().set_hide_read_time(on)?)
    }

    /// Default auto-delete timer for new chats (seconds), if set.
    pub fn default_ttl(&self) -> R<Option<i64>> {
        Ok(self.s().default_ttl()?)
    }

    pub fn set_default_ttl(&self, seconds: Option<i64>) -> R<()> {
        Ok(self.s().set_default_ttl(seconds)?)
    }

    /// Gives a chat the user just started the default timer; true if it did.
    pub fn apply_default_ttl(&self, group: String) -> R<bool> {
        Ok(self.s().apply_default_ttl(&unhex(&group, "group")?)?)
    }

    pub fn search_recent(&self) -> R<Vec<String>> {
        Ok(self.s().search_recent()?)
    }

    pub fn note_search_recent(&self, group: String) -> R<()> {
        Ok(self.s().note_search_recent(&unhex(&group, "group")?)?)
    }

    /// Forgets one recent search (`group`), or all (null).
    pub fn clear_search_recent(&self, group: Option<String>) -> R<()> {
        let g = group.map(|g| unhex(&g, "group")).transpose()?;
        Ok(self.s().clear_search_recent(g.as_deref())?)
    }
}
