//! What bots can put in a chat beyond text and callback buttons, and the
//! people's side of it (docs/BOT_GATEWAY.md, Bot API 10.5 names):
//!
//! * every inline button kind ([`crate::payload::Button`]: `url`,
//!   `login_url` shown as a link, `switch_inline_query*`, `copy_text`,
//!   `callback_game`, `web_app`), buttons under any bot message
//!   ([`BotExtra::kb`]) and new buttons on edits (`Edit.kb`);
//! * the reply keyboard ([`ReplyMarkup`]: `ReplyKeyboardMarkup`,
//!   `ReplyKeyboardRemove`, `ForceReply`) with `request_users`,
//!   `request_chat`, `request_contact` (our contact card: Secretgram has no
//!   phone numbers), `request_location`, `request_poll`;
//! * inline mode: "@bot query" typed in the input goes end-to-end
//!   encrypted to the bot's devices only (in a chat the bot is in, else in
//!   the person's 1:1 chat with it), the bot's results come back to the
//!   asker only, and a chosen result is sent "via @bot";
//! * games (`sendGame`, scores), dice (`sendDice`, the face signed by the
//!   server so no sender picks it) and venues.
//!
//! The server sees none of it: queries, results, button data and scores
//! travel inside MLS application messages like any other message.

use std::collections::BTreeMap;

use reqwest::Method;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use tree_core::MemberId;

use crate::messages::{new_id, now};
use crate::payload::{BlobRef, Button, FileInfo, LocationInfo, Payload};
use crate::{Error, Event, Session, StoredMessage};

/// The emoji `sendDice` takes and the faces each has (api.html sendDice:
/// "Dice can have values 1-6 for “🎲”, “🎯” and “🎳”, values 1-5 for “🏀”
/// and “⚽”, and values 1-64 for “🎰”").
pub const DICE: [(&str, u32); 6] = [("🎲", 6), ("🎯", 6), ("🏀", 5), ("⚽", 5), ("🎳", 6), ("🎰", 64)];
/// Most results in one answer (api.html answerInlineQuery: "No more than 50 results per query are allowed").
pub const MAX_RESULTS: usize = 50;
/// Longest inline query (api.html InlineQuery.query: "up to 256 characters").
pub const MAX_QUERY: usize = 256;
/// `next_offset` (api.html: "can't exceed 64 bytes").
pub const MAX_OFFSET: usize = 64;
/// A reply keyboard's placeholder (api.html ReplyKeyboardMarkup: "1-64 characters").
pub const MAX_PLACEHOLDER: usize = 64;
/// `copy_text` (api.html CopyTextButton: "1-256 characters").
pub const MAX_COPY: usize = 256;
/// Buttons in one reply keyboard. The reference gives no number (기준 소스에 없음).
pub const MAX_KEYS: usize = 300;
/// Encoded size of one inline answer (a message is at most 256 KiB at the server).
pub const MAX_ANSWER_BYTES: usize = 200 * 1024;

/// A bot's additions to any message: buttons (texts carry theirs in
/// `Text.kb`), a reply keyboard, or the bot a person's message was sent
/// through ("via @bot", an inline result).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
pub struct BotExtra {
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub kb: Vec<Vec<Button>>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub rk: Option<ReplyMarkup>,
    /// The bot account a person's message came through.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub via: Option<String>,
}

impl BotExtra {
    pub fn is_empty(&self) -> bool {
        self.kb.is_empty() && self.rk.is_none() && self.via.is_none()
    }
}

/// `reply_markup` other than an inline keyboard.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "k", rename_all = "snake_case")]
pub enum ReplyMarkup {
    /// ReplyKeyboardMarkup.
    Keyboard {
        rows: Vec<Vec<KeyButton>>,
        #[serde(default, skip_serializing_if = "std::ops::Not::not")]
        persistent: bool,
        #[serde(default, skip_serializing_if = "std::ops::Not::not")]
        resize: bool,
        #[serde(default, skip_serializing_if = "std::ops::Not::not")]
        one_time: bool,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        ph: Option<String>,
        #[serde(default, skip_serializing_if = "std::ops::Not::not")]
        sel: bool,
    },
    /// ReplyKeyboardRemove.
    Remove {
        #[serde(default, skip_serializing_if = "std::ops::Not::not")]
        sel: bool,
    },
    /// ForceReply.
    Force {
        #[serde(default, skip_serializing_if = "Option::is_none")]
        ph: Option<String>,
        #[serde(default, skip_serializing_if = "std::ops::Not::not")]
        sel: bool,
    },
}

impl ReplyMarkup {
    fn selective(&self) -> bool {
        match self {
            ReplyMarkup::Keyboard { sel, .. } | ReplyMarkup::Remove { sel } | ReplyMarkup::Force { sel, .. } => *sel,
        }
    }

    /// Fits the limits.
    pub fn is_valid(&self) -> bool {
        let ph_ok = |p: &Option<String>| p.as_deref().is_none_or(|p| !p.is_empty() && p.chars().count() <= MAX_PLACEHOLDER && !p.chars().any(char::is_control));
        match self {
            ReplyMarkup::Keyboard { rows, ph, .. } => {
                let n: usize = rows.iter().map(Vec::len).sum();
                !rows.is_empty() && n <= MAX_KEYS && rows.iter().all(|r| !r.is_empty() && r.iter().all(KeyButton::is_valid)) && ph_ok(ph)
            }
            ReplyMarkup::Remove { .. } => true,
            ReplyMarkup::Force { ph, .. } => ph_ok(ph),
        }
    }
}

/// One reply keyboard button (KeyboardButton).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct KeyButton {
    pub text: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub style: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub req: Option<KeyRequest>,
}

impl KeyButton {
    pub fn is_valid(&self) -> bool {
        text_ok(&self.text, crate::bots::MAX_BUTTON_TEXT)
            && style_ok(&self.style)
            && match &self.req {
                Some(KeyRequest::Users { max, .. }) => (1..=10).contains(max),
                Some(KeyRequest::WebApp { url }) => url.starts_with("https://") && url.len() <= 2048,
                _ => true,
            }
    }
}

/// What a reply keyboard button asks the person for.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "r", rename_all = "snake_case")]
pub enum KeyRequest {
    /// KeyboardButtonRequestUsers: `id` the bot's request id, 1-10 users.
    Users {
        id: i64,
        #[serde(default = "one")]
        max: u32,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        bot: Option<bool>,
        #[serde(default, skip_serializing_if = "std::ops::Not::not")]
        name: bool,
        #[serde(default, skip_serializing_if = "std::ops::Not::not")]
        username: bool,
    },
    /// KeyboardButtonRequestChat.
    Chat {
        id: i64,
        #[serde(default, skip_serializing_if = "std::ops::Not::not")]
        channel: bool,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        forum: Option<bool>,
        #[serde(default, skip_serializing_if = "std::ops::Not::not")]
        creator: bool,
        #[serde(default, skip_serializing_if = "std::ops::Not::not")]
        title: bool,
    },
    /// request_contact: the person's own contact card.
    Contact,
    Location,
    /// KeyboardButtonPollType (`quiz`: only quizzes, only regular polls, any).
    Poll {
        #[serde(default, skip_serializing_if = "Option::is_none")]
        quiz: Option<bool>,
    },
    WebApp { url: String },
}

fn one() -> u32 {
    1
}

/// `switch_inline_query`, `_current_chat` (`cur`) and `_chosen_chat` (`chosen`).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SwitchInline {
    #[serde(default)]
    pub q: String,
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub cur: bool,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub chosen: Option<ChosenChats>,
}

/// SwitchInlineQueryChosenChat: the kinds of chat to choose from.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
pub struct ChosenChats {
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub users: bool,
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub bots: bool,
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub groups: bool,
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub channels: bool,
}

/// A venue's address and place ids (`sendVenue`); its title is the
/// location's `label`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Venue {
    pub addr: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub fsq_id: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub fsq_type: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub gp_id: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub gp_type: Option<String>,
}

/// A game message: one of the bot's BotFather games.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct GameInfo {
    pub id: String,
    pub short: String,
    pub title: String,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub desc: String,
    /// The game's photo and GIF: public picture references (BotFather `/newgame`).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub photo: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub gif: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub bx: Option<BotExtra>,
}

/// answerInlineQuery `button` (InlineQueryResultsButton).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct InlineButton {
    pub text: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub start: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub web_app: Option<String>,
}

/// One inline result as the asker's app shows it and sends it.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct InlineResult {
    pub id: String,
    /// The Bot API type: article, photo, gif, mpeg4_gif, video, audio,
    /// voice, document, location, venue, sticker, game.
    pub kind: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub title: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub desc: Option<String>,
    /// The thumbnail, an encrypted blob the bot's gateway uploaded.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub thumb: Option<BlobRef>,
    /// An article's URL (shown unless `hide_url`).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub url: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub w: Option<u32>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub h: Option<u32>,
    pub msg: InlineContent,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub kb: Vec<Vec<Button>>,
}

/// What choosing a result sends.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "c", rename_all = "snake_case")]
pub enum InlineContent {
    Text {
        text: String,
        #[serde(default, skip_serializing_if = "Vec::is_empty")]
        ents: Vec<crate::entities::Entity>,
        #[serde(default, skip_serializing_if = "std::ops::Not::not")]
        no_preview: bool,
    },
    File(FileInfo),
    Location(LocationInfo),
    Sticker { pack: BlobRef, index: u32, emoji: String },
    Game { short: String },
}

/// `Shared.msg` prefix for a mini app's prepared button (requestChat).
pub const WEBAPP_SHARED: &str = "webapp:";

/// A user picked for `request_users`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SharedUser {
    pub account: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub name: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub username: Option<String>,
}

/// A chat picked for `request_chat`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SharedChat {
    pub id: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub title: Option<String>,
}

fn text_ok(s: &str, max: usize) -> bool {
    !s.is_empty() && s.chars().count() <= max && !s.chars().any(char::is_control)
}

fn style_ok(s: &Option<String>) -> bool {
    s.as_deref().is_none_or(|s| matches!(s, "danger" | "success" | "primary"))
}

fn link_ok(u: &str) -> bool {
    (u.starts_with("https://") || u.starts_with("http://") || u.starts_with("tree://")) && u.len() <= 2048 && !u.chars().any(|c| c.is_control() || c == ' ')
}

/// One inline button fits its kind's limits; exactly one kind is set.
pub fn valid_button(b: &Button) -> bool {
    let kinds = [!b.data.is_empty(), b.url.is_some(), b.sw.is_some(), b.copy.is_some(), b.game, b.web_app.is_some()].iter().filter(|x| **x).count();
    if !text_ok(&b.text, crate::bots::MAX_BUTTON_TEXT) || !style_ok(&b.style) || kinds != 1 || (b.login && b.url.is_none()) {
        return false;
    }
    match b.kind() {
        "callback" => text_ok(&b.data, crate::bots::MAX_BUTTON_DATA) && b.data.len() <= 64,
        "url" => b.url.as_deref().is_some_and(link_ok),
        "switch" => b.sw.as_ref().is_some_and(|s| s.q.chars().count() <= MAX_QUERY && !s.q.chars().any(char::is_control)),
        "copy" => b.copy.as_deref().is_some_and(|c| !c.is_empty() && c.chars().count() <= MAX_COPY),
        "web_app" => b.web_app.as_deref().is_some_and(|u| u.starts_with("https://") && link_ok(u)),
        _ => true,
    }
}

/// The die `emoji` and its number of faces.
pub fn dice_faces(emoji: &str) -> Option<u32> {
    DICE.iter().find(|(e, _)| *e == emoji).map(|(_, n)| *n)
}

/// What the server's dice key signs (crates/tree-server/src/bot_kit.rs).
pub fn dice_signed_bytes(id: &str, emoji: &str, value: u32) -> Vec<u8> {
    let mut m = b"tree/dice/v1".to_vec();
    for part in [id.as_bytes(), emoji.as_bytes()] {
        m.extend_from_slice(&(part.len() as u32).to_be_bytes());
        m.extend_from_slice(part);
    }
    m.extend_from_slice(&value.to_be_bytes());
    m
}

/// A new random message id (hex), as messages carry.
pub fn new_message_id() -> String {
    new_id()
}

/// Stored data of a message: its JSON object.
fn data_obj(m: &StoredMessage) -> Value {
    m.data.as_deref().and_then(|d| serde_json::from_slice(d).ok()).filter(Value::is_object).unwrap_or_else(|| json!({}))
}

/// The reply markup a stored bot message carries.
pub fn message_markup(m: &StoredMessage) -> Option<ReplyMarkup> {
    serde_json::from_value(data_obj(m)["rk"].clone()).ok()
}

/// The bot account a stored message was sent "via".
pub fn message_via(m: &StoredMessage) -> Option<String> {
    let v = data_obj(m);
    v["via"].as_str().or(v["bx"]["via"].as_str()).map(str::to_string)
}

/// A die message's emoji and face as stored (unchecked; [`Session::dice`] checks).
fn stored_dice(m: &StoredMessage) -> Option<(String, u32, String)> {
    let v = data_obj(m);
    Some((v["emoji"].as_str()?.to_string(), v["value"].as_u64()? as u32, v["sig"].as_str().unwrap_or_default().to_string()))
}

/// A game message as stored.
pub fn message_game(m: &StoredMessage) -> Option<GameInfo> {
    (m.kind == "game").then(|| serde_json::from_value(data_obj(m)["game"].clone()).ok()).flatten()
}

/// A die as an app shows it.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DiceView {
    pub emoji: String,
    pub value: u32,
    /// The server's signature checks out (an app shows an unchecked one as such).
    pub verified: bool,
}

/// The current reply keyboard of a chat for this device.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct KeyboardView {
    /// The bot message it came with.
    pub msg: String,
    pub markup: ReplyMarkup,
    /// One-time keyboard already used (kept: the keyboard button opens it again).
    pub used: bool,
}

/// One answer to an inline query, as the asker's app shows it.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct InlineAnswer {
    pub query: String,
    pub bot: String,
    /// The chat the query went through (the bot's lane).
    pub lane: String,
    /// The chat the person is typing in.
    pub target: String,
    pub results: Vec<InlineResult>,
    pub next: Option<String>,
    pub button: Option<InlineButton>,
    pub at: i64,
    #[serde(default)]
    pub cache: Option<u32>,
}

#[derive(Serialize, Deserialize)]
struct Pending {
    /// Bot member (hex) in the lane chat.
    member: String,
    bot: String,
    lane: String,
    target: String,
    q: String,
}

fn g(gid: &[u8]) -> String {
    hex::encode(gid)
}
fn kb_key(gid: &[u8]) -> String {
    format!("botkb/{}", g(gid))
}
fn force_key(gid: &[u8]) -> String {
    format!("botforce/{}", g(gid))
}
fn used_key(gid: &[u8]) -> String {
    format!("botkb_used/{}", g(gid))
}
fn pending_key(id: &str) -> String {
    format!("inlinepending/{id}")
}
fn answer_key(id: &str) -> String {
    format!("inlineanswer/{id}")
}
fn bot_query_key(id: &str) -> String {
    format!("inlinequery/{id}")
}
fn game_press_key(gid: &[u8], id: &str) -> String {
    format!("botgamepress/{}/{id}", g(gid))
}
fn scores_key(gid: &[u8], msg: &str) -> String {
    format!("gamescores/{}/{msg}", g(gid))
}
const DICE_KEY: &str = "dice/key";

fn valid_hex_id(id: &str) -> bool {
    id.len() == 32 && id.bytes().all(|b| b.is_ascii_hexdigit())
}

/// The payload's message id and bot additions, for [`Session::apply_bot_extra`].
pub(crate) fn payload_extra(p: &Payload) -> Option<(String, BotExtra, Vec<String>)> {
    let mut mentions = Vec::new();
    let (id, bx) = match p {
        Payload::Text { id, bx, mentions: m, .. } => {
            mentions = m.clone();
            (id, bx.clone())
        }
        Payload::File(f) => (&f.msg_id, f.bx.clone()),
        Payload::Sticker { id, bx, .. } => (id, bx.clone()),
        Payload::Location(l) => (&l.id, l.bx.clone()),
        Payload::Poll(d) => (&d.id, d.bx.clone()),
        Payload::Dice { id, bx, .. } => (id, bx.clone()),
        Payload::Game(gm) => (&gm.id, gm.bx.clone()),
        _ => return None,
    };
    bx.filter(|b| !b.is_empty()).map(|b| (id.clone(), b, mentions))
}

impl Session {
    fn is_bot_device(&self) -> Result<bool, Error> {
        Ok(self.bot_self()?.is_some())
    }

    fn bot_only(&self) -> Result<(), Error> {
        if !self.is_bot_device()? {
            return Err(Error::Usage("only a bot's device does this".into()));
        }
        Ok(())
    }

    /// Checks a bot's additions before they go out.
    pub(crate) fn check_bot_extra(&self, bx: &Option<BotExtra>) -> Result<(), Error> {
        let Some(bx) = bx else { return Ok(()) };
        if (!bx.kb.is_empty() || bx.rk.is_some()) && !self.is_bot_device()? {
            return Err(Error::Usage("only bots send buttons and keyboards".into()));
        }
        if !crate::bots::valid_keyboard(&bx.kb) || bx.rk.as_ref().is_some_and(|r| !r.is_valid()) {
            return Err(Error::Usage("buttons or keyboard outside the limits".into()));
        }
        Ok(())
    }

    /// After a message arrived: its buttons, reply keyboard and "via" go
    /// into its stored data, as far as the sender may send them (buttons
    /// and keyboards from bots; a person's "via" message keeps buttons
    /// that do not call the bot).
    pub(crate) fn apply_bot_extra(&mut self, gid: &[u8], from: &MemberId, id: &str, bx: BotExtra, mentions: &[String]) -> Result<(), Error> {
        let Some(m) = self.client.message(gid, id)? else { return Ok(()) };
        if m.sender != from.to_hex() {
            return Ok(());
        }
        let bot = self.bot_member(gid, from)?.is_some();
        let mut v = data_obj(&m);
        if let Some(o) = v.as_object_mut() {
            o.remove("bx");
        }
        let via = bx.via.filter(|a| crate::is_device_id(a));
        let kb: Vec<Vec<Button>> = if !crate::bots::valid_keyboard(&bx.kb) {
            Vec::new()
        } else if bot {
            bx.kb
        } else if via.is_some() {
            bx.kb.into_iter().map(|r| r.into_iter().filter(|b| b.kind() != "callback" && b.kind() != "game").collect::<Vec<_>>()).filter(|r| !r.is_empty()).collect()
        } else {
            Vec::new()
        };
        if !kb.is_empty() && m.kind != "text" {
            v["kb"] = serde_json::to_value(&kb).expect("JSON");
        }
        if let Some(a) = &via {
            v["via"] = json!(a);
        }
        let rk = bx.rk.filter(|r| bot && r.is_valid());
        if let Some(r) = &rk {
            v["rk"] = serde_json::to_value(r).expect("JSON");
        }
        self.client.set_message_data(gid, id, Some(&serde_json::to_vec(&v).expect("JSON")))?;
        if let Some(r) = rk {
            if self.markup_targets_me(gid, &m, &r, mentions)? {
                match r {
                    ReplyMarkup::Keyboard { .. } => {
                        self.app_put(&kb_key(gid), Some(&id.to_string()))?;
                        self.app_put::<String>(&used_key(gid), None)?;
                    }
                    ReplyMarkup::Remove { .. } => self.app_put::<String>(&kb_key(gid), None)?,
                    ReplyMarkup::Force { .. } => self.app_put(&force_key(gid), Some(&id.to_string()))?,
                }
            }
        }
        Ok(())
    }

    /// `selective`: only the members the text mentions and the sender of
    /// the message it answers (api.html ReplyKeyboardMarkup.selective).
    fn markup_targets_me(&mut self, gid: &[u8], m: &StoredMessage, r: &ReplyMarkup, mentions: &[String]) -> Result<bool, Error> {
        if !r.selective() || self.members(gid)?.len() <= 2 {
            return Ok(true);
        }
        let me = self.member_id().to_hex();
        let mentioned = mentions.iter().any(|x| *x == me)
            || crate::entities::stored(m).iter().any(|e| e.user.as_deref() == Some(me.as_str()));
        let replied = match crate::channel::message_re(m) {
            Some(re) => self.client.message(gid, &re)?.is_some_and(|o| o.sender == me),
            None => false,
        };
        Ok(mentioned || replied)
    }

    /// The reply keyboard a bot gave this device in the chat, if any.
    pub fn reply_keyboard(&self, gid: &[u8]) -> Result<Option<KeyboardView>, Error> {
        let Some(id) = self.app_get::<String>(&kb_key(gid))? else { return Ok(None) };
        let Some(m) = self.client.message(gid, &id)?.filter(|m| !m.deleted) else { return Ok(None) };
        let Some(markup @ ReplyMarkup::Keyboard { .. }) = message_markup(&m) else { return Ok(None) };
        let used = self.app_get::<String>(&used_key(gid))?.as_deref() == Some(id.as_str());
        Ok(Some(KeyboardView { msg: id, markup, used }))
    }

    /// A bot message asking this device to answer it (ForceReply), until
    /// this device sends something in the chat.
    pub fn force_reply(&self, gid: &[u8]) -> Result<Option<(String, Option<String>)>, Error> {
        let Some(id) = self.app_get::<String>(&force_key(gid))? else { return Ok(None) };
        let Some(m) = self.client.message(gid, &id)?.filter(|m| !m.deleted) else { return Ok(None) };
        Ok(match message_markup(&m) {
            Some(ReplyMarkup::Force { ph, .. }) => Some((id, ph)),
            _ => None,
        })
    }

    /// Done with the ForceReply (the person answered or dismissed it).
    pub fn clear_force_reply(&self, gid: &[u8]) -> Result<(), Error> {
        self.app_put::<String>(&force_key(gid), None)
    }

    /// The person pressed text button (`row`, `col`) of the reply keyboard
    /// of message `msg`: its text is sent, in a group as a reply to the
    /// bot's message (reference ChatActivityEnterView.didPressedBotButton).
    /// A one-time keyboard is then marked used. Request buttons have their
    /// own calls ([`Self::share_with_bot`], [`Self::send_location`], ...).
    pub fn press_key_button(&mut self, gid: &[u8], msg: &str, row: usize, col: usize) -> Result<String, Error> {
        let m = self.client.message(gid, msg)?.ok_or_else(|| Error::Usage("no such message".into()))?;
        let Some(ReplyMarkup::Keyboard { rows, one_time, .. }) = message_markup(&m) else { return Err(Error::Usage("that message has no keyboard".into())) };
        let b = rows.get(row).and_then(|r| r.get(col)).ok_or_else(|| Error::Usage("no such button".into()))?.clone();
        let direct = self.members(gid)?.len() <= 2;
        let o = crate::TextOptions { reply_to: (!direct).then(|| msg.to_string()), ..Default::default() };
        let id = match &b.req {
            None => self.send_text_with(gid, &b.text, &o)?,
            Some(KeyRequest::Contact) => {
                let me = self.account_id().to_string();
                let name = self.name().to_string();
                self.send_contact(gid, &me, &name)?
            }
            Some(_) => return Err(Error::Usage("this button asks for something: use its own call".into())),
        };
        if one_time {
            self.mark_keyboard_used(gid, msg)?;
        }
        Ok(id)
    }

    /// A one-time keyboard was used (it hides; its button opens it again).
    pub fn mark_keyboard_used(&self, gid: &[u8], msg: &str) -> Result<(), Error> {
        self.app_put(&used_key(gid), Some(&msg.to_string()))
    }

    /// Answers a `request_users` / `request_chat` button of the bot's
    /// message `msg` with the users or chat the person picked.
    pub fn share_with_bot(&mut self, gid: &[u8], msg: &str, req: i64, users: Vec<SharedUser>, chat: Option<SharedChat>) -> Result<(), Error> {
        let m = self.client.message(gid, msg)?.ok_or_else(|| Error::Usage("no such message".into()))?;
        let Some(ReplyMarkup::Keyboard { rows, .. }) = message_markup(&m) else { return Err(Error::Usage("that message has no keyboard".into())) };
        let wanted = rows.iter().flatten().find_map(|b| match &b.req {
            Some(KeyRequest::Users { id, max, .. }) if *id == req => Some(("users", *max)),
            Some(KeyRequest::Chat { id, .. }) if *id == req => Some(("chat", 1)),
            _ => None,
        });
        match wanted {
            Some(("users", max)) if !users.is_empty() && users.len() <= max as usize && chat.is_none() => {}
            Some(("chat", _)) if users.is_empty() && chat.is_some() => {}
            _ => return Err(Error::Usage("that is not what the button asks for".into())),
        }
        self.send_payload(gid, &Payload::Shared { req, msg: msg.to_string(), users, chat })?;
        Ok(())
    }

    // --- the bot's side: messages with buttons and keyboards ---

    /// A bot's text with any buttons and a reply keyboard.
    pub fn send_bot_text(&mut self, gid: &[u8], text: &str, o: &crate::TextOptions, kb: Vec<Vec<Button>>) -> Result<String, Error> {
        self.bot_only()?;
        if !crate::bots::valid_keyboard(&kb) {
            return Err(Error::Usage("buttons outside the limits".into()));
        }
        self.check_bot_extra(&o.bot)?;
        self.send_text_kb(gid, text, o, kb)
    }

    /// Changes a bot message's text (`Some`), formatting and buttons
    /// (`kb`: `Some(vec![])` removes them): editMessageText,
    /// editMessageCaption, editMessageReplyMarkup.
    pub fn edit_bot_message(&mut self, gid: &[u8], id: &str, text: Option<&str>, entities: Option<&[crate::entities::Entity]>, kb: Option<Vec<Vec<Button>>>) -> Result<(), Error> {
        self.bot_only()?;
        if kb.as_ref().is_some_and(|k| !crate::bots::valid_keyboard(k)) {
            return Err(Error::Usage("buttons outside the limits".into()));
        }
        let m = self.client.message(gid, id)?.filter(|m| !m.deleted).ok_or_else(|| Error::Usage("message to edit not found".into()))?;
        if m.sender != self.member_id().to_hex() {
            return Err(Error::Usage("message can't be edited".into()));
        }
        let mut v = data_obj(&m);
        let ents = match entities {
            Some(e) if m.kind == "text" => crate::entities::validate(text.unwrap_or(m.text.as_deref().unwrap_or_default()), e).map_err(Error::Usage)?,
            _ => crate::entities::stored(&m),
        };
        let new_text = match (text, m.kind.as_str()) {
            (Some(t), "text") => t.to_string(),
            (Some(t), "file") => {
                if t.chars().count() > crate::payload::MAX_CAPTION {
                    return Err(Error::Usage("caption is too long".into()));
                }
                v["caption"] = json!(t);
                v["cents"] = serde_json::to_value(entities.unwrap_or_default()).expect("JSON");
                t.to_string()
            }
            (Some(_), _) => return Err(Error::Usage("there is no text in the message to edit".into())),
            (None, _) => m.text.clone().unwrap_or_default(),
        };
        if let Some(k) = &kb {
            v["kb"] = serde_json::to_value(k).expect("JSON");
        }
        let data = if m.kind == "text" { crate::entities::with_entities(Some(serde_json::to_vec(&v).expect("JSON")), &ents) } else { Some(serde_json::to_vec(&v).expect("JSON")) };
        let is_text = m.kind == "text";
        let p = Payload::Edit { id: id.into(), text: new_text.clone(), ents: if is_text { ents } else { entities.map(<[_]>::to_vec).unwrap_or_default() }, kb };
        self.queue_payload(gid, &p, None, |s| {
            if is_text {
                s.client.edit_message(gid, id, &new_text, now(), None)?;
            }
            Ok(s.client.set_message_data(gid, id, data.as_deref())?)
        })?;
        Ok(())
    }

    /// An edit's new buttons or caption on a bot message (from `on_message`).
    pub(crate) fn on_bot_edit(&mut self, gid: &[u8], from: &MemberId, id: &str, text: &str, ents: Vec<crate::entities::Entity>, kb: Option<Vec<Vec<Button>>>) -> Result<bool, Error> {
        if self.bot_member(gid, from)?.is_none() {
            return Ok(false);
        }
        let Some(m) = self.client.message(gid, id)?.filter(|m| !m.deleted && m.sender == from.to_hex()) else { return Ok(false) };
        let mut v = data_obj(&m);
        if let Some(k) = kb {
            if crate::bots::valid_keyboard(&k) {
                v["kb"] = serde_json::to_value(&k).expect("JSON");
            }
        }
        if m.kind == "file" && text.chars().count() <= crate::payload::MAX_CAPTION {
            v["caption"] = json!(text);
            v["cents"] = serde_json::to_value(crate::entities::sanitize(text, ents)).expect("JSON");
        }
        self.client.set_message_data(gid, id, Some(&serde_json::to_vec(&v).expect("JSON")))?;
        Ok(m.kind != "text")
    }

    /// A file the chat already has (or the bot received) sent again by
    /// reference, with a caption and buttons (sendPhoto by `file_id`,
    /// copyMessage, an inline result).
    pub fn send_file_ref(&mut self, gid: &[u8], f: &FileInfo, caption: Option<&str>, cents: &[crate::entities::Entity], bx: Option<BotExtra>, reply_to: Option<&str>) -> Result<String, Error> {
        self.check_bot_extra(&bx.as_ref().map(|b| BotExtra { via: None, ..b.clone() }).filter(|b| !b.is_empty()))?;
        if !self.chat_on(gid, "chat.media")? || (f.voice && !self.chat_on(gid, "chat.voice")?) {
            return Err(Error::Feature("LOCKED_BY_CHAT".into()));
        }
        if f.view_once {
            return Err(Error::Usage("view-once files cannot be sent again".into()));
        }
        let cents = if cents.is_empty() { Vec::new() } else { crate::entities::validate(caption.unwrap_or_default(), cents).map_err(Error::Usage)? };
        let info = FileInfo { msg_id: new_id(), fwd: false, topic: None, album: None, caption: caption.map(str::to_string).or(f.caption.clone()), cents, bx: bx.filter(|b| !b.is_empty()), ..f.clone() };
        if !info.is_valid() {
            return Err(Error::Usage("caption is too long".into()));
        }
        let mut data = serde_json::to_value(&info).expect("JSON");
        if let Some(b) = &info.bx {
            if !b.kb.is_empty() {
                data["kb"] = serde_json::to_value(&b.kb).expect("JSON");
            }
            if let Some(v) = &b.via {
                data["via"] = json!(v);
            }
            if let Some(r) = &b.rk {
                data["rk"] = serde_json::to_value(r).expect("JSON");
            }
        }
        if let (Some(r), Some(o)) = (reply_to, data.as_object_mut()) {
            o.insert("re".into(), json!(r));
        }
        let me = self.member_id();
        let id = info.msg_id.clone();
        let bytes = serde_json::to_vec(&data).expect("JSON");
        self.queue_payload(gid, &Payload::File(info.clone()), Some(&id), |s| s.store(gid, &id, &me, "file", Some(info.name.clone()), Some(bytes), None).map(|_| ()))?;
        Ok(id)
    }

    /// A place or venue with a bot's buttons (sendLocation, sendVenue) or "via".
    pub fn send_place_with(&mut self, gid: &[u8], lat: f64, lon: f64, accuracy_m: Option<u32>, title: Option<&str>, venue: Option<Venue>, bx: Option<BotExtra>) -> Result<String, Error> {
        self.check_bot_extra(&bx.as_ref().map(|b| BotExtra { via: None, ..b.clone() }).filter(|b| !b.is_empty()))?;
        if venue.as_ref().is_some_and(|v| v.addr.trim().is_empty() || v.addr.chars().count() > 256) {
            return Err(Error::Usage("a venue has an address of 1 to 256 characters".into()));
        }
        if venue.is_some() && title.is_none_or(|t| t.trim().is_empty()) {
            return Err(Error::Usage("a venue has a title".into()));
        }
        self.send_place_full(gid, lat, lon, accuracy_m, title, None, venue, bx.filter(|b| !b.is_empty()))
    }

    /// Whether chat feature `key` is applied in the chat (`chat.topics`, `chat.bots`, ...).
    pub fn chat_feature_on(&mut self, gid: &[u8], key: &str) -> Result<bool, Error> {
        Ok(self.chat_feature(gid, key)?.0)
    }

    /// Uploads bytes as an encrypted blob (a bot's inline result
    /// thumbnail or photo, a sticker file): whoever gets the reference opens it.
    pub fn upload_public_blob(&self, bytes: &[u8]) -> Result<BlobRef, Error> {
        self.upload_blob(bytes)
    }

    /// Downloads and opens a blob reference (at most `max` bytes).
    pub fn fetch_blob(&self, r: &BlobRef, max: u64) -> Result<Vec<u8>, Error> {
        Ok(self.download_blob(r, max)?.to_vec())
    }

    // --- dice ---

    fn dice_key(&self) -> Result<ed25519_dalek::VerifyingKey, Error> {
        use base64::Engine as _;
        let b64 = match self.app_get::<String>(DICE_KEY)? {
            Some(k) => k,
            None => {
                let v = self.api.bots(&self.creds, Method::GET, "/v1/dice/key", None)?;
                let k = v["key"].as_str().ok_or_else(|| Error::Protocol("no dice key".into()))?.to_string();
                self.app_put(DICE_KEY, Some(&k))?;
                k
            }
        };
        let bytes: [u8; 32] = base64::engine::general_purpose::STANDARD.decode(&b64).ok().and_then(|b| b.try_into().ok()).ok_or_else(|| Error::Usage("bad dice key".into()))?;
        ed25519_dalek::VerifyingKey::from_bytes(&bytes).map_err(|_| Error::Usage("bad dice key".into()))
    }

    /// Throws a die (`sendDice`; the reference's dice emoji): the server
    /// draws the face and signs it for this message id, so every receiver
    /// can check that the sender did not pick it.
    pub fn send_dice(&mut self, gid: &[u8], emoji: &str, bx: Option<BotExtra>, reply_to: Option<&str>) -> Result<String, Error> {
        if dice_faces(emoji).is_none() {
            return Err(Error::Usage("emoji is one of 🎲 🎯 🏀 ⚽ 🎳 🎰".into()));
        }
        self.check_bot_extra(&bx)?;
        self.check_send_reply(gid, reply_to)?;
        let id = new_id();
        let v = self.api.bots(&self.creds, Method::POST, "/v1/dice", Some(&json!({ "id": id, "emoji": emoji })))?;
        let value = v["value"].as_u64().ok_or_else(|| Error::Protocol("no dice value".into()))? as u32;
        let sig = v["sig"].as_str().unwrap_or_default().to_string();
        let mut data = json!({ "emoji": emoji, "value": value, "sig": sig });
        if let Some(b) = &bx {
            if !b.kb.is_empty() {
                data["kb"] = serde_json::to_value(&b.kb).expect("JSON");
            }
        }
        if let Some(r) = reply_to {
            data["re"] = json!(r);
        }
        let me = self.member_id();
        let p = Payload::Dice { id: id.clone(), emoji: emoji.into(), value, sig, bx: bx.filter(|b| !b.is_empty()) };
        let bytes = serde_json::to_vec(&data).expect("JSON");
        self.queue_payload(gid, &p, Some(&id), |s| s.store(gid, &id, &me, "dice", Some(emoji.to_string()), Some(bytes), None).map(|_| ()))?;
        Ok(id)
    }

    /// A die message, its face checked against the server's signature.
    pub fn dice(&self, gid: &[u8], id: &str) -> Result<Option<DiceView>, Error> {
        let Some(m) = self.client.message(gid, id)?.filter(|m| m.kind == "dice") else { return Ok(None) };
        let Some((emoji, value, sig)) = stored_dice(&m) else { return Ok(None) };
        let verified = match (self.dice_key(), base64::Engine::decode(&base64::engine::general_purpose::STANDARD, &sig)) {
            (Ok(k), Ok(s)) => ed25519_dalek::Signature::from_slice(&s).is_ok_and(|s| k.verify_strict(&dice_signed_bytes(id, &emoji, value), &s).is_ok()),
            _ => false,
        };
        Ok(Some(DiceView { emoji, value, verified }))
    }

    // --- games ---

    /// Sends one of the bot's BotFather games (`sendGame`). Without
    /// buttons the first one is "Play <title>" (api.html sendGame
    /// reply_markup: "If empty, one 'Play game_title' button will be shown").
    pub fn send_game(&mut self, gid: &[u8], short: &str, kb: Vec<Vec<Button>>, reply_to: Option<&str>) -> Result<String, Error> {
        let account = self.bot_self()?.ok_or_else(|| Error::Usage("only a bot's device sends games".into()))?;
        let app = self.bot_apps(&account)?.into_iter().find(|a| a.kind == "game" && a.short_name == short).ok_or_else(|| Error::Usage("game not found".into()))?;
        let kb = if kb.is_empty() { vec![vec![Button { game: true, ..Button::link(&format!("Play {}", app.title), "") }]] } else { kb };
        if !kb.first().and_then(|r| r.first()).is_some_and(|b| b.game) || !crate::bots::valid_keyboard(&kb) {
            return Err(Error::Usage("the first button of a game must be its callback_game button".into()));
        }
        self.check_send_reply(gid, reply_to)?;
        let id = new_id();
        let game = GameInfo { id: id.clone(), short: app.short_name.clone(), title: app.title.clone(), desc: app.description.clone(), photo: app.photo.clone(), gif: app.gif.clone(), bx: Some(BotExtra { kb: kb.clone(), ..Default::default() }) };
        let mut data = json!({ "game": game, "kb": kb });
        if let Some(r) = reply_to {
            data["re"] = json!(r);
        }
        let me = self.member_id();
        let bytes = serde_json::to_vec(&data).expect("JSON");
        let title = app.title.clone();
        self.queue_payload(gid, &Payload::Game(game), Some(&id), |s| s.store(gid, &id, &me, "game", Some(title), Some(bytes), None).map(|_| ()))?;
        Ok(id)
    }

    /// setGameScore: the bot keeps the table of game message `msg`; a
    /// lower score than the player's best is refused unless `force`. The
    /// chat gets "<player> scored <n> in <game>" unless `quiet`.
    pub fn set_game_score(&mut self, gid: &[u8], msg: &str, user: &MemberId, score: i64, force: bool, quiet: bool) -> Result<(), Error> {
        self.bot_only()?;
        let m = self.client.message(gid, msg)?.filter(|m| m.kind == "game" && m.sender == self.member_id().to_hex()).ok_or_else(|| Error::Usage("game message not found".into()))?;
        let _ = m;
        if score < 0 {
            return Err(Error::Usage("score must be non-negative".into()));
        }
        let mut t: BTreeMap<String, i64> = self.app_get(&scores_key(gid, msg))?.unwrap_or_default();
        let old = t.get(&user.to_hex()).copied();
        if old.is_some_and(|o| o >= score) && !force {
            return Err(Error::Usage("BOT_SCORE_NOT_MODIFIED".into()));
        }
        t.insert(user.to_hex(), score);
        self.app_put(&scores_key(gid, msg), Some(&t))?;
        if !quiet {
            self.send_payload(gid, &Payload::GameScore { id: msg.to_string(), user: user.to_hex(), score })?;
        }
        Ok(())
    }

    /// The best scores of game message `msg`, highest first (as this device knows them).
    pub fn game_scores(&self, gid: &[u8], msg: &str) -> Result<Vec<(String, i64)>, Error> {
        let t: BTreeMap<String, i64> = self.app_get(&scores_key(gid, msg))?.unwrap_or_default();
        let mut v: Vec<(String, i64)> = t.into_iter().collect();
        v.sort_by(|a, b| b.1.cmp(&a.1).then(a.0.cmp(&b.0)));
        Ok(v)
    }

    /// The person presses the game button of game message `msg`: the bot
    /// answers with the game's URL ([`Event::CallbackAnswer`] `url`).
    pub fn press_game(&mut self, gid: &[u8], msg: &str) -> Result<String, Error> {
        let m = self.client.message(gid, msg)?.ok_or_else(|| Error::Usage("no such message".into()))?;
        let sender = MemberId::from_hex(&m.sender).ok_or_else(|| Error::Usage("no such message".into()))?;
        if self.bot_member(gid, &sender)?.is_none() || !crate::bots::message_buttons(&m).iter().flatten().any(|b| b.game) {
            return Err(Error::Usage("that message has no game".into()));
        }
        let qid = new_id();
        self.client.set_app_data(&crate::bots::press_key_pub(gid, &qid), Some(m.sender.as_bytes()))?;
        self.app_put(&game_press_key(gid, &qid), Some(&true))?;
        self.send_payload(gid, &Payload::Callback { id: qid.clone(), msg: msg.to_string(), data: String::new(), bot: m.sender, game: true })?;
        Ok(qid)
    }

    pub(crate) fn was_game_press(&self, gid: &[u8], id: &str) -> Result<bool, Error> {
        Ok(self.app_get::<bool>(&game_press_key(gid, id))?.unwrap_or(false))
    }

    // --- inline mode ---

    /// The chat an inline query to `bot` goes through: the chat itself if
    /// the bot is in it, else the person's 1:1 chat with the bot (made now
    /// if there is none, as when one starts a bot).
    pub fn inline_lane(&mut self, target: &[u8], bot: &str) -> Result<(Vec<u8>, MemberId), Error> {
        let find = |s: &mut Session, gid: &[u8]| -> Result<Option<MemberId>, Error> {
            Ok(s.members(gid)?.into_iter().find(|m| m.bot.as_deref() == Some(bot)).map(|m| m.id))
        };
        if self.group_ids()?.iter().any(|x| x == target) && self.chat_feature(target, "chat.bots")?.0 {
            if let Some(m) = find(self, target)? {
                return Ok((target.to_vec(), m));
            }
        }
        for gid in self.group_ids()? {
            if self.members(&gid)?.len() == 2 && self.group_status(&gid)? == crate::GroupStatus::Accepted {
                if let Some(m) = find(self, &gid)? {
                    return Ok((gid, m));
                }
            }
        }
        let gid = self.create_group()?;
        self.add_bot(&gid, bot)?;
        self.refresh_bots(&gid)?;
        let m = find(self, &gid)?.ok_or_else(|| Error::Usage("the bot could not be reached".into()))?;
        Ok((gid, m))
    }

    /// Sends inline query `query` ("@bot query" in the input of chat
    /// `target`) to the bot only. `offset`: the `next` of an earlier answer
    /// (more results). `location`: for bots that ask for it, when the
    /// person allowed it. Returns the query id; the answer arrives as
    /// [`Event::InlineResults`].
    pub fn inline_query(&mut self, target: &[u8], bot: &str, query: &str, offset: &str, location: Option<(f64, f64)>) -> Result<String, Error> {
        if query.chars().count() > MAX_QUERY || offset.len() > MAX_OFFSET {
            return Err(Error::Usage(format!("an inline query has at most {MAX_QUERY} characters")));
        }
        let info = self.bot_info(bot)?.ok_or_else(|| Error::Usage("not a bot".into()))?;
        if !info.inline {
            return Err(Error::Usage("this bot has no inline mode".into()));
        }
        let (lane, member) = self.inline_lane(target, bot)?;
        let ct = if lane == target && self.members(target)?.len() <= 2 {
            "sender"
        } else {
            let s = self.group_settings(target)?;
            if s.channel {
                "channel"
            } else if self.members(target)?.len() <= 2 {
                "private"
            } else {
                "supergroup"
            }
        };
        let loc = if info.inline_geo { location.and_then(|(a, b)| Some(((a * 1e7).round() as i64, (b * 1e7).round() as i64)).filter(|_| a.abs() <= 90.0 && b.abs() <= 180.0)) } else { None };
        let id = new_id();
        self.app_put(&pending_key(&id), Some(&Pending { member: member.to_hex(), bot: bot.to_string(), lane: g(&lane), target: g(target), q: query.to_string() }))?;
        self.send_payload(&lane, &Payload::InlineQuery { id: id.clone(), bot: member.to_hex(), q: query.to_string(), off: offset.to_string(), ct: ct.into(), loc })?;
        Ok(id)
    }

    /// The bot's answer to inline query `id`, once it arrived.
    pub fn inline_answer(&self, id: &str) -> Result<Option<InlineAnswer>, Error> {
        self.app_get(&answer_key(id))
    }

    /// Sends result `result` of inline query `id` into the chat it was
    /// typed in, "via @bot"; tells the bot which one was chosen as often
    /// as its `/setinlinefeedback` asks.
    pub fn send_inline_result(&mut self, id: &str, result: &str, reply_to: Option<&str>) -> Result<String, Error> {
        let a = self.inline_answer(id)?.ok_or_else(|| Error::Usage("no such inline answer".into()))?;
        let r = a.results.iter().find(|r| r.id == result).cloned().ok_or_else(|| Error::Usage("no such result".into()))?;
        let target = hex::decode(&a.target).map_err(|_| Error::Usage("bad chat".into()))?;
        if !self.chat_allows(&target, "chat.bots")? {
            return Err(Error::Feature("LOCKED_BY_CHAT".into()));
        }
        let bx = BotExtra { kb: r.kb.clone(), rk: None, via: Some(a.bot.clone()) };
        let sent = match r.msg.clone() {
            InlineContent::Text { text, ents, no_preview: _ } => {
                let o = crate::TextOptions { reply_to: reply_to.map(str::to_string), entities: ents, bot: Some(BotExtra { kb: Vec::new(), ..bx.clone() }), ..Default::default() };
                let mut kb = r.kb.clone();
                kb.iter_mut().for_each(|row| row.retain(|b| b.kind() != "callback" && b.kind() != "game"));
                kb.retain(|row| !row.is_empty());
                self.send_text_kb(&target, &text, &o, kb)?
            }
            InlineContent::File(f) => self.send_file_ref(&target, &f, None, &[], Some(bx), reply_to)?,
            InlineContent::Location(l) => {
                let t = l.label.clone();
                self.send_place_with(&target, l.lat_e7 as f64 / 1e7, l.lon_e7 as f64 / 1e7, l.accuracy_m, t.as_deref(), l.venue.clone(), Some(bx))?
            }
            InlineContent::Sticker { pack, index, emoji } => self.send_sticker_ref(&target, pack, index, &emoji, Some(bx))?,
            InlineContent::Game { .. } => return Err(Error::Usage("games are sent by the bot itself".into())),
        };
        let feedback = self.cached_bot(&a.bot)?.map(|i| i.inline_feedback).unwrap_or(0);
        if feedback > 0 {
            let mut b = [0u8; 4];
            getrandom::getrandom(&mut b).map_err(|e| Error::Protocol(e.to_string()))?;
            if u32::from_le_bytes(b) % feedback == 0 {
                let lane = hex::decode(&a.lane).map_err(|_| Error::Usage("bad chat".into()))?;
                if let Some(p) = self.app_get::<Pending>(&pending_key(id))? {
                    let _ = self.send_payload(&lane, &Payload::InlineChosen { id: id.to_string(), bot: p.member, res: result.to_string(), q: a.query.clone() });
                }
            }
        }
        Ok(sent)
    }

    /// A sticker by its pack reference (inline results, a bot's sendSticker by `file_id`).
    pub fn send_sticker_ref(&mut self, gid: &[u8], pack: BlobRef, index: u32, emoji: &str, bx: Option<BotExtra>) -> Result<String, Error> {
        self.check_bot_extra(&bx.as_ref().map(|b| BotExtra { via: None, ..b.clone() }).filter(|b| !b.is_empty()))?;
        if !self.chat_feature(gid, "chat.stickers")?.0 {
            return Err(Error::Feature("LOCKED_BY_CHAT".into()));
        }
        let id = new_id();
        let me = self.member_id();
        let mut data = json!({ "pack": pack.id, "index": index });
        if let Some(b) = &bx {
            if !b.kb.is_empty() {
                data["kb"] = serde_json::to_value(&b.kb).expect("JSON");
            }
            if let Some(v) = &b.via {
                data["via"] = json!(v);
            }
        }
        let p = Payload::Sticker { id: id.clone(), pack, index, emoji: emoji.to_string(), bx: bx.filter(|b| !b.is_empty()) };
        let bytes = serde_json::to_vec(&data).expect("JSON");
        self.queue_payload(gid, &p, Some(&id), |s| s.store(gid, &id, &me, "sticker", Some(emoji.to_string()), Some(bytes), None).map(|_| ()))?;
        Ok(id)
    }

    /// The bot answers inline query `id` (answerInlineQuery): only the asker gets it.
    #[allow(clippy::too_many_arguments)]
    pub fn answer_inline(&mut self, id: &str, results: Vec<InlineResult>, next: Option<String>, button: Option<InlineButton>, cache: Option<u32>, personal: bool) -> Result<(), Error> {
        self.bot_only()?;
        let (gid_hex, to): (String, String) = self.app_get(&bot_query_key(id))?.ok_or_else(|| Error::Usage("query is too old or query ID is invalid".into()))?;
        let gid = hex::decode(gid_hex).map_err(|_| Error::Usage("bad chat".into()))?;
        if results.len() > MAX_RESULTS {
            return Err(Error::Usage(format!("at most {MAX_RESULTS} results")));
        }
        let mut ids = std::collections::BTreeSet::new();
        for r in &results {
            if r.id.is_empty() || r.id.len() > 64 || !ids.insert(r.id.clone()) {
                return Err(Error::Usage("result ids are unique, 1-64 bytes".into()));
            }
            if !crate::bots::valid_keyboard(&r.kb) {
                return Err(Error::Usage("result buttons outside the limits".into()));
            }
        }
        if next.as_ref().is_some_and(|n| n.len() > MAX_OFFSET) {
            return Err(Error::Usage("next_offset is at most 64 bytes".into()));
        }
        let p = Payload::InlineResults { id: id.to_string(), to, res: results, next, btn: button, cache, personal };
        if p.encode().len() > MAX_ANSWER_BYTES {
            return Err(Error::Usage("the answer is too large".into()));
        }
        self.send_payload(&gid, &p)?;
        self.app_put::<(String, String)>(&bot_query_key(id), None)?;
        Ok(())
    }

    // --- receiving ---

    /// Inline mode, games, dice and shares as they arrive (lib.rs routes them here).
    pub(crate) fn on_bot_kit(&mut self, gid: &[u8], from: MemberId, p: Payload, franking: Option<Vec<u8>>, events: &mut Vec<Event>) -> Result<(), Error> {
        let drop = |events: &mut Vec<Event>, why: &str| events.push(Event::Dropped { reason: why.to_string() });
        let me = self.member_id().to_hex();
        match p {
            Payload::InlineQuery { id, bot, q, off, ct, loc } => {
                if bot != me || !self.is_bot_device()? || !valid_hex_id(&id) || q.chars().count() > MAX_QUERY || off.len() > MAX_OFFSET || ct.len() > 16 {
                    return Ok(drop(events, "inline query: not for this bot"));
                }
                if self.blocked_sender(gid, &from)? {
                    return Ok(drop(events, "inline query: from a blocked account"));
                }
                self.app_put(&bot_query_key(&id), Some(&(g(gid), from.to_hex())))?;
                // Latitude and longitude ×10^7, as sent.
                events.push(Event::InlineQuery { group: gid.to_vec(), id, from, query: q, offset: off, chat_type: ct, location: loc });
            }
            Payload::InlineResults { id, to, res, next, btn, cache, personal: _ } => {
                let Some(pend) = self.app_get::<Pending>(&pending_key(&id))? else { return Ok(drop(events, "inline results: no such query")) };
                if to != me || pend.member != from.to_hex() || pend.lane != g(gid) || res.len() > MAX_RESULTS {
                    return Ok(drop(events, "inline results: not for a query of this device"));
                }
                let res: Vec<InlineResult> = res.into_iter().filter(|r| crate::bots::valid_keyboard(&r.kb) && r.id.len() <= 64).collect();
                let a = InlineAnswer { query: pend.q.clone(), bot: pend.bot.clone(), lane: pend.lane.clone(), target: pend.target.clone(), results: res, next, button: btn, at: now(), cache };
                self.app_put(&answer_key(&id), Some(&a))?;
                events.push(Event::InlineResults { group: hex::decode(&pend.target).unwrap_or_default(), id });
            }
            Payload::InlineChosen { id, bot, res, q } => {
                if bot != me || !self.is_bot_device()? || res.len() > 64 || q.chars().count() > MAX_QUERY {
                    return Ok(drop(events, "chosen inline result: not for this bot"));
                }
                events.push(Event::InlineChosen { group: gid.to_vec(), from, query_id: id, result: res, query: q });
            }
            Payload::Shared { req, msg, users, chat } => {
                if !self.is_bot_device()? {
                    return Ok(());
                }
                // A keyboard button of this bot's message, or a button the bot
                // prepared for its mini app (savePreparedKeyboardButton, webapp.rs).
                let prepared = msg.strip_prefix(WEBAPP_SHARED).is_some_and(|id| !id.is_empty() && id.len() <= 64);
                if !(prepared || self.client.message(gid, &msg)?.is_some_and(|m| m.sender == me)) || users.len() > 10 {
                    return Ok(drop(events, "shared: not for a button of this bot"));
                }
                events.push(Event::Shared { group: gid.to_vec(), from, request: req, users, chat });
            }
            Payload::Dice { id, emoji, value, sig, bx } => {
                let Some(faces) = dice_faces(&emoji) else { return Ok(drop(events, "dice: unknown emoji")) };
                if !(1..=faces).contains(&value) || sig.len() > 200 || id.len() > crate::rich_media::MAX_ID {
                    return Ok(drop(events, "dice: malformed"));
                }
                let data = json!({ "emoji": emoji, "value": value, "sig": sig });
                if !self.store(gid, &id, &from, "dice", Some(emoji.clone()), Some(serde_json::to_vec(&data).expect("JSON")), franking)? {
                    return Ok(drop(events, "duplicate message id"));
                }
                self.on_new_message(gid, false)?;
                if let Some(b) = bx {
                    self.apply_bot_extra(gid, &from, &id, b, &[])?;
                }
                events.push(Event::Dice { group: gid.to_vec(), id, from, emoji, value });
            }
            Payload::Game(gm) => {
                if self.bot_member(gid, &from)?.is_none() {
                    return Ok(drop(events, "game: only bots send games"));
                }
                if gm.title.chars().count() > 64 || gm.desc.chars().count() > 500 || gm.short.len() > 64 {
                    return Ok(drop(events, "game: malformed"));
                }
                let kb = gm.bx.as_ref().map(|b| b.kb.clone()).filter(|k| crate::bots::valid_keyboard(k)).unwrap_or_default();
                let data = json!({ "game": GameInfo { bx: None, ..gm.clone() }, "kb": kb });
                if !self.store(gid, &gm.id, &from, "game", Some(gm.title.clone()), Some(serde_json::to_vec(&data).expect("JSON")), franking)? {
                    return Ok(drop(events, "duplicate message id"));
                }
                self.on_new_message(gid, false)?;
                events.push(Event::Game { group: gid.to_vec(), id: gm.id, from, title: gm.title });
            }
            Payload::GameScore { id, user, score } => {
                let ok = self.client.message(gid, &id)?.is_some_and(|m| m.kind == "game" && m.sender == from.to_hex());
                if !ok || MemberId::from_hex(&user).is_none() || score < 0 {
                    return Ok(drop(events, "game score: not for a game of the sender"));
                }
                let mut t: BTreeMap<String, i64> = self.app_get(&scores_key(gid, &id))?.unwrap_or_default();
                t.insert(user.clone(), score);
                self.app_put(&scores_key(gid, &id), Some(&t))?;
                let line = new_id();
                let data = json!({ "game": id, "user": user, "score": score, "re": id });
                self.store(gid, &line, &from, "game_score", Some(score.to_string()), Some(serde_json::to_vec(&data).expect("JSON")), None)?;
                events.push(Event::GameScore { group: gid.to_vec(), game: id, user: MemberId::from_hex(&user).expect("checked"), score });
            }
            _ => drop(events, "not a bot message"),
        }
        Ok(())
    }

    /// This device sent something in the chat: a ForceReply is answered.
    pub(crate) fn note_own_send(&self, gid: &[u8]) -> Result<(), Error> {
        if self.client.app_data(&force_key(gid))?.is_some() {
            self.clear_force_reply(gid)?;
        }
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn buttons_have_one_kind() {
        assert!(valid_button(&Button::callback("A", "a")));
        assert!(valid_button(&Button::link("Site", "https://example.com")));
        assert!(!valid_button(&Button::link("Bad", "javascript:alert(1)")));
        let mut b = Button::callback("A", "a");
        b.url = Some("https://example.com".into());
        assert!(!valid_button(&b), "two kinds");
        let sw = Button { sw: Some(SwitchInline { q: "cats".into(), cur: true, chosen: None }), ..Button::link("Search", "") };
        assert!(valid_button(&sw) && sw.kind() == "switch");
        let copy = Button { copy: Some("ABC-123".into()), ..Button::link("Copy", "") };
        assert!(valid_button(&copy));
        let game = Button { game: true, ..Button::link("Play", "") };
        assert_eq!(game.kind(), "game");
        assert!(valid_button(&game));
        let styled = Button { style: Some("pink".into()), ..Button::callback("A", "a") };
        assert!(!valid_button(&styled));
        // Older apps read a url button: `data` is always written.
        let v = serde_json::to_value(Button::link("Site", "https://example.com")).unwrap();
        assert_eq!(v, json!({ "text": "Site", "data": "", "url": "https://example.com" }));
        let old: Button = serde_json::from_value(json!({ "text": "A", "data": "a" })).unwrap();
        assert_eq!(old, Button::callback("A", "a"));
    }

    #[test]
    fn markups_round_trip_and_have_limits() {
        let k = ReplyMarkup::Keyboard {
            rows: vec![vec![KeyButton { text: "Yes".into(), style: None, req: None }, KeyButton { text: "Where".into(), style: None, req: Some(KeyRequest::Location) }]],
            persistent: false,
            resize: true,
            one_time: true,
            ph: Some("Pick".into()),
            sel: false,
        };
        let s = serde_json::to_string(&k).unwrap();
        assert_eq!(s, r#"{"k":"keyboard","rows":[[{"text":"Yes"},{"text":"Where","req":{"r":"location"}}]],"resize":true,"one_time":true,"ph":"Pick"}"#);
        assert_eq!(serde_json::from_str::<ReplyMarkup>(&s).unwrap(), k);
        assert!(k.is_valid());
        assert!(!ReplyMarkup::Force { ph: Some("x".repeat(65)), sel: false }.is_valid());
        assert!(!ReplyMarkup::Keyboard { rows: vec![], persistent: false, resize: false, one_time: false, ph: None, sel: false }.is_valid());
        let users = KeyButton { text: "Pick".into(), style: None, req: Some(KeyRequest::Users { id: 1, max: 11, bot: None, name: false, username: false }) };
        assert!(!users.is_valid());
    }

    #[test]
    fn dice_faces_and_signature_bytes() {
        assert_eq!(dice_faces("🎰"), Some(64));
        assert_eq!(dice_faces("🏀"), Some(5));
        assert_eq!(dice_faces("x"), None);
        assert_ne!(dice_signed_bytes("a", "🎲", 1), dice_signed_bytes("a", "🎲", 2));
        assert_ne!(dice_signed_bytes("ab", "🎲", 1), dice_signed_bytes("a", "b🎲", 1));
    }
}
