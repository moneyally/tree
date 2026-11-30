//! Stories for the apps (PROTOCOL.md 8.17). Only type conversions; the
//! behaviour is in `tree_client::stories`.

use tree_client::stories::{Stealth, StoryItem, StoryLimits, StoryOptions, StoryPeer, StoryPrivacy, StoryViewer};

use crate::{unhex, TextEntity, TreeSession, R};

/// Who may see a story: `everyone`, `contacts`, `close_friends`, `selected`.
#[derive(Debug, Clone, uniffi::Record)]
pub struct StoryPrivacyInfo {
    pub kind: String,
    pub except: Vec<String>,
    pub selected: Vec<String>,
}

impl From<StoryPrivacy> for StoryPrivacyInfo {
    fn from(p: StoryPrivacy) -> Self {
        StoryPrivacyInfo { kind: p.kind, except: p.except, selected: p.selected }
    }
}

impl From<StoryPrivacyInfo> for StoryPrivacy {
    fn from(p: StoryPrivacyInfo) -> Self {
        StoryPrivacy { kind: p.kind, except: p.except, selected: p.selected }
    }
}

/// A new story's choices (the editor and the privacy sheet).
#[derive(Debug, Clone, uniffi::Record)]
pub struct StoryOptionsInfo {
    /// Seconds: 21600, 43200, 86400 or 172800.
    pub period: i64,
    pub keep: bool,
    pub allow_screenshots: bool,
    pub privacy: StoryPrivacyInfo,
    pub albums: Vec<String>,
    pub width: Option<u32>,
    pub height: Option<u32>,
    pub duration_ms: Option<u64>,
}

impl From<StoryOptionsInfo> for StoryOptions {
    fn from(o: StoryOptionsInfo) -> Self {
        StoryOptions { period: o.period, keep: o.keep, allow_screenshots: o.allow_screenshots, privacy: o.privacy.into(), albums: o.albums, w: o.width, h: o.height, dur_ms: o.duration_ms }
    }
}

/// One story as the viewer and the profile grid show it.
#[derive(Debug, Clone, uniffi::Record)]
pub struct StoryInfo {
    pub owner: String,
    pub id: String,
    pub mime: String,
    pub width: Option<u32>,
    pub height: Option<u32>,
    pub duration_ms: Option<u64>,
    pub caption: String,
    pub entities: Vec<TextEntity>,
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
    pub views: u32,
    pub reactions: u32,
    /// The chat to reply in (hex).
    pub chat: String,
    pub privacy: Option<StoryPrivacyInfo>,
}

impl From<StoryItem> for StoryInfo {
    fn from(i: StoryItem) -> Self {
        StoryInfo {
            owner: i.owner,
            id: i.id,
            mime: i.mime,
            width: i.w,
            height: i.h,
            duration_ms: i.dur_ms,
            caption: i.caption,
            entities: i.ents.into_iter().map(TextEntity::from).collect(),
            posted_at: i.posted_at,
            expires_at: i.expires_at,
            period: i.period,
            keep: i.keep,
            allow_screenshots: i.allow_screenshots,
            audience: i.audience,
            albums: i.albums,
            viewed: i.viewed,
            reaction: i.reaction,
            mine: i.mine,
            expired: i.expired,
            views: i.views,
            reactions: i.reactions,
            chat: i.chat,
            privacy: i.privacy.map(Into::into),
        }
    }
}

/// One circle of the stories row.
#[derive(Debug, Clone, uniffi::Record)]
pub struct StoryPeerInfo {
    pub owner: String,
    pub name: String,
    pub chat: String,
    pub count: u32,
    pub unread: u32,
    pub close_friends: bool,
    pub hidden: bool,
    pub muted: bool,
    pub premium: bool,
    pub mine: bool,
    pub channel: bool,
    pub latest: i64,
}

impl From<StoryPeer> for StoryPeerInfo {
    fn from(p: StoryPeer) -> Self {
        StoryPeerInfo {
            owner: p.owner,
            name: p.name,
            chat: p.chat,
            count: p.count,
            unread: p.unread,
            close_friends: p.close_friends,
            hidden: p.hidden,
            muted: p.muted,
            premium: p.premium,
            mine: p.mine,
            channel: p.channel,
            latest: p.latest,
        }
    }
}

/// A viewer of an own story.
#[derive(Debug, Clone, uniffi::Record)]
pub struct StoryViewerInfo {
    pub who: String,
    pub name: Option<String>,
    pub chat: String,
    pub at: i64,
    pub reaction: Option<String>,
}

impl From<StoryViewer> for StoryViewerInfo {
    fn from(v: StoryViewer) -> Self {
        StoryViewerInfo { who: v.who, name: v.name, chat: v.gid, at: v.at, reaction: v.reaction }
    }
}

/// An own story's views list and whether it is still available.
#[derive(Debug, Clone, uniffi::Record)]
pub struct StoryViewsInfo {
    pub available: bool,
    pub viewers: Vec<StoryViewerInfo>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct StealthInfo {
    pub active_until: i64,
    pub cooldown_until: i64,
}

impl From<Stealth> for StealthInfo {
    fn from(s: Stealth) -> Self {
        StealthInfo { active_until: s.active_until, cooldown_until: s.cooldown_until }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct StoryLimitsInfo {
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

impl From<StoryLimits> for StoryLimitsInfo {
    fn from(l: StoryLimits) -> Self {
        StoryLimitsInfo {
            premium: l.premium,
            max_caption: l.max_caption,
            periods: l.periods,
            live: l.live,
            live_limit: l.live_limit,
            week: l.week,
            week_limit: l.week_limit,
            month: l.month,
            month_limit: l.month_limit,
            formatting: l.formatting,
        }
    }
}

/// The story a message answers.
#[derive(Debug, Clone, uniffi::Record)]
pub struct StoryRefInfo {
    pub owner: String,
    pub id: String,
}

fn ents(v: Vec<TextEntity>) -> Vec<tree_client::entities::Entity> {
    v.into_iter().map(Into::into).collect()
}

#[uniffi::export]
impl TreeSession {
    /// Posts a story to this account's audience; returns its id.
    pub fn post_story(&self, media: Vec<u8>, mime: String, caption: String, entities: Vec<TextEntity>, options: StoryOptionsInfo) -> R<String> {
        Ok(self.s().post_story(&media, &mime, &caption, &ents(entities), &options.into())?)
    }

    /// Posts a story to a channel (an admin with `post_stories`).
    pub fn post_channel_story(&self, group: String, media: Vec<u8>, mime: String, caption: String, entities: Vec<TextEntity>, options: StoryOptionsInfo) -> R<String> {
        Ok(self.s().post_channel_story(&unhex(&group, "group")?, &media, &mime, &caption, &ents(entities), &options.into())?)
    }

    /// Edits an own story; `None` keeps a part.
    #[allow(clippy::too_many_arguments)]
    pub fn edit_story(
        &self,
        id: String,
        caption: Option<String>,
        entities: Vec<TextEntity>,
        privacy: Option<StoryPrivacyInfo>,
        keep: Option<bool>,
        allow_screenshots: Option<bool>,
        albums: Option<Vec<String>>,
    ) -> R<()> {
        let e = ents(entities);
        Ok(self.s().edit_story(&id, caption.as_deref().map(|c| (c, &e[..])), privacy.map(Into::into), keep, allow_screenshots, albums)?)
    }

    pub fn delete_story(&self, id: String) -> R<()> {
        Ok(self.s().delete_story(&id)?)
    }

    /// The stories row: this account first, then others.
    pub fn story_peers(&self) -> R<Vec<StoryPeerInfo>> {
        Ok(self.s().story_peers()?.into_iter().map(Into::into).collect())
    }

    /// Live stories of one owner, oldest first.
    pub fn peer_stories(&self, owner: String) -> R<Vec<StoryInfo>> {
        Ok(self.s().peer_stories(&owner)?.into_iter().map(Into::into).collect())
    }

    /// "Posts": kept stories, newest first (optionally one album).
    pub fn kept_stories(&self, owner: String, album: Option<String>) -> R<Vec<StoryInfo>> {
        Ok(self.s().kept_stories(&owner, album.as_deref())?.into_iter().map(Into::into).collect())
    }

    /// "Archived Stories": own expired stories.
    pub fn story_archive(&self) -> R<Vec<StoryInfo>> {
        Ok(self.s().story_archive()?.into_iter().map(Into::into).collect())
    }

    pub fn story_media(&self, owner: String, id: String) -> R<Vec<u8>> {
        Ok(self.s().story_media(&owner, &id)?)
    }

    pub fn can_save_story(&self, owner: String, id: String) -> R<bool> {
        Ok(self.s().can_save_story(&owner, &id)?)
    }

    pub fn view_story(&self, owner: String, id: String) -> R<()> {
        Ok(self.s().view_story(&owner, &id)?)
    }

    pub fn react_story(&self, owner: String, id: String, emoji: String, remove: bool) -> R<()> {
        Ok(self.s().react_story(&owner, &id, &emoji, remove)?)
    }

    /// "Reply privately..."; returns the message id.
    pub fn reply_story(&self, owner: String, id: String, text: String) -> R<String> {
        Ok(self.s().reply_story(&owner, &id, &text)?)
    }

    pub fn story_reply_of(&self, group: String, msg: String) -> R<Option<StoryRefInfo>> {
        Ok(self.s().story_reply_of(&unhex(&group, "group")?, &msg)?.map(|(owner, id)| StoryRefInfo { owner, id }))
    }

    pub fn story_views(&self, id: String) -> R<StoryViewsInfo> {
        let (available, v) = self.s().story_views(&id)?;
        Ok(StoryViewsInfo { available, viewers: v.into_iter().map(Into::into).collect() })
    }

    pub fn set_stories_hidden(&self, owner: String, hidden: bool) -> R<()> {
        Ok(self.s().set_stories_hidden(&owner, hidden)?)
    }

    pub fn set_stories_muted(&self, owner: String, muted: bool) -> R<()> {
        Ok(self.s().set_stories_muted(&owner, muted)?)
    }

    pub fn close_friends(&self) -> R<Vec<String>> {
        Ok(self.s().close_friends()?)
    }

    pub fn set_close_friends(&self, accounts: Vec<String>) -> R<()> {
        Ok(self.s().set_close_friends(&accounts)?)
    }

    pub fn story_hide_from(&self) -> R<Vec<String>> {
        Ok(self.s().story_hide_from()?)
    }

    pub fn set_story_hide_from(&self, accounts: Vec<String>) -> R<()> {
        Ok(self.s().set_story_hide_from(&accounts)?)
    }

    pub fn stealth(&self) -> R<StealthInfo> {
        Ok(self.s().stealth()?.into())
    }

    /// "Hide My View" (premium).
    pub fn activate_stealth(&self) -> R<StealthInfo> {
        Ok(self.s().activate_stealth()?.into())
    }

    pub fn story_limits(&self) -> R<StoryLimitsInfo> {
        Ok(self.s().story_limits()?.into())
    }
}
