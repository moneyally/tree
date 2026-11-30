//! Stories, end-to-end encrypted (PROTOCOL.md 8.17; APP_PROTOCOL.md 12).
//!
//! The reference app's stories (`ui/Stories/*`: `StoriesController`,
//! `DialogStoriesCell`, `StoryViewer`, `PeerStoriesView`,
//! `SelfStoryViewsPage`, `StoryPrivacyBottomSheet`, `StealthModeAlert`),
//! rebuilt on Secretgram's own design:
//!
//! * the photo or video is an ordinary encrypted attachment (fresh file
//!   secret, PROTOCOL.md 6.12), uploaded once with a server-side expiry
//!   (6/12/24/48 h, `CaptionStory.periods`) and a delete token;
//! * the reference with its secret, the caption and the poster's choices
//!   (a `story` payload) go only inside MLS, one message per allowed 1:1
//!   chat (the audience: everyone / contacts / close friends / selected,
//!   minus exclusions and "Hide my stories from"), to the account's own
//!   self group, or, for a channel story, to the channel;
//! * views (`story_view`), reactions (`story_react`) and the stealth-mode
//!   take-back (`story_unview`) go back the same way to the poster only;
//! * every sync sends the difference when the audience changes, drops
//!   expired stories, archives the poster's own and uploads kept stories
//!   ("Keep on My Page") again before the server's attachment lifetime ends.
//!
//! Who a story belongs to ("owner") is the account this device vouches for
//! (`vouched_account`), `m:<member>` for an unvouched member (never the
//! account it claims), or `c:<group>` for a channel.

use std::collections::BTreeMap;

use serde::{Deserialize, Serialize};
use tree_core::MemberId;

use crate::entities::Entity;
use crate::messages::{new_id, now};
use crate::payload::{BlobRef, ExtReply, Payload};
use crate::{accounts_key, Error, Event, GroupStatus, Session, TextOptions};

/// Story lifetimes (reference `CaptionStory.periods`): 6, 12, 24, 48 hours.
pub const PERIODS: [i64; 4] = [6 * 3600, 12 * 3600, 86400, 2 * 86400];
/// The free lifetime; the others need premium ("Expiration Durations").
pub const DEFAULT_PERIOD: i64 = 86400;
/// Caption length (MessagesController `storyCaptionLengthLimit` 200, premium 2048).
pub const MAX_CAPTION: usize = 200;
pub const MAX_CAPTION_PREMIUM: usize = 2048;
/// Live stories (`storyExpiringLimitDefault` 50, premium 100).
pub const LIVE_LIMIT: usize = 50;
pub const LIVE_LIMIT_PREMIUM: usize = 100;
/// Stories posted per week and month (`storiesSentWeeklyLimit*`, `storiesSentMonthlyLimit*`).
pub const WEEKLY_LIMIT: usize = 7;
pub const WEEKLY_LIMIT_PREMIUM: usize = 70;
pub const MONTHLY_LIMIT: usize = 30;
pub const MONTHLY_LIMIT_PREMIUM: usize = 300;
/// Stealth mode (`stories_stealth_past_period`, `_future_period`, `_cooldown_period`).
pub const STEALTH_PAST: i64 = 5 * 60;
pub const STEALTH_FUTURE: i64 = 25 * 60;
pub const STEALTH_COOLDOWN: i64 = 3600;
/// Without premium the views list goes this long after expiry (`ExpiredViewsStub`).
pub const VIEWS_AFTER_EXPIRY: i64 = 86400;
/// A kept story is uploaded again this old (the server keeps blobs 30 days).
pub const KEEP_REFRESH: i64 = 20 * 86400;
/// How long a photo story shows (PeerStoriesView `IMAGE_LIVE_TIME`, ms).
pub const IMAGE_SHOW_MS: u64 = 10_000;
/// Largest photo and video.
pub const MAX_PHOTO: u64 = 10 * 1024 * 1024;
pub const MAX_VIDEO: u64 = 64 * 1024 * 1024;
/// Albums per story and characters per album name.
pub const MAX_ALBUMS: usize = 10;
pub const MAX_ALBUM_NAME: usize = 32;
/// Accounts on one privacy list.
pub const MAX_LIST: usize = 1000;
/// The shortest expiry the server takes for an upload (`attachments::MIN_EXPIRES_IN`).
const MIN_SERVER_EXPIRY: i64 = 3600;

/// Who may see a story (reference `StoryPrivacyBottomSheet` types).
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct StoryPrivacy {
    /// `everyone`, `contacts`, `close_friends` or `selected`.
    pub kind: String,
    /// Accounts left out (Everyone / Contacts).
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub except: Vec<String>,
    /// Accounts picked (Selected Contacts).
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub selected: Vec<String>,
}

impl StoryPrivacy {
    pub fn everyone() -> Self {
        StoryPrivacy { kind: "everyone".into(), ..Default::default() }
    }
    fn valid(&self) -> bool {
        matches!(self.kind.as_str(), "everyone" | "contacts" | "close_friends" | "selected") && self.except.len() <= MAX_LIST && self.selected.len() <= MAX_LIST
    }
}

/// A story as it travels (`story` payload, APP_PROTOCOL.md 12).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct StoryDef {
    /// Random (hex), unique for the poster; edits reuse it with a higher `v`.
    pub id: String,
    #[serde(default)]
    pub v: u32,
    pub media: BlobRef,
    pub mime: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub w: Option<u32>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub h: Option<u32>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub dur_ms: Option<u64>,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub caption: String,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub ents: Vec<Entity>,
    /// Posted (unix seconds, the poster's clock).
    pub at: i64,
    /// Lifetime in seconds, one of [`PERIODS`].
    pub period: i64,
    /// "Keep on My Page": shown under "Posts" after it expires.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub keep: bool,
    /// "Allow Screenshots" off: apps block screenshots and saving.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub noshots: bool,
    /// The audience kind, for the receiver's ring colour and hint
    /// (`StoryCloseFriendsHint`, ...): `everyone`, `contacts`,
    /// `close_friends`, `selected`.
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub aud: String,
    /// Albums of a kept story ("Posts" tabs, `StoriesAlbum`).
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub albums: Vec<String>,
}

/// Options of a new story.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct StoryOptions {
    pub period: i64,
    pub keep: bool,
    pub allow_screenshots: bool,
    pub privacy: StoryPrivacy,
    pub albums: Vec<String>,
    pub w: Option<u32>,
    pub h: Option<u32>,
    pub dur_ms: Option<u64>,
}

impl Default for StoryOptions {
    fn default() -> Self {
        StoryOptions { period: DEFAULT_PERIOD, keep: false, allow_screenshots: true, privacy: StoryPrivacy::everyone(), albums: vec![], w: None, h: None, dur_ms: None }
    }
}

/// One of this device's own stories.
#[derive(Debug, Clone, Serialize, Deserialize)]
struct Own {
    def: StoryDef,
    privacy: StoryPrivacy,
    /// The delete token (hex); its hash went with the upload.
    token: String,
    uploaded_at: i64,
    /// A channel story: the channel (hex).
    #[serde(default)]
    channel: Option<String>,
    /// Group (hex) -> version it last got.
    #[serde(default)]
    sent: BTreeMap<String, u32>,
}

/// A story another account (or another own device) posted.
#[derive(Debug, Clone, Serialize, Deserialize)]
struct Received {
    owner: String,
    /// The chat it came through (hex) and the member that sent it.
    gid: String,
    from: String,
    def: StoryDef,
    expires_at: i64,
    #[serde(default)]
    viewed: bool,
    #[serde(default)]
    reaction: Option<String>,
}

/// One viewer of an own story.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct StoryViewer {
    /// The viewer's account (or `m:<member>` when not vouched).
    pub who: String,
    pub name: Option<String>,
    /// The chat the view came through (hex).
    pub gid: String,
    pub at: i64,
    #[serde(default)]
    pub reaction: Option<String>,
}

/// A story as the apps show it.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct StoryItem {
    pub owner: String,
    pub id: String,
    pub mime: String,
    pub w: Option<u32>,
    pub h: Option<u32>,
    pub dur_ms: Option<u64>,
    pub caption: String,
    pub ents: Vec<Entity>,
    pub posted_at: i64,
    pub expires_at: i64,
    pub period: i64,
    pub keep: bool,
    pub allow_screenshots: bool,
    pub audience: String,
    pub albums: Vec<String>,
    pub viewed: bool,
    pub reaction: Option<String>,
    pub mine: bool,
    pub expired: bool,
    /// Own stories: views and reactions so far.
    pub views: u32,
    pub reactions: u32,
    /// The chat to reply in (hex; empty for own stories).
    pub chat: String,
    /// Own stories: who may see it.
    pub privacy: Option<StoryPrivacy>,
}

/// One circle of the stories row (`DialogStoriesCell`).
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct StoryPeer {
    pub owner: String,
    pub name: String,
    /// The 1:1 chat or channel (hex).
    pub chat: String,
    pub count: u32,
    pub unread: u32,
    /// Has a close-friends story (green ring).
    pub close_friends: bool,
    /// "Hide Stories": shown in the archive row only.
    pub hidden: bool,
    pub muted: bool,
    pub premium: bool,
    pub mine: bool,
    pub channel: bool,
    pub latest: i64,
}

/// Stealth mode as the viewer shows it.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Stealth {
    pub active_until: i64,
    pub cooldown_until: i64,
}

/// What this account may post now ("Upgraded Stories" rows).
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct StoryLimits {
    pub premium: bool,
    pub max_caption: u32,
    pub periods: Vec<i64>,
    pub live: u32,
    pub live_limit: u32,
    pub week: u32,
    pub week_limit: u32,
    pub month: u32,
    pub month_limit: u32,
    pub formatting: bool,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
struct StealthState {
    until: i64,
    cooldown: i64,
}

/// A view this device sent, kept for stealth mode's take-back.
#[derive(Debug, Clone, Serialize, Deserialize)]
struct SentView {
    gid: String,
    owner: String,
    id: String,
    to: String,
    at: i64,
}

const OWN: &str = "story/own/";
const MEDIA: &str = "story/media/";
const IN: &str = "story/in/";
const CACHE: &str = "story/cache/";
const VIEWS: &str = "story/views/";
const HIDDEN: &str = "story/hidden/";
const MUTED: &str = "story/muted/";
const REPLY: &str = "story/reply/";
const POSTED: &str = "story/posted";
const STEALTH: &str = "story/stealth";
const SENT_VIEWS: &str = "story/sentviews";
/// Lists synced to own devices (`privacy/` keys sync, `self_sync.rs`).
const CLOSE: &str = "privacy/story_close_friends";
const BLOCK: &str = "privacy/story_hide_from";

fn ok_id(id: &str) -> bool {
    !id.is_empty() && id.len() <= 64 && id.bytes().all(|b| b.is_ascii_hexdigit())
}

fn ok_media(m: &BlobRef, mime: &str) -> bool {
    let max = if mime.starts_with("video/") { MAX_VIDEO } else if mime.starts_with("image/") { MAX_PHOTO } else { return false };
    !m.id.is_empty() && m.id.len() <= 64 && m.size <= max && mime.len() <= 64
}

fn ok_albums(a: &[String]) -> bool {
    a.len() <= MAX_ALBUMS && a.iter().all(|n| !n.trim().is_empty() && n.chars().count() <= MAX_ALBUM_NAME && !n.chars().any(char::is_control))
}

fn in_key(owner: &str, id: &str) -> String {
    format!("{IN}{owner}/{id}")
}

impl Session {
    /// This device's clock, as pins judge it (tests move it).
    fn t(&self) -> i64 {
        now() + self.clock_offset
    }

    // --- lists ---

    /// Close friends (`StoryPrivacyAlertCloseFriendsTitle`), accounts.
    pub fn close_friends(&self) -> Result<Vec<String>, Error> {
        Ok(self.app_get(CLOSE)?.unwrap_or_default())
    }

    pub fn set_close_friends(&mut self, accounts: &[String]) -> Result<(), Error> {
        self.put_list(CLOSE, accounts)
    }

    /// "Hide my stories from" (`StoryPrivacyAlertBlocklistTitle`).
    pub fn story_hide_from(&self) -> Result<Vec<String>, Error> {
        Ok(self.app_get(BLOCK)?.unwrap_or_default())
    }

    pub fn set_story_hide_from(&mut self, accounts: &[String]) -> Result<(), Error> {
        self.put_list(BLOCK, accounts)
    }

    fn put_list(&mut self, key: &str, accounts: &[String]) -> Result<(), Error> {
        if accounts.len() > MAX_LIST {
            return Err(Error::Usage(format!("at most {MAX_LIST} people")));
        }
        let mut v = accounts.to_vec();
        v.sort();
        v.dedup();
        self.app_put(key, Some(&v))?;
        let _ = self.share_stories();
        Ok(())
    }

    // --- posting ---

    fn premium_on(&self) -> bool {
        self.premium().map(|p| p.active()).unwrap_or(false)
    }

    /// Posting limits and what premium unlocks for this account now.
    pub fn story_limits(&self) -> Result<StoryLimits, Error> {
        let premium = self.premium_on();
        let posted: Vec<i64> = self.app_get(POSTED)?.unwrap_or_default();
        let t = self.t();
        let live = self.own_all()?.iter().filter(|o| o.def.at + o.def.period > t).count();
        Ok(StoryLimits {
            premium,
            max_caption: if premium { MAX_CAPTION_PREMIUM } else { MAX_CAPTION } as u32,
            periods: if premium { PERIODS.to_vec() } else { vec![DEFAULT_PERIOD] },
            live: live as u32,
            live_limit: if premium { LIVE_LIMIT_PREMIUM } else { LIVE_LIMIT } as u32,
            week: posted.iter().filter(|p| t - **p < 7 * 86400).count() as u32,
            week_limit: if premium { WEEKLY_LIMIT_PREMIUM } else { WEEKLY_LIMIT } as u32,
            month: posted.iter().filter(|p| t - **p < 30 * 86400).count() as u32,
            month_limit: if premium { MONTHLY_LIMIT_PREMIUM } else { MONTHLY_LIMIT } as u32,
            formatting: premium,
        })
    }

    fn check_caption(&self, caption: &str, ents: &[Entity]) -> Result<Vec<Entity>, Error> {
        let l = self.story_limits()?;
        if caption.chars().count() > l.max_caption as usize {
            return Err(Error::Usage(format!("a caption has at most {} characters", l.max_caption)));
        }
        if !ents.is_empty() && !l.formatting {
            return Err(Error::Feature("PREMIUM_REQUIRED".into()));
        }
        crate::entities::validate(caption, ents).map_err(Error::Usage)
    }

    /// Posts a story to this account's audience (`privacy`). Returns its id.
    pub fn post_story(&mut self, media: &[u8], mime: &str, caption: &str, ents: &[Entity], o: &StoryOptions) -> Result<String, Error> {
        self.post_story_in(None, media, mime, caption, ents, o)
    }

    /// Posts a story to a channel (an admin with `post_stories`).
    pub fn post_channel_story(&mut self, gid: &[u8], media: &[u8], mime: &str, caption: &str, ents: &[Entity], o: &StoryOptions) -> Result<String, Error> {
        if !self.is_channel(gid)? {
            return Err(Error::Usage("not a channel".into()));
        }
        let me = self.member_id();
        if !self.group_settings(gid)?.admin_has(&me, tree_core::group_rights::right::POST_STORIES) {
            return Err(Error::Feature("NOT_ADMIN".into()));
        }
        self.post_story_in(Some(gid), media, mime, caption, ents, o)
    }

    fn post_story_in(&mut self, channel: Option<&[u8]>, media: &[u8], mime: &str, caption: &str, ents: &[Entity], o: &StoryOptions) -> Result<String, Error> {
        if !PERIODS.contains(&o.period) {
            return Err(Error::Usage("a story lasts 6, 12, 24 or 48 hours".into()));
        }
        let l = self.story_limits()?;
        if !l.periods.contains(&o.period) {
            return Err(Error::Feature("PREMIUM_REQUIRED".into()));
        }
        if l.live >= l.live_limit || l.week >= l.week_limit || l.month >= l.month_limit {
            return Err(Error::Feature("STORIES_TOO_MUCH".into()));
        }
        if !o.privacy.valid() || !ok_albums(&o.albums) {
            return Err(Error::Usage("bad story options".into()));
        }
        let ents = self.check_caption(caption, ents)?;
        let max = if mime.starts_with("video/") { MAX_VIDEO } else if mime.starts_with("image/") { MAX_PHOTO } else { 0 };
        if media.is_empty() || media.len() as u64 > max {
            return Err(Error::Usage("a story is a photo (at most 10 MB) or a video (at most 64 MB)".into()));
        }
        let mut token = [0u8; 32];
        getrandom::getrandom(&mut token).map_err(|e| Error::Protocol(e.to_string()))?;
        let blob = self.upload_story_blob(media, if o.keep { None } else { Some(o.period) }, &token)?;
        let id = new_id();
        let def = StoryDef {
            id: id.clone(),
            v: 1,
            media: blob,
            mime: mime.to_string(),
            w: o.w,
            h: o.h,
            dur_ms: o.dur_ms,
            caption: caption.to_string(),
            ents,
            at: self.t(),
            period: o.period,
            keep: o.keep,
            noshots: !o.allow_screenshots,
            aud: if channel.is_some() { String::new() } else { o.privacy.kind.clone() },
            albums: o.albums.clone(),
        };
        let own = Own { def, privacy: o.privacy.clone(), token: hex::encode(token), uploaded_at: self.t(), channel: channel.map(hex::encode), sent: BTreeMap::new() };
        self.client.set_app_data(&format!("{MEDIA}{id}"), Some(media))?;
        self.app_put(&format!("{OWN}{id}"), Some(&own))?;
        let mut posted: Vec<i64> = self.app_get(POSTED)?.unwrap_or_default();
        posted.retain(|p| self.t() - p < 31 * 86400);
        posted.push(self.t());
        self.app_put(POSTED, Some(&posted))?;
        self.share_stories()?;
        Ok(id)
    }

    fn upload_story_blob(&self, media: &[u8], expires_in: Option<i64>, token: &[u8; 32]) -> Result<BlobRef, Error> {
        use sha2::Digest;
        let (ct, fk) = tree_core::attachment::encrypt(media)?;
        let sha: [u8; 32] = sha2::Sha256::digest(token).into();
        let id = self.upload_now_expiring(&ct, expires_in, Some(&sha))?;
        Ok(BlobRef { id, key: crate::api::b64(&fk.secret[..]), size: fk.size, pt_sha256: hex::encode(fk.plaintext_sha256), v: tree_core::attachment::VERSION })
    }

    /// Changes an own story ("Edit Story", the privacy sheet's "Save
    /// Settings", "Save to Profile" / "Archive Story", albums). `None`
    /// leaves a part as it is. Everyone who has it gets the new version;
    /// a narrower audience loses it.
    #[allow(clippy::too_many_arguments)]
    pub fn edit_story(
        &mut self,
        id: &str,
        caption: Option<(&str, &[Entity])>,
        privacy: Option<StoryPrivacy>,
        keep: Option<bool>,
        allow_screenshots: Option<bool>,
        albums: Option<Vec<String>>,
    ) -> Result<(), Error> {
        let mut o = self.own(id)?.ok_or_else(|| Error::Usage("no such story".into()))?;
        if let Some((c, e)) = caption {
            o.def.ents = self.check_caption(c, e)?;
            o.def.caption = c.to_string();
        }
        if let Some(p) = privacy {
            if !p.valid() || o.channel.is_some() {
                return Err(Error::Usage("bad privacy".into()));
            }
            o.def.aud = p.kind.clone();
            o.privacy = p;
        }
        if let Some(a) = albums {
            if !ok_albums(&a) {
                return Err(Error::Usage("bad albums".into()));
            }
            o.def.albums = a;
        }
        if let Some(s) = allow_screenshots {
            o.def.noshots = !s;
        }
        if let Some(k) = keep {
            if k != o.def.keep {
                o.def.keep = k;
                // The blob's server expiry follows: kept stories have none
                // (the 30-day lifetime), others the story's end.
                let left = o.def.at + o.def.period - self.t();
                if k || left > MIN_SERVER_EXPIRY {
                    self.reupload(&mut o, if k { None } else { Some(left) })?;
                }
            }
        }
        o.def.v += 1;
        self.app_put(&format!("{OWN}{id}"), Some(&o))?;
        self.share_stories()
    }

    fn reupload(&self, o: &mut Own, expires_in: Option<i64>) -> Result<(), Error> {
        let media = self.client.app_data(&format!("{MEDIA}{}", o.def.id))?.ok_or_else(|| Error::Usage("the story's media is gone".into()))?;
        let old = o.def.media.id.clone();
        let mut token = [0u8; 32];
        getrandom::getrandom(&mut token).map_err(|e| Error::Protocol(e.to_string()))?;
        o.def.media = self.upload_story_blob(&media, expires_in, &token)?;
        let old_token = std::mem::replace(&mut o.token, hex::encode(token));
        o.uploaded_at = self.t();
        if let Ok(t) = hex::decode(old_token) {
            let _ = self.api.attachment_delete(&self.creds, &old, &t);
        }
        Ok(())
    }

    /// Deletes an own story everywhere: the audience's devices drop it and
    /// the server deletes the ciphertext now.
    pub fn delete_story(&mut self, id: &str) -> Result<(), Error> {
        let Some(o) = self.own(id)? else { return Err(Error::Usage("no such story".into())) };
        for g in o.sent.keys() {
            if let Ok(gid) = hex::decode(g) {
                let _ = self.send_payload(&gid, &Payload::StoryDelete { id: id.to_string() });
            }
        }
        if let Ok(t) = hex::decode(&o.token) {
            let _ = self.api.attachment_delete(&self.creds, &o.def.media.id, &t);
        }
        self.app_put::<Own>(&format!("{OWN}{id}"), None)?;
        self.client.set_app_data(&format!("{MEDIA}{id}"), None)?;
        self.client.set_app_data(&format!("{VIEWS}{id}"), None)?;
        Ok(())
    }

    fn own(&self, id: &str) -> Result<Option<Own>, Error> {
        if !ok_id(id) {
            return Ok(None);
        }
        self.app_get(&format!("{OWN}{id}"))
    }

    fn own_all(&self) -> Result<Vec<Own>, Error> {
        let mut v = Vec::new();
        for k in self.client.app_data_keys(OWN)? {
            if let Some(o) = self.app_get::<Own>(&k)? {
                v.push(o);
            }
        }
        v.sort_by_key(|o| o.def.at);
        Ok(v)
    }

    // --- audience ---

    /// Does this story's privacy allow `account`?
    fn audience_allows(&self, p: &StoryPrivacy, account: &str, block: &[String], close: &[String]) -> Result<bool, Error> {
        if block.iter().any(|a| a == account) || self.is_blocked(account)? {
            return Ok(false);
        }
        Ok(match p.kind.as_str() {
            "everyone" => !p.except.iter().any(|a| a == account),
            "contacts" => !p.except.iter().any(|a| a == account) && self.contact(account)?.is_some_and(|c| c.accepted && !c.blocked),
            "close_friends" => close.iter().any(|a| a == account),
            "selected" => p.selected.iter().any(|a| a == account),
            _ => false,
        })
    }

    /// The other account of a 1:1 chat as this device vouches for it:
    /// `Some(Some(a))` vouched, `Some(None)` one other member it cannot
    /// vouch for, `None` not a 1:1 chat.
    fn direct_other(&mut self, gid: &[u8]) -> Result<Option<Option<String>>, Error> {
        let accounts = self.map(&accounts_key(gid))?;
        let mut others: Vec<MemberId> = Vec::new();
        for m in self.group(gid)?.members() {
            if !self.is_own_device(&m)? {
                others.push(m);
            }
        }
        if others.is_empty() {
            return Ok(None);
        }
        let mut labels: Vec<String> = others.iter().map(|m| accounts.get(&m.to_hex()).cloned().unwrap_or_else(|| m.to_hex())).collect();
        labels.sort();
        labels.dedup();
        if labels.len() != 1 {
            return Ok(None);
        }
        let mut vouched = None;
        for m in &others {
            match self.vouched_account(gid, m)? {
                Some(a) => vouched = Some(a),
                None => return Ok(Some(None)),
            }
        }
        Ok(Some(vouched))
    }

    /// The groups a story should be in now.
    fn targets(&mut self, o: &Own) -> Result<Vec<Vec<u8>>, Error> {
        if let Some(c) = &o.channel {
            return Ok(hex::decode(c).ok().into_iter().collect());
        }
        let block = self.story_hide_from()?;
        let close = self.close_friends()?;
        let me_self = self.self_group()?;
        let mut out = Vec::new();
        for gid in self.group_ids()? {
            if !self.group(&gid)?.is_member() || self.other_devices(&gid)?.is_empty() {
                continue;
            }
            if me_self.as_deref() == Some(&gid[..]) {
                out.push(gid);
                continue;
            }
            if self.group_status(&gid)? != GroupStatus::Accepted || self.is_channel(&gid)? {
                continue;
            }
            let allowed = match self.direct_other(&gid)? {
                None => false,
                Some(Some(a)) => self.audience_allows(&o.privacy, &a, &block, &close)?,
                // A member this device cannot vouch for: only "everyone",
                // and not if the account it claims is left out.
                Some(None) => {
                    let claimed: Vec<String> = self.map(&accounts_key(&gid))?.into_values().collect();
                    o.privacy.kind == "everyone" && !claimed.iter().any(|a| block.contains(a) || o.privacy.except.contains(a))
                }
            };
            if allowed {
                out.push(gid);
            }
        }
        Ok(out)
    }

    /// Brings every chat to the stories it should have (module docs), drops
    /// expired stories, archives own ones, refreshes kept blobs. Runs after
    /// every sync; best effort per chat.
    pub(crate) fn share_stories(&mut self) -> Result<(), Error> {
        let t = self.t();
        for mut o in self.own_all()? {
            let live = o.def.at + o.def.period > t;
            if o.def.keep && t - o.uploaded_at >= KEEP_REFRESH && self.reupload(&mut o, None).is_ok() {
                o.def.v += 1;
            }
            let want: Vec<Vec<u8>> = if live || o.def.keep { self.targets(&o)? } else { Vec::new() };
            let want_hex: Vec<String> = want.iter().map(hex::encode).collect();
            let mut changed = false;
            for (g, gid) in want_hex.iter().zip(&want) {
                if o.sent.get(g) != Some(&o.def.v) {
                    // Queued in the outbox; a refused send stays there.
                    let _ = self.send_payload(gid, &Payload::Story(o.def.clone()));
                    o.sent.insert(g.clone(), o.def.v);
                    changed = true;
                }
            }
            // Expired and not kept: receivers drop it by themselves.
            let gone: Vec<String> = o.sent.keys().filter(|g| !want_hex.contains(g)).cloned().collect();
            for g in gone {
                // A story that simply ran out is dropped by the receivers
                // themselves; one taken back (privacy, "Archive Story" of an
                // expired kept story) is deleted.
                if live || o.def.keep || o.sent.get(&g) != Some(&o.def.v) {
                    if let Ok(gid) = hex::decode(&g) {
                        let _ = self.send_payload(&gid, &Payload::StoryDelete { id: o.def.id.clone() });
                    }
                }
                o.sent.remove(&g);
                changed = true;
            }
            if changed {
                self.app_put(&format!("{OWN}{}", o.def.id), Some(&o))?;
            }
        }
        // Received stories past their end (kept ones stay under "Posts").
        for k in self.client.app_data_keys(IN)? {
            if let Some(r) = self.app_get::<Received>(&k)? {
                if r.expires_at <= t && !r.def.keep {
                    self.forget_received(&r)?;
                }
            }
        }
        // Sent views older than the stealth window are no longer needed.
        let mut sv: Vec<SentView> = self.app_get(SENT_VIEWS)?.unwrap_or_default();
        let before = sv.len();
        sv.retain(|v| t - v.at <= STEALTH_PAST);
        if sv.len() != before {
            self.app_put(SENT_VIEWS, Some(&sv))?;
        }
        Ok(())
    }

    fn forget_received(&self, r: &Received) -> Result<(), Error> {
        self.app_put::<Received>(&in_key(&r.owner, &r.def.id), None)?;
        self.client.set_app_data(&format!("{CACHE}{}/{}", r.owner, r.def.id), None)?;
        Ok(())
    }

    // --- reading ---

    fn item_own(&self, o: &Own) -> Result<StoryItem, Error> {
        let t = self.t();
        let views: BTreeMap<String, StoryViewer> = self.app_get(&format!("{VIEWS}{}", o.def.id))?.unwrap_or_default();
        Ok(StoryItem {
            owner: o.channel.as_ref().map(|c| format!("c:{c}")).unwrap_or_else(|| self.account_id().to_string()),
            id: o.def.id.clone(),
            mime: o.def.mime.clone(),
            w: o.def.w,
            h: o.def.h,
            dur_ms: o.def.dur_ms,
            caption: o.def.caption.clone(),
            ents: o.def.ents.clone(),
            posted_at: o.def.at,
            expires_at: o.def.at + o.def.period,
            period: o.def.period,
            keep: o.def.keep,
            allow_screenshots: !o.def.noshots,
            audience: o.def.aud.clone(),
            albums: o.def.albums.clone(),
            viewed: true,
            reaction: None,
            mine: true,
            expired: o.def.at + o.def.period <= t,
            views: views.len() as u32,
            reactions: views.values().filter(|v| v.reaction.is_some()).count() as u32,
            chat: o.channel.clone().unwrap_or_default(),
            privacy: o.channel.is_none().then(|| o.privacy.clone()),
        })
    }

    fn item_in(&self, r: &Received) -> StoryItem {
        StoryItem {
            owner: r.owner.clone(),
            id: r.def.id.clone(),
            mime: r.def.mime.clone(),
            w: r.def.w,
            h: r.def.h,
            dur_ms: r.def.dur_ms,
            caption: r.def.caption.clone(),
            ents: r.def.ents.clone(),
            posted_at: r.def.at.min(r.expires_at - r.def.period),
            expires_at: r.expires_at,
            period: r.def.period,
            keep: r.def.keep,
            allow_screenshots: !r.def.noshots,
            audience: r.def.aud.clone(),
            albums: r.def.albums.clone(),
            viewed: r.viewed,
            reaction: r.reaction.clone(),
            mine: r.owner == self.account_id(),
            expired: r.expires_at <= self.t(),
            views: 0,
            reactions: 0,
            chat: r.gid.clone(),
            privacy: None,
        }
    }

    fn received_all(&self) -> Result<Vec<Received>, Error> {
        let mut v = Vec::new();
        for k in self.client.app_data_keys(IN)? {
            if let Some(r) = self.app_get::<Received>(&k)? {
                v.push(r);
            }
        }
        Ok(v)
    }

    /// Live stories of one owner, oldest first (the viewer's order). This
    /// account: its own (from every own device).
    pub fn peer_stories(&self, owner: &str) -> Result<Vec<StoryItem>, Error> {
        let t = self.t();
        let mut out: Vec<StoryItem> = Vec::new();
        if owner == self.account_id() || owner.starts_with("c:") {
            for o in self.own_all()? {
                let item = self.item_own(&o)?;
                if item.owner == owner && !item.expired {
                    out.push(item);
                }
            }
        }
        for r in self.received_all()? {
            if r.owner == owner && r.expires_at > t && !out.iter().any(|i| i.id == r.def.id) {
                out.push(self.item_in(&r));
            }
        }
        out.sort_by_key(|i| i.posted_at);
        Ok(out)
    }

    /// "Posts" on a profile (`ProfileStories`): kept stories, newest first,
    /// optionally of one album.
    pub fn kept_stories(&self, owner: &str, album: Option<&str>) -> Result<Vec<StoryItem>, Error> {
        let mut out: Vec<StoryItem> = Vec::new();
        if owner == self.account_id() || owner.starts_with("c:") {
            for o in self.own_all()? {
                let item = self.item_own(&o)?;
                if item.owner == owner && item.keep {
                    out.push(item);
                }
            }
        }
        for r in self.received_all()? {
            if r.owner == owner && r.def.keep && !out.iter().any(|i| i.id == r.def.id) {
                out.push(self.item_in(&r));
            }
        }
        if let Some(a) = album {
            out.retain(|i| i.albums.iter().any(|x| x == a));
        }
        out.sort_by_key(|i| std::cmp::Reverse(i.posted_at));
        Ok(out)
    }

    /// "Archived Stories" (`ProfileStoriesArchive`): own stories that
    /// expired, newest first (only on the poster's devices).
    pub fn story_archive(&self) -> Result<Vec<StoryItem>, Error> {
        let mut out = Vec::new();
        for o in self.own_all()? {
            let item = self.item_own(&o)?;
            if item.expired && o.channel.is_none() {
                out.push(item);
            }
        }
        out.sort_by_key(|i| std::cmp::Reverse(i.posted_at));
        Ok(out)
    }

    /// The stories row: this account first (also without stories, for the
    /// "add story" circle), then others with unseen stories before seen
    /// ones, premium posters first among equals ("Priority Order"), newest
    /// first. Hidden owners ("Hide Stories") are included with `hidden`.
    pub fn story_peers(&mut self) -> Result<Vec<StoryPeer>, Error> {
        let t = self.t();
        let me = self.account_id().to_string();
        let mine = self.peer_stories(&me)?;
        let mut out = vec![StoryPeer {
            owner: me.clone(),
            name: self.name().to_string(),
            chat: String::new(),
            count: mine.len() as u32,
            unread: 0,
            close_friends: false,
            hidden: false,
            muted: false,
            premium: self.premium_on(),
            mine: true,
            channel: false,
            latest: mine.iter().map(|i| i.posted_at).max().unwrap_or(0),
        }];
        let mut by: BTreeMap<String, StoryPeer> = BTreeMap::new();
        for r in self.received_all()? {
            if r.owner == me || r.expires_at <= t {
                continue;
            }
            let gid = hex::decode(&r.gid).unwrap_or_default();
            let e = match by.get_mut(&r.owner) {
                Some(e) => e,
                None => {
                    let channel = r.owner.starts_with("c:");
                    let name = if channel { self.group_settings(&gid).ok().and_then(|s| s.name) } else { self.names(&gid).ok().and_then(|n| n.get(&r.from).cloned()) }
                        .unwrap_or_else(|| r.owner.trim_start_matches("m:").chars().take(8).collect());
                    let premium = MemberId::from_hex(&r.from).is_some_and(|m| self.member_premium(&gid, &m).ok().flatten().is_some());
                    let hidden = self.client.app_data(&format!("{HIDDEN}{}", r.owner))?.is_some();
                    let muted = self.client.app_data(&format!("{MUTED}{}", r.owner))?.is_some();
                    by.entry(r.owner.clone()).or_insert(StoryPeer {
                        owner: r.owner.clone(),
                        name,
                        chat: r.gid.clone(),
                        count: 0,
                        unread: 0,
                        close_friends: false,
                        hidden,
                        muted,
                        premium,
                        mine: false,
                        channel,
                        latest: 0,
                    })
                }
            };
            e.count += 1;
            if !r.viewed {
                e.unread += 1;
                if r.def.aud == "close_friends" {
                    e.close_friends = true;
                }
            }
            e.latest = e.latest.max(r.def.at.min(r.expires_at));
        }
        let mut rest: Vec<StoryPeer> = by.into_values().collect();
        rest.sort_by(|a, b| (a.unread == 0).cmp(&(b.unread == 0)).then(b.premium.cmp(&a.premium)).then(b.latest.cmp(&a.latest)));
        out.extend(rest);
        Ok(out)
    }

    /// The photo or video of a story (fetched once, then cached).
    pub fn story_media(&self, owner: &str, id: &str) -> Result<Vec<u8>, Error> {
        if let Some(o) = self.own(id)? {
            if let Some(b) = self.client.app_data(&format!("{MEDIA}{id}"))? {
                let _ = o;
                return Ok(b);
            }
        }
        let r: Received = self.app_get(&in_key(owner, id))?.ok_or_else(|| Error::Usage("no such story".into()))?;
        let cache = format!("{CACHE}{owner}/{id}");
        if let Some(b) = self.client.app_data(&cache)? {
            if crate::payload::sha256_hex(&b) == r.def.media.pt_sha256 {
                return Ok(b);
            }
        }
        let max = if r.def.mime.starts_with("video/") { MAX_VIDEO } else { MAX_PHOTO };
        let b = self.download_blob(&r.def.media, max)?;
        self.client.set_app_data(&cache, Some(&b))?;
        Ok(b.to_vec())
    }

    /// May the viewer save this story to the gallery ("Save to gallery"):
    /// own stories always; others' only if screenshots are allowed, with
    /// premium ("Save Stories to Gallery").
    pub fn can_save_story(&self, owner: &str, id: &str) -> Result<bool, Error> {
        if self.own(id)?.is_some() {
            return Ok(true);
        }
        let Some(r) = self.app_get::<Received>(&in_key(owner, id))? else { return Ok(false) };
        Ok(r.owner == self.account_id() || (!r.def.noshots && self.premium_on()))
    }

    // --- viewing ---

    /// Stealth mode now.
    pub fn stealth(&self) -> Result<Stealth, Error> {
        let s: StealthState = self.app_get(STEALTH)?.unwrap_or_default();
        Ok(Stealth { active_until: s.until, cooldown_until: s.cooldown })
    }

    /// "Hide My View" (premium): no views for the next 25 minutes, views of
    /// the last 5 minutes taken back, then a 1-hour cooldown.
    pub fn activate_stealth(&mut self) -> Result<Stealth, Error> {
        if !self.premium_on() {
            return Err(Error::Feature("PREMIUM_REQUIRED".into()));
        }
        let t = self.t();
        let s: StealthState = self.app_get(STEALTH)?.unwrap_or_default();
        if s.until > t {
            return Ok(Stealth { active_until: s.until, cooldown_until: s.cooldown });
        }
        if s.cooldown > t {
            return Err(Error::Feature("STEALTH_COOLDOWN".into()));
        }
        let st = StealthState { until: t + STEALTH_FUTURE, cooldown: t + STEALTH_FUTURE + STEALTH_COOLDOWN };
        self.app_put(STEALTH, Some(&st))?;
        let sv: Vec<SentView> = self.app_get(SENT_VIEWS)?.unwrap_or_default();
        let mut by: BTreeMap<(String, String), Vec<String>> = BTreeMap::new();
        for v in sv.into_iter().filter(|v| t - v.at <= STEALTH_PAST) {
            by.entry((v.gid, v.to)).or_default().push(v.id);
        }
        for ((g, to), ids) in by {
            if let Ok(gid) = hex::decode(&g) {
                let _ = self.send_payload(&gid, &Payload::StoryUnview { ids, to });
            }
        }
        self.app_put::<Vec<SentView>>(SENT_VIEWS, Some(&vec![]))?;
        Ok(Stealth { active_until: st.until, cooldown_until: st.cooldown })
    }

    fn stealth_on(&self) -> Result<bool, Error> {
        Ok(self.stealth()?.active_until > self.t())
    }

    /// Who to address a view to in a channel (the posting member), else "".
    fn view_target(&mut self, r: &Received) -> Result<String, Error> {
        Ok(if r.owner.starts_with("c:") { r.from.clone() } else { String::new() })
    }

    /// The viewer opened a story: marked seen here, and the poster is told
    /// (not in stealth mode, never for own stories).
    pub fn view_story(&mut self, owner: &str, id: &str) -> Result<(), Error> {
        let key = in_key(owner, id);
        let Some(mut r) = self.app_get::<Received>(&key)? else { return Ok(()) };
        if r.viewed {
            return Ok(());
        }
        r.viewed = true;
        self.app_put(&key, Some(&r))?;
        if r.owner == self.account_id() || self.stealth_on()? {
            return Ok(());
        }
        self.send_view(&r, None)
    }

    fn send_view(&mut self, r: &Received, react: Option<(&str, bool)>) -> Result<(), Error> {
        let gid = hex::decode(&r.gid).map_err(|_| Error::Protocol("bad story chat".into()))?;
        let to = self.view_target(r)?;
        match react {
            None => {
                self.send_payload(&gid, &Payload::StoryView { id: r.def.id.clone(), to: to.clone() })?;
                let mut sv: Vec<SentView> = self.app_get(SENT_VIEWS)?.unwrap_or_default();
                sv.retain(|v| self.t() - v.at <= STEALTH_PAST);
                sv.push(SentView { gid: r.gid.clone(), owner: r.owner.clone(), id: r.def.id.clone(), to, at: self.t() });
                self.app_put(SENT_VIEWS, Some(&sv))?;
            }
            Some((emoji, remove)) => {
                self.send_payload(&gid, &Payload::StoryReact { id: r.def.id.clone(), emoji: emoji.to_string(), remove, to })?;
            }
        }
        Ok(())
    }

    /// Reacts to a story (the heart, or a reaction from the panel), or with
    /// `remove` takes the reaction back. Shows the viewer even in stealth mode.
    pub fn react_story(&mut self, owner: &str, id: &str, emoji: &str, remove: bool) -> Result<(), Error> {
        if emoji.is_empty() || emoji.chars().count() > 8 {
            return Err(Error::Usage("a reaction is one emoji".into()));
        }
        let key = in_key(owner, id);
        let mut r = self.app_get::<Received>(&key)?.ok_or_else(|| Error::Usage("no such story".into()))?;
        r.viewed = true;
        r.reaction = (!remove).then(|| emoji.to_string());
        self.app_put(&key, Some(&r))?;
        self.send_view(&r, Some((emoji, remove)))
    }

    /// "Reply privately...": a text in the 1:1 chat the story came through,
    /// quoting the story, linked to it on both sides. Returns the message id.
    pub fn reply_story(&mut self, owner: &str, id: &str, text: &str) -> Result<String, Error> {
        let r = self.app_get::<Received>(&in_key(owner, id))?.ok_or_else(|| Error::Usage("no such story".into()))?;
        if r.owner.starts_with("c:") {
            return Err(Error::Usage("StoryReplyDisabled".into()));
        }
        let gid = hex::decode(&r.gid).map_err(|_| Error::Protocol("bad story chat".into()))?;
        let name = self.names(&gid)?.get(&r.from).cloned().unwrap_or_else(|| "Story".into());
        let quote = if r.def.caption.trim().is_empty() { "Story".to_string() } else { r.def.caption.chars().take(1024).collect() };
        let o = TextOptions { ext_reply: Some(ExtReply { name: name.chars().take(64).collect(), text: quote, chat: None }), ..Default::default() };
        let msg = self.send_text_with(&gid, text, &o)?;
        self.app_put(&format!("{REPLY}{}/{msg}", r.gid), Some(&(r.owner.clone(), r.def.id.clone())))?;
        self.send_payload(&gid, &Payload::StoryReply { story: r.def.id.clone(), msg: msg.clone() })?;
        Ok(msg)
    }

    /// The story a message answers, if it is a story reply: (owner, id).
    pub fn story_reply_of(&self, gid: &[u8], msg: &str) -> Result<Option<(String, String)>, Error> {
        self.app_get(&format!("{REPLY}{}/{msg}", hex::encode(gid)))
    }

    /// Viewers of an own story, newest first, and whether the list is
    /// still available (24 hours after expiry, or always with premium).
    pub fn story_views(&self, id: &str) -> Result<(bool, Vec<StoryViewer>), Error> {
        let Some(o) = self.own(id)? else { return Ok((false, vec![])) };
        let end = o.def.at + o.def.period;
        let available = self.t() < end + VIEWS_AFTER_EXPIRY || self.premium_on();
        if !available {
            return Ok((false, vec![]));
        }
        let views: BTreeMap<String, StoryViewer> = self.app_get(&format!("{VIEWS}{id}"))?.unwrap_or_default();
        let mut v: Vec<StoryViewer> = views.into_values().collect();
        v.sort_by_key(|x| std::cmp::Reverse(x.at));
        Ok((true, v))
    }

    // --- per owner ---

    /// "Hide Stories" / "Unhide Stories" (`ArchivePeerStories`): the owner's
    /// circle moves to the archive row.
    pub fn set_stories_hidden(&self, owner: &str, hidden: bool) -> Result<(), Error> {
        Ok(self.client.set_app_data(&format!("{HIDDEN}{owner}"), hidden.then_some(&b"1"[..]))?)
    }

    /// "Mute" (`NotificationsStoryMute`): no notifications for this owner's stories.
    pub fn set_stories_muted(&self, owner: &str, muted: bool) -> Result<(), Error> {
        Ok(self.client.set_app_data(&format!("{MUTED}{owner}"), muted.then_some(&b"1"[..]))?)
    }

    // --- receiving ---

    /// Who a story message in this chat belongs to, or why it is refused.
    fn story_owner(&mut self, gid: &[u8], from: &MemberId) -> Result<Result<String, &'static str>, Error> {
        if self.is_self_group(gid)? {
            return Ok(Ok(self.account_id().to_string()));
        }
        if self.group_status(gid)? != GroupStatus::Accepted {
            return Ok(Err("a story in a message request"));
        }
        if self.blocked_sender(gid, from)? {
            return Ok(Err("a story from a blocked account"));
        }
        if self.is_channel(gid)? {
            return Ok(Ok(format!("c:{}", hex::encode(gid))));
        }
        if self.direct_other(gid)?.is_none() {
            return Ok(Err("a story outside a 1:1 chat"));
        }
        Ok(Ok(match self.vouched_account(gid, from)? {
            Some(a) => a,
            None => format!("m:{}", from.to_hex()),
        }))
    }

    pub(crate) fn on_story_payload(&mut self, gid: &[u8], from: MemberId, p: Payload, events: &mut Vec<Event>) -> Result<(), Error> {
        let drop = |events: &mut Vec<Event>, why: &str| events.push(Event::Dropped { reason: format!("story: {why}") });
        if self.is_own_device(&from)? && !self.is_self_group(gid)? {
            return Ok(()); // own echo through another own device
        }
        let owner = match self.story_owner(gid, &from)? {
            Ok(o) => o,
            Err(why) => {
                drop(events, why);
                return Ok(());
            }
        };
        let g = hex::encode(gid);
        match p {
            Payload::Story(def) => {
                if owner.starts_with("c:") && !self.group_settings(gid)?.admin_has(&from, tree_core::group_rights::right::POST_STORIES) {
                    return Ok(drop(events, "a channel story from a member without post_stories"));
                }
                let premium = self.member_premium(gid, &from)?.is_some();
                let max_caption = if premium { MAX_CAPTION_PREMIUM } else { MAX_CAPTION };
                if !ok_id(&def.id)
                    || !ok_media(&def.media, &def.mime)
                    || !PERIODS.contains(&def.period)
                    || def.caption.chars().count() > max_caption
                    || (!def.ents.is_empty() && (!premium || crate::entities::validate(&def.caption, &def.ents).is_err()))
                    || !ok_albums(&def.albums)
                {
                    return Ok(drop(events, "malformed story"));
                }
                let key = in_key(&owner, &def.id);
                let old = self.app_get::<Received>(&key)?;
                if old.as_ref().is_some_and(|o| o.def.v >= def.v || o.from != from.to_hex()) {
                    return Ok(());
                }
                let arrival = self.server_time.unwrap_or_else(now);
                let posted = if def.at > arrival { arrival } else { def.at };
                let expires_at = posted + def.period;
                if expires_at <= self.t() && !def.keep {
                    if let Some(o) = &old {
                        self.forget_received(o)?;
                    }
                    return Ok(());
                }
                if old.as_ref().is_some_and(|o| o.def.media.id != def.media.id) {
                    self.client.set_app_data(&format!("{CACHE}{owner}/{}", def.id), None)?;
                }
                let (viewed, reaction) = old.map(|o| (o.viewed, o.reaction)).unwrap_or((owner == self.account_id(), None));
                let id = def.id.clone();
                let fresh = !viewed;
                self.app_put(&key, Some(&Received { owner: owner.clone(), gid: g, from: from.to_hex(), def, expires_at, viewed, reaction }))?;
                let notify = fresh && owner != self.account_id() && self.client.app_data(&format!("{MUTED}{owner}"))?.is_none() && self.client.app_data(&format!("{HIDDEN}{owner}"))?.is_none();
                events.push(Event::Story { group: gid.to_vec(), owner, id, kind: "posted".into(), notify });
            }
            Payload::StoryDelete { id } => {
                let key = in_key(&owner, &id);
                if let Some(r) = self.app_get::<Received>(&key)? {
                    if r.from == from.to_hex() || owner.starts_with("c:") {
                        self.forget_received(&r)?;
                        events.push(Event::Story { group: gid.to_vec(), owner, id, kind: "deleted".into(), notify: false });
                    }
                }
            }
            Payload::StoryView { id, to } | Payload::StoryReact { id, to, .. } if !to.is_empty() && to != self.member_id().to_hex() => {
                let _ = id;
            }
            Payload::StoryView { id, .. } => self.note_view(gid, &from, &owner, &id, None, events)?,
            Payload::StoryReact { id, emoji, remove, .. } => self.note_view(gid, &from, &owner, &id, Some((emoji, remove)), events)?,
            Payload::StoryUnview { ids, to } => {
                if !to.is_empty() && to != self.member_id().to_hex() {
                    return Ok(());
                }
                for id in ids.iter().take(200) {
                    let key = format!("{VIEWS}{id}");
                    let mut views: BTreeMap<String, StoryViewer> = self.app_get(&key)?.unwrap_or_default();
                    // Only a plain view is taken back (a reaction stays, as
                    // in the reference).
                    if views.get(&owner).is_some_and(|v| v.reaction.is_none() && v.gid == g) {
                        views.remove(&owner);
                        self.app_put(&key, Some(&views))?;
                        events.push(Event::Story { group: gid.to_vec(), owner: owner.clone(), id: id.clone(), kind: "viewed".into(), notify: false });
                    }
                }
            }
            Payload::StoryReply { story, msg } => {
                if self.own(&story)?.is_some() && ok_id(&msg) {
                    let me = self.account_id().to_string();
                    self.app_put(&format!("{REPLY}{g}/{msg}"), Some(&(me.clone(), story.clone())))?;
                    events.push(Event::Story { group: gid.to_vec(), owner: me, id: story, kind: "reply".into(), notify: false });
                }
            }
            _ => {}
        }
        Ok(())
    }

    /// A view or reaction of `viewer` (the owner key of the sender) on an
    /// own story `id`, which must have gone to this chat.
    fn note_view(&mut self, gid: &[u8], from: &MemberId, viewer: &str, id: &str, react: Option<(String, bool)>, events: &mut Vec<Event>) -> Result<(), Error> {
        let g = hex::encode(gid);
        let Some(o) = self.own(id)? else { return Ok(()) };
        if !o.sent.contains_key(&g) {
            return Ok(());
        }
        let key = format!("{VIEWS}{id}");
        let mut views: BTreeMap<String, StoryViewer> = self.app_get(&key)?.unwrap_or_default();
        let name = self.names(gid)?.get(&from.to_hex()).cloned();
        let who = if viewer.starts_with("c:") {
            match self.vouched_account(gid, from)? {
                Some(a) => a,
                None => format!("m:{}", from.to_hex()),
            }
        } else {
            viewer.to_string()
        };
        let e = views.entry(who.clone()).or_insert(StoryViewer { who, name: name.clone(), gid: g, at: self.t(), reaction: None });
        e.name = name.or(e.name.take());
        let reacted = react.is_some();
        if let Some((emoji, remove)) = react {
            e.reaction = (!remove && !emoji.is_empty() && emoji.chars().count() <= 8).then_some(emoji);
        }
        self.app_put(&key, Some(&views))?;
        events.push(Event::Story { group: gid.to_vec(), owner: self.account_id().to_string(), id: id.to_string(), kind: if reacted { "reaction" } else { "viewed" }.into(), notify: false });
        Ok(())
    }
}

/// Whether a payload is one of the story messages.
#[cfg(test)]
pub(crate) fn is_story(p: &Payload) -> bool {
    matches!(p, Payload::Story(_) | Payload::StoryDelete { .. } | Payload::StoryView { .. } | Payload::StoryUnview { .. } | Payload::StoryReact { .. } | Payload::StoryReply { .. })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn payloads_round_trip() {
        let def = StoryDef {
            id: "ab".repeat(16),
            v: 1,
            media: BlobRef { id: "x".into(), key: "k".into(), size: 10, pt_sha256: "00".into(), v: 2 },
            mime: "image/jpeg".into(),
            w: Some(1080),
            h: Some(1920),
            dur_ms: None,
            caption: "hi".into(),
            ents: vec![],
            at: 1,
            period: 86400,
            keep: false,
            noshots: true,
            aud: "close_friends".into(),
            albums: vec![],
        };
        for p in [
            Payload::Story(def),
            Payload::StoryDelete { id: "1".into() },
            Payload::StoryView { id: "1".into(), to: String::new() },
            Payload::StoryUnview { ids: vec!["1".into()], to: "m".into() },
            Payload::StoryReact { id: "1".into(), emoji: "❤".into(), remove: false, to: String::new() },
            Payload::StoryReply { story: "1".into(), msg: "2".into() },
        ] {
            assert!(is_story(&p));
            assert!(!p.is_franked_kind());
            assert_eq!(Payload::decode(&p.encode()), Some(p));
        }
        assert_eq!(String::from_utf8(Payload::StoryView { id: "1".into(), to: String::new() }.encode()).unwrap(), r#"{"t":"story_view","id":"1"}"#);
    }

    #[test]
    fn privacy_kinds() {
        assert!(StoryPrivacy::everyone().valid());
        assert!(!StoryPrivacy { kind: "friends".into(), ..Default::default() }.valid());
        assert!(ok_albums(&["Travel".into()]));
        assert!(!ok_albums(&["".into()]));
    }
}
