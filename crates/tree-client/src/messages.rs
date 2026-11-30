//! Chat messages on top of the group: send and receive text and files,
//! edits, deletion for everyone, reactions, disappearing messages and
//! view-once files, with history kept in the encrypted device database.
//!
//! The group's chat settings (PROTOCOL.md 6.11) are enforced by every device
//! on both sides: a device refuses to send what the admins released, and
//! drops what another (modified) client sends anyway.
//!
//! | Setting | Default | Effect |
//! | --- | --- | --- |
//! | `chat.media` | applied | files allowed |
//! | `chat.edit` | applied, option = window (duration, default 24 h) | own messages editable within the window |
//! | `chat.delete_for_all` | applied, option = window (duration, default 24 h) | own messages deletable for everyone within the window |
//! | `chat.reactions` | applied | reactions allowed |
//! | `chat.view_once` | applied | view-once files allowed |
//! | `chat.disappearing` | released; option = duration (`90`, `30m`, `1h`, `1d`, `2w`; default `1d`) | every message expires that long after it arrives |
//! | `chat.voice` | applied | voice messages allowed |
//! | `chat.formatting` | applied | formatting markup is shown; released: shown as plain text |
//! | `chat.mention_all` | applied, option `admins` (default) or `all` | who may @all; otherwise the @all is ignored |
//! | `chat.screenshot_block` | released | the apps block screenshots of the chat (also per user) |
//! | `chat.gifs`, `chat.video_notes` | applied | files flagged as a GIF / a video note allowed (`relay.rs`, `rich_media.rs`) |
//!
//! Windows are measured with this device's own clock from when it received
//! (or sent) the original, never from a time the sender claims.

use std::time::{SystemTime, UNIX_EPOCH};

use tree_core::features::{self, Registry, State};
use tree_core::storage::messages::StoredMessage;
use tree_core::MemberId;

use crate::media::{MediaMeta, SendOptions, Source};
use crate::payload::{FileInfo, Payload};
use crate::{Error, Event, GroupStatus, Session};

/// Default edit / delete-for-all window (design: 24 hours).
pub const DEFAULT_WINDOW: i64 = 24 * 3600;
/// Mentions per message.
pub const MAX_MENTIONS: usize = 50;

/// How a text is sent.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct TextOptions {
    /// The text uses Tree's formatting markup.
    pub formatted: bool,
    pub mentions: Vec<MemberId>,
    /// @all.
    pub all: bool,
    /// A preview of a link in the text, made by this device's app
    /// (`user.link_preview`).
    pub preview: Option<crate::payload::LinkPreview>,
    /// Silent send: the receivers' apps do not notify (APP_PROTOCOL.md 1).
    pub silent: bool,
    /// The topic to send it in (`chat.topics`).
    pub topic: Option<String>,
    /// The message this answers; in a private channel, the post a comment
    /// is on (`channel.comments`, `channel.rs`).
    pub reply_to: Option<String>,
    /// The part of `reply_to` quoted (at most [`MAX_QUOTE`] characters).
    pub quote: Option<String>,
    /// A message of another chat this answers (copied; see [`crate::payload::ExtReply`]).
    pub ext_reply: Option<crate::payload::ExtReply>,
    /// Formatting as entities over the text (`entities.rs`): what the app's
    /// editor applied, checked here ([`crate::entities::validate`]); dropped
    /// (plain text sent) where the chat released `chat.formatting`.
    pub entities: Vec<crate::entities::Entity>,
    /// A bot's reply keyboard, or "via @bot" (`bot_kit.rs`).
    pub bot: Option<crate::bot_kit::BotExtra>,
}

/// Longest quote of an answered message, in characters.
pub const MAX_QUOTE: usize = 1024;

/// A quote goes into the stored message's data (`quote`).
pub(crate) fn with_quote(data: Option<Vec<u8>>, quote: Option<&str>) -> Option<Vec<u8>> {
    let Some(q) = quote else { return data };
    let mut v: serde_json::Value = data.as_deref().and_then(|d| serde_json::from_slice(d).ok()).unwrap_or_else(|| serde_json::json!({}));
    v["quote"] = q.into();
    Some(serde_json::to_vec(&v).expect("JSON"))
}

impl Session {
    /// Whether `quote` is text of message `re` (true when this device does
    /// not hold that message: it cannot check, and shows the quote as sent).
    pub(crate) fn quote_fits(&self, gid: &[u8], re: &str, quote: &str) -> Result<bool, Error> {
        Ok(match self.client.message(gid, re)? {
            // Apps quote the shown text, so markup marks are left out of both.
            Some(m) => m.text.as_deref().is_some_and(|t| {
                let bare = |s: &str| s.chars().filter(|c| !"*_~`|".contains(*c)).collect::<String>();
                t.contains(quote) || bare(t).contains(&bare(quote))
            }),
            None => true,
        })
    }
}

/// A reply from another chat goes into the stored message's data (`xr`).
pub(crate) fn with_ext_reply(data: Option<Vec<u8>>, x: Option<&crate::payload::ExtReply>) -> Option<Vec<u8>> {
    let Some(x) = x else { return data };
    let mut v: serde_json::Value = data.as_deref().and_then(|d| serde_json::from_slice(d).ok()).unwrap_or_else(|| serde_json::json!({}));
    v["xr"] = serde_json::to_value(x).expect("JSON");
    Some(serde_json::to_vec(&v).expect("JSON"))
}

pub(crate) fn now() -> i64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_secs() as i64).unwrap_or(0)
}

pub(crate) fn new_id() -> String {
    let mut b = [0u8; 16];
    getrandom::getrandom(&mut b).expect("operating system random number generator failed");
    hex::encode(b)
}

fn screenshot_key(gid: &[u8]) -> String {
    format!("screenshot/{}", hex::encode(gid))
}

/// What a stored text keeps besides its text: formatting, a preview, the
/// silent flag and its topic.
pub(crate) fn text_data(formatted: bool, preview: Option<&crate::payload::LinkPreview>, silent: bool) -> Option<Vec<u8>> {
    text_data_in(formatted, preview, silent, None)
}

pub(crate) fn text_data_in(formatted: bool, preview: Option<&crate::payload::LinkPreview>, silent: bool, topic: Option<&str>) -> Option<Vec<u8>> {
    if !formatted && preview.is_none() && !silent && topic.is_none() {
        return None;
    }
    let mut v = serde_json::json!({});
    if let Some(t) = topic {
        v["topic"] = t.into();
    }
    if formatted {
        v["fmt"] = true.into();
    }
    if silent {
        v["silent"] = true.into();
    }
    if let Some(p) = preview {
        v["preview"] = serde_json::to_value(p).expect("JSON");
    }
    Some(serde_json::to_vec(&v).expect("JSON"))
}

impl Session {
    /// A chat feature as the group's admins set it (or its default).
    /// A permanently locked key (`chat.e2e`) always has its locked value,
    /// whatever the group settings hold.
    pub(crate) fn chat_feature(&mut self, gid: &[u8], key: &str) -> Result<(bool, Option<String>), Error> {
        let st = Registry::standard().status(key)?;
        if st.locked_by.is_none() {
            if let Some(s) = self.group_settings(gid)?.features.get(key) {
                return Ok((s.applied, s.option.clone()));
            }
        }
        Ok((st.state == State::Applied, st.option))
    }

    /// Every chat setting of the group as the admins left it (defaults
    /// where they changed nothing), for a group settings screen. Permanent
    /// locks (`chat.e2e`) carry their reason and always their locked value.
    pub fn chat_features(&mut self, gid: &[u8]) -> Result<Vec<tree_core::features::Status>, Error> {
        let gs = self.group_settings(gid)?;
        let set = gs.features;
        Ok(Registry::standard()
            .list(tree_core::features::Scope::Chat)
            .into_iter()
            // Public listing is for public spaces only; channel keys for channels.
            .filter(|st| crate::channel::private_key_fits(st.key, gs.channel).is_ok())
            .map(|mut st| {
                if let (None, Some(s)) = (&st.locked_by, set.get(st.key)) {
                    st.state = if s.applied { State::Applied } else { State::Released };
                    st.option = s.option.clone();
                }
                st
            })
            .collect())
    }

    pub(crate) fn chat_allows(&mut self, gid: &[u8], key: &str) -> Result<bool, Error> {
        Ok(self.chat_feature(gid, key)?.0)
    }

    /// Edit / delete window in seconds (option of the feature, or the default).
    fn window(&mut self, gid: &[u8], key: &str) -> Result<i64, Error> {
        let (_, opt) = self.chat_feature(gid, key)?;
        Ok(features::option_seconds(key, opt.as_deref()).unwrap_or(DEFAULT_WINDOW))
    }

    /// When a message arriving now should disappear, if the group says so.
    /// The option is a duration (`features::option_format`: `90`, `30m`,
    /// `1d`, ...); applied without one (older settings) means its default.
    fn expiry(&mut self, gid: &[u8]) -> Result<Option<i64>, Error> {
        let (on, opt) = self.chat_feature(gid, "chat.disappearing")?;
        Ok(if on { features::option_seconds("chat.disappearing", opt.as_deref()).map(|s| now() + s) } else { None })
    }

    #[allow(clippy::too_many_arguments)]
    pub(crate) fn store(
        &mut self,
        gid: &[u8],
        id: &str,
        sender: &MemberId,
        kind: &str,
        text: Option<String>,
        data: Option<Vec<u8>>,
        franking: Option<Vec<u8>>,
    ) -> Result<bool, Error> {
        let expires_at = self.expiry(gid)?;
        Ok(self.client.store_message(&StoredMessage {
            group_id: gid.to_vec(),
            id: id.to_string(),
            sender: sender.to_hex(),
            received_at: now(),
            kind: kind.into(),
            text,
            data,
            edited_at: None,
            deleted: false,
            expires_at,
            reactions: Default::default(),
            franking,
        })?)
    }

    fn locked_by_chat() -> Error {
        Error::Feature("LOCKED_BY_CHAT".into())
    }

    /// Sends a text message; returns its id.
    pub fn send_text(&mut self, gid: &[u8], text: &str) -> Result<String, Error> {
        self.send_text_with(gid, text, &TextOptions::default())
    }

    /// Sends a text with formatting and mentions. Formatting is dropped
    /// (plain text sent) if the group released `chat.formatting`; an @all
    /// the group does not allow this device is refused.
    pub fn send_text_with(&mut self, gid: &[u8], text: &str, o: &TextOptions) -> Result<String, Error> {
        self.send_text_kb(gid, text, o, Vec::new())
    }

    /// [`Session::send_text_with`] with a bot's inline buttons (`bots.rs`).
    pub(crate) fn send_text_kb(&mut self, gid: &[u8], text: &str, o: &TextOptions, kb: Vec<Vec<crate::payload::Button>>) -> Result<String, Error> {
        if o.mentions.len() > MAX_MENTIONS {
            return Err(Error::Usage(format!("at most {MAX_MENTIONS} mentions")));
        }
        let me = self.member_id();
        if o.all && !self.may_mention_all(gid, &me)? {
            return Err(Self::locked_by_chat());
        }
        self.check_send_topic(gid, o.topic.as_deref())?;
        self.check_send_reply(gid, o.reply_to.as_deref())?;
        if o.quote.is_some() && o.reply_to.is_none() || o.quote.as_ref().is_some_and(|q| q.is_empty() || q.chars().count() > MAX_QUOTE) {
            return Err(Error::Usage(format!("a quote is 1 to {MAX_QUOTE} characters of the answered message")));
        }
        if let (Some(q), Some(re)) = (&o.quote, &o.reply_to) {
            if !self.quote_fits(gid, re, q)? {
                return Err(Error::Usage("the quote is not part of the answered message".into()));
            }
        }
        let fmt = o.formatted && self.chat_allows(gid, "chat.formatting")?;
        let ents = self.send_entities(gid, text, &o.entities)?;
        let preview = match &o.preview {
            Some(p) if !p.is_valid() => return Err(Error::Usage("link preview too long or not a web link".into())),
            Some(p) if self.is_applied("user.link_preview")? => Some(p.clone()),
            _ => None,
        };
        let id = new_id();
        let mentions = o.mentions.iter().map(|m| m.to_hex()).collect();
        let data = crate::channel::with_re(text_data_in(fmt, preview.as_ref(), o.silent, o.topic.as_deref()), o.reply_to.as_deref());
        if o.ext_reply.as_ref().is_some_and(|x| !x.is_valid()) {
            return Err(Error::Usage("a reply from another chat has a name (64) and text (1024)".into()));
        }
        let data = with_ext_reply(with_quote(crate::bots::with_kb(data, &kb), o.quote.as_deref()), o.ext_reply.as_ref());
        let data = crate::entities::with_entities(data, &ents);
        // A bot's reply keyboard, or "via @bot" (bot_kit.rs).
        let bx = o.bot.clone().map(|b| crate::bot_kit::BotExtra { kb: Vec::new(), ..b }).filter(|b| !b.is_empty());
        self.check_bot_extra(&bx.as_ref().map(|b| crate::bot_kit::BotExtra { via: None, ..b.clone() }).filter(|b| !b.is_empty()))?;
        let data = match &bx {
            Some(b) => {
                let mut v: serde_json::Value = data.as_deref().and_then(|d| serde_json::from_slice(d).ok()).unwrap_or_else(|| serde_json::json!({}));
                if let Some(r) = &b.rk {
                    v["rk"] = serde_json::to_value(r).expect("JSON");
                }
                if let Some(a) = &b.via {
                    v["via"] = serde_json::json!(a);
                }
                Some(serde_json::to_vec(&v).expect("JSON"))
            }
            None => data,
        };
        self.note_own_send(gid)?;
        let p = Payload::Text { id: id.clone(), text: text.to_string(), fmt: fmt && ents.is_empty(), mentions, all: o.all, preview, silent: o.silent, fwd: false, topic: o.topic.clone(), re: o.reply_to.clone(), kb, q: o.quote.clone(), xr: o.ext_reply.clone(), ents, bx };
        // Stored in the history with the outbox item, before it goes out.
        self.queue_payload(gid, &p, Some(&id), |s| s.store(gid, &id, &me, "text", Some(text.to_string()), data, None).map(|_| ()))?;
        self.set_draft(gid, "")?;
        Ok(id)
    }

    /// May `who` @all in this group (`chat.mention_all`)?
    fn may_mention_all(&mut self, gid: &[u8], who: &MemberId) -> Result<bool, Error> {
        let (on, opt) = self.chat_feature(gid, "chat.mention_all")?;
        Ok(on && (opt.as_deref() == Some("all") || self.group(gid)?.is_admin(who)))
    }

    /// Whether the apps must block screenshots of this chat: the admins
    /// applied `chat.screenshot_block`, or this user did for this chat. It
    /// stops the screenshot function of honest apps; it cannot stop a camera
    /// or a modified app.
    pub fn screenshot_blocked(&mut self, gid: &[u8]) -> Result<bool, Error> {
        Ok(self.chat_allows(gid, "chat.screenshot_block")? || self.client.app_data(&screenshot_key(gid))?.is_some())
    }

    /// This user's own choice for one chat (independent of the admins').
    pub fn set_screenshot_block(&self, gid: &[u8], on: bool) -> Result<(), Error> {
        Ok(self.client.set_app_data(&screenshot_key(gid), on.then_some(&b"1"[..]))?)
    }

    /// The own message `id`, if it can still be changed under `key`'s window.
    fn own_changeable(&mut self, gid: &[u8], id: &str, key: &str) -> Result<StoredMessage, Error> {
        if !self.chat_allows(gid, key)? {
            return Err(Self::locked_by_chat());
        }
        let m = self.client.message(gid, id)?.ok_or_else(|| Error::Usage("no such message".into()))?;
        if m.sender != self.member_id().to_hex() || m.deleted {
            return Err(Error::Usage("only your own messages can be changed".into()));
        }
        if now() - m.received_at > self.window(gid, key)? {
            return Err(Error::Usage("too late to change this message".into()));
        }
        Ok(m)
    }

    /// Edits one of this device's own text messages (chat.edit).
    pub fn edit(&mut self, gid: &[u8], id: &str, text: &str) -> Result<(), Error> {
        self.edit_with(gid, id, text, &[])
    }

    /// Edits an own text with its new formatting (`entities.rs`): the
    /// formatting is kept on edit as the reference keeps a message's
    /// entities. Without entities a markup (`fmt`) message stays markup.
    pub fn edit_with(&mut self, gid: &[u8], id: &str, text: &str, entities: &[crate::entities::Entity]) -> Result<(), Error> {
        let m = self.own_changeable(gid, id, "chat.edit")?;
        if m.kind != "text" {
            return Err(Error::Usage("only text can be edited".into()));
        }
        let ents = self.send_entities(gid, text, entities)?;
        let data = crate::entities::with_entities(m.data.clone(), &ents);
        self.queue_payload(gid, &Payload::Edit { id: id.into(), text: text.into(), ents, kb: None }, None, |s| {
            s.client.edit_message(gid, id, text, now(), None)?;
            Ok(s.client.set_message_data(gid, id, data.as_deref())?)
        })?;
        Ok(())
    }

    /// The entities to send with `text`: checked, sorted, none where the
    /// chat released `chat.formatting`.
    fn send_entities(&mut self, gid: &[u8], text: &str, entities: &[crate::entities::Entity]) -> Result<Vec<crate::entities::Entity>, Error> {
        if entities.is_empty() {
            return Ok(Vec::new());
        }
        let v = crate::entities::validate(text, entities).map_err(Error::Usage)?;
        Ok(if self.chat_allows(gid, "chat.formatting")? { v } else { Vec::new() })
    }

    /// Deletes one of this device's own messages for everyone (chat.delete_for_all).
    pub fn delete_for_all(&mut self, gid: &[u8], id: &str) -> Result<(), Error> {
        self.own_changeable(gid, id, "chat.delete_for_all")?;
        self.queue_payload(gid, &Payload::Delete { id: id.into() }, None, |s| Ok(s.client.delete_message(gid, id)?))?;
        Ok(())
    }

    /// Reacts to a message (chat.reactions); `remove` takes it back.
    pub fn react(&mut self, gid: &[u8], id: &str, emoji: &str, remove: bool) -> Result<(), Error> {
        if !self.chat_allows(gid, "chat.reactions")? {
            return Err(Self::locked_by_chat());
        }
        if emoji.is_empty() || emoji.chars().count() > 8 {
            return Err(Error::Usage("a reaction is one emoji".into()));
        }
        let m = self.client.message(gid, id)?.ok_or_else(|| Error::Usage("no such message".into()))?;
        if m.deleted {
            return Err(Error::Usage("the message was deleted".into()));
        }
        if !remove && !self.reaction_allowed(gid, emoji)? {
            return Err(Error::Feature("LOCKED_BY_CHAT".into()));
        }
        let me = self.member_id().to_hex();
        self.queue_payload(gid, &Payload::React { id: id.into(), emoji: emoji.into(), remove, sticker: None }, None, |s| {
            Ok(s.client.react(gid, id, &me, emoji, remove)?)
        })?;
        Ok(())
    }

    /// Encrypts `bytes` with a fresh key, uploads the ciphertext and sends the
    /// key inside the group (PROTOCOL.md 6.12). `view_once` needs
    /// `chat.view_once`; every file needs `chat.media`.
    pub fn send_file(&mut self, gid: &[u8], bytes: &[u8], name: &str, mime: &str, view_once: bool) -> Result<FileInfo, Error> {
        let o = SendOptions { view_once, ..Default::default() };
        self.send_media(gid, Source::Bytes(bytes), name, mime, &o)
    }

    /// Sends a voice message (`chat.voice` and `chat.media`).
    pub fn send_voice(&mut self, gid: &[u8], bytes: &[u8], mime: &str, duration_ms: u64) -> Result<FileInfo, Error> {
        let o = SendOptions { voice: true, meta: MediaMeta { duration_ms: Some(duration_ms), ..Default::default() }, ..Default::default() };
        self.send_media(gid, Source::Bytes(bytes), "voice", mime, &o)
    }

    /// The history entry of an own file message.
    pub(crate) fn store_file_message(&mut self, gid: &[u8], id: &str, me: &MemberId, name: &str, data: Option<Vec<u8>>) -> Result<(), Error> {
        self.store(gid, id, me, "file", Some(name.to_string()), data, None).map(|_| ())
    }

    /// The newest `limit` messages of a group (oldest first), after removing
    /// expired ones.
    pub fn history(&self, gid: &[u8], limit: u32) -> Result<Vec<StoredMessage>, Error> {
        self.client.purge_expired_messages(now())?;
        Ok(self.client.messages(gid, limit, None)?)
    }

    /// Searches the history on this device through the full-text index
    /// (`user.search_index`; words match by prefix, `device.rs`). Refused
    /// while the setting is released: there is no index then.
    pub fn search(&self, needle: &str) -> Result<Vec<StoredMessage>, Error> {
        if !self.is_applied("user.search_index")? {
            return Err(Error::Feature("RELEASED".into()));
        }
        self.client.purge_expired_messages(now())?;
        self.sync_search_index()?;
        Ok(self.client.search_index(needle, 100)?)
    }

    /// Handles a message-type payload from member `from` (blocked senders
    /// were filtered already).
    /// `franking` is the record that lets this device report the message.
    pub(crate) fn on_message(
        &mut self,
        gid: &[u8],
        from: MemberId,
        p: Payload,
        franking: Option<Vec<u8>>,
        events: &mut Vec<Event>,
    ) -> Result<(), Error> {
        let refuse = |events: &mut Vec<Event>, why: &str| events.push(Event::Dropped { reason: why.to_string() });
        self.note_traffic(gid)?;
        let request = matches!(self.group_status(gid)?, GroupStatus::Request { .. });
        let name = self.names(gid)?.get(&from.to_hex()).cloned();
        match p {
            Payload::Text { id, text, fmt, mentions, all, preview, silent, fwd, topic, re, kb, q, xr, ents, bx } => {
                let topic = match self.receive_topic(gid, &from, topic)? {
                    Ok(t) => t,
                    Err(why) => {
                        refuse(events, why);
                        return Ok(());
                    }
                };
                // A preview is shown only while this user wants previews.
                let preview = match preview {
                    Some(p) if p.is_valid() && self.is_applied("user.link_preview")? => Some(p),
                    _ => None,
                };
                // Formatting the group released is shown as plain text; an
                // @all the sender may not make is ignored.
                let formatted = fmt && self.chat_allows(gid, "chat.formatting")?;
                // Entities likewise; the ones breaking the rules are dropped.
                let entities = if !ents.is_empty() && self.chat_allows(gid, "chat.formatting")? { crate::entities::sanitize(&text, ents) } else { Vec::new() };
                let formatted = formatted && entities.is_empty();
                let me = self.member_id().to_hex();
                let all = all && self.may_mention_all(gid, &from)?;
                let mentions_me = all || mentions.iter().take(MAX_MENTIONS).any(|m| *m == me);
                let re = match self.receive_reply(gid, &from, re)? {
                    Ok(r) => r,
                    Err(why) => {
                        refuse(events, why);
                        return Ok(());
                    }
                };
                let data = crate::channel::with_re(crate::forward::with_fwd(text_data_in(formatted, preview.as_ref(), silent, topic.as_deref()), fwd), re.as_deref());
                // A quote counts only with the message it answers.
                let q = q.filter(|q| re.is_some() && !q.is_empty() && q.chars().count() <= MAX_QUOTE);
                let q = match (q, &re) {
                    (Some(q), Some(r)) if self.quote_fits(gid, r, &q)? => Some(q),
                    _ => None,
                };
                let data = with_ext_reply(with_quote(data, q.as_deref()), xr.as_ref().filter(|x| x.is_valid()));
                // Buttons count only on a bot's message, within the limits.
                let bot_account = self.bot_member(gid, &from)?;
                let bot = bot_account.is_some();
                // A person's message "via @bot" keeps the buttons that do not call the bot.
                let via = bx.as_ref().and_then(|b| b.via.as_ref()).is_some();
                let buttons = if !crate::bots::valid_keyboard(&kb) {
                    Vec::new()
                } else if bot {
                    kb
                } else if via {
                    kb.into_iter().map(|r| r.into_iter().filter(|b| b.kind() != "callback" && b.kind() != "game").collect::<Vec<_>>()).filter(|r| !r.is_empty()).collect()
                } else {
                    Vec::new()
                };
                // A bot is named by its username, not a name it chose.
                let name = match bot_account.as_deref().map(|b| self.cached_bot(b)).transpose()?.flatten() {
                    Some(i) => Some(i.username),
                    None => name,
                };
                let data = crate::entities::with_entities(crate::bots::with_kb(data, &buttons), &entities);
                if !self.store(gid, &id, &from, "text", Some(text.clone()), data, franking)? {
                    refuse(events, "duplicate message id");
                    return Ok(());
                }
                self.on_new_message(gid, silent)?;
                if let Some(t) = &topic {
                    self.note_topic_message(gid, t)?;
                }
                events.push(Event::Text { group: gid.to_vec(), id, from, name, text, request, formatted, mentions_me, preview, silent, bot, buttons, entities });
            }
            // A channel post of another admin: "Edit Messages of Others" (rights.rs).
            // A bot's new buttons or caption on its own non-text message (bot_kit.rs).
            Payload::Edit { id, text, ents, kb }
                if self.client.message(gid, &id)?.is_some_and(|m| m.sender == from.to_hex() && !m.deleted && m.kind != "text")
                    && self.bot_member(gid, &from)?.is_some() =>
            {
                if self.changeable_by(gid, &id, &from, "chat.edit")?.is_err() && kb.is_none() {
                    refuse(events, "too late to edit");
                    return Ok(());
                }
                self.on_bot_edit(gid, &from, &id, &text, ents, kb)?;
                events.push(Event::Edited { group: gid.to_vec(), id, from, text });
            }
            Payload::Edit { id, text, ents, kb: _ }
                if self.client.message(gid, &id)?.is_some_and(|m| m.sender != from.to_hex() && !m.deleted && m.kind == "text")
                    && self.may_edit_post(gid, &from, &id)? =>
            {
                let m = self.client.message(gid, &id)?.expect("checked above");
                let entities = if !ents.is_empty() && self.chat_allows(gid, "chat.formatting")? { crate::entities::sanitize(&text, ents) } else { Vec::new() };
                self.client.edit_message(gid, &id, &text, now(), franking.as_deref())?;
                self.client.set_message_data(gid, &id, crate::entities::with_entities(m.data.clone(), &entities).as_deref())?;
                self.log_admin(gid, &from, "edit", None, Some(id.clone()))?;
                events.push(Event::Edited { group: gid.to_vec(), id, from, text });
            }
            Payload::Edit { id, text, ents, kb } => match self.changeable_by(gid, &id, &from, "chat.edit")? {
                Ok(m) if m.kind == "text" => {
                    if self.is_applied("user.ghost_keep_edits")? {
                        self.client.ghost_keep(gid, &id, "edit", now())?;
                    }
                    let entities = if !ents.is_empty() && self.chat_allows(gid, "chat.formatting")? { crate::entities::sanitize(&text, ents) } else { Vec::new() };
                    self.client.edit_message(gid, &id, &text, now(), franking.as_deref())?;
                    self.client.set_message_data(gid, &id, crate::entities::with_entities(m.data.clone(), &entities).as_deref())?;
                    if kb.is_some() {
                        self.on_bot_edit(gid, &from, &id, &text, Vec::new(), kb)?;
                    }
                    events.push(Event::Edited { group: gid.to_vec(), id, from, text });
                }
                Ok(_) => refuse(events, "only text can be edited"),
                Err(why) => refuse(events, why),
            },
            // Another member's message: an admin or a role that may delete
            // (any age), APP_PROTOCOL.md 9.2.
            Payload::Delete { id }
                if self.client.message(gid, &id)?.is_some_and(|m| m.sender != from.to_hex() && !m.deleted)
                    && self.member_may(gid, &from, tree_core::group_settings::perm::DELETE)? =>
            {
                let author = self.client.message(gid, &id)?.map(|m| m.sender);
                self.ghost_before_delete(gid, &id)?;
                self.client.delete_message(gid, &id)?;
                self.log_admin(gid, &from, "delete", author, Some(id.clone()))?;
                events.push(Event::Deleted { group: gid.to_vec(), id, from });
            }
            Payload::Delete { id } => match self.changeable_by(gid, &id, &from, "chat.delete_for_all")? {
                Ok(_) => {
                    if from != self.member_id() {
                        self.ghost_before_delete(gid, &id)?;
                    }
                    self.client.delete_message(gid, &id)?;
                    events.push(Event::Deleted { group: gid.to_vec(), id, from });
                }
                Err(why) => refuse(events, why),
            },
            Payload::React { id, emoji, remove, sticker } => {
                if !self.chat_allows(gid, "chat.reactions")? {
                    refuse(events, "reactions are released in this group (chat.reactions)");
                    return Ok(());
                }
                if emoji.is_empty() || emoji.chars().count() > 8 {
                    refuse(events, "malformed reaction");
                    return Ok(());
                }
                if !remove && sticker.is_none() && !self.reaction_allowed(gid, &emoji)? {
                    refuse(events, "that reaction is not allowed in this group");
                    return Ok(());
                }
                // A custom emoji counts as itself only while the chat
                // allows stickers; otherwise as its plain emoji.
                let emoji = match sticker {
                    Some(st) => self.custom_reaction_key(gid, &st)?.unwrap_or(emoji),
                    None => emoji,
                };
                match self.client.message(gid, &id)? {
                    Some(m) if !m.deleted => {
                        self.client.react(gid, &id, &from.to_hex(), &emoji, remove)?;
                        events.push(Event::Reaction { group: gid.to_vec(), id, from, emoji, remove });
                    }
                    _ => refuse(events, "reaction to an unknown message"),
                }
            }
            Payload::File(mut file) => {
                file.topic = match self.receive_topic(gid, &from, file.topic.take())? {
                    Ok(t) => t,
                    Err(why) => {
                        refuse(events, why);
                        return Ok(());
                    }
                };
                if !self.chat_allows(gid, "chat.media")? {
                    refuse(events, "attachments are released in this group (chat.media)");
                    return Ok(());
                }
                // Caption entities: checked over the caption; none where formatting is released.
                let cents = std::mem::take(&mut file.cents);
                if let Some(c) = file.caption.as_deref().filter(|_| !cents.is_empty()) {
                    if self.chat_allows(gid, "chat.formatting")? {
                        file.cents = crate::entities::sanitize(c, cents);
                    }
                }
                if file.voice && !self.chat_allows(gid, "chat.voice")? {
                    refuse(events, "voice messages are released in this group (chat.voice)");
                    return Ok(());
                }
                if file.view_once && !self.chat_allows(gid, "chat.view_once")? {
                    refuse(events, "view-once files are released in this group (chat.view_once)");
                    return Ok(());
                }
                if file.gif && !self.chat_allows(gid, "chat.gifs")? {
                    refuse(events, "GIFs are released in this group (chat.gifs)");
                    return Ok(());
                }
                if file.video_note && !self.chat_allows(gid, "chat.video_notes")? {
                    refuse(events, "video notes are released in this group (chat.video_notes)");
                    return Ok(());
                }
                if !file.is_valid() || file.id.is_empty() {
                    refuse(events, "malformed file reference");
                    return Ok(());
                }
                let data = serde_json::to_vec(&file).expect("JSON");
                if !self.store(gid, &file.msg_id, &from, "file", Some(file.name.clone()), Some(data), franking)? {
                    refuse(events, "duplicate message id");
                    return Ok(());
                }
                self.remember_file(gid, &file)?;
                self.on_new_message(gid, false)?;
                if let Some(t) = &file.topic {
                    self.note_topic_message(gid, t)?;
                }
                let auto_download = self.auto_download_allowed(gid, &from, &file)?;
                events.push(Event::File { group: gid.to_vec(), from, name, file, request, auto_download });
            }
            _ => refuse(events, "not a message"),
        }
        Ok(())
    }

    /// May `from` still edit or delete message `id` under `key`? Measured
    /// from when this device received the original.
    fn changeable_by(&mut self, gid: &[u8], id: &str, from: &MemberId, key: &str) -> Result<Result<StoredMessage, &'static str>, Error> {
        if !self.chat_allows(gid, key)? {
            return Ok(Err("released in this group"));
        }
        let Some(m) = self.client.message(gid, id)? else { return Ok(Err("unknown message")) };
        if m.sender != from.to_hex() {
            return Ok(Err("only the sender may change a message"));
        }
        if m.deleted {
            return Ok(Err("the message was deleted"));
        }
        if now() - m.received_at > self.window(gid, key)? {
            return Ok(Err("too late to change this message"));
        }
        Ok(Ok(m))
    }
}

#[cfg(test)]
mod tests {
    /// The design's edit / delete window: 24 hours.
    #[test]
    fn default_window_is_a_day() {
        assert_eq!(super::DEFAULT_WINDOW, 86_400);
    }
}

impl Session {
    /// Ghost mode (`user.ghost_keep_deleted`): what someone else deleted
    /// stays readable on this device, kept in `tree_ghost`.
    fn ghost_before_delete(&self, gid: &[u8], id: &str) -> Result<(), Error> {
        if self.is_applied("user.ghost_keep_deleted")? {
            self.client.ghost_keep(gid, id, "deleted", now())?;
        }
        Ok(())
    }

    /// Ghost copies of one chat, oldest first: what messages said before
    /// someone else deleted or edited them.
    pub fn ghost_copies(&self, gid: &[u8]) -> Result<Vec<tree_core::storage::messages::GhostCopy>, Error> {
        Ok(self.client.ghost_copies(gid)?)
    }

    /// Forgets the ghost copies of one chat, or all (`None`).
    pub fn ghost_clear(&self, gid: Option<&[u8]>) -> Result<usize, Error> {
        Ok(self.client.ghost_clear(gid)?)
    }
}
