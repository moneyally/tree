//! Reply keyboards, ForceReply, inline mode, games and dice for the apps
//! (tree_client::bot_kit). Only type conversions.

use tree_client::bot_kit::{InlineContent, KeyRequest, ReplyMarkup, SharedChat, SharedUser};

use crate::bots::{rows, unrows, BotButton};
use crate::{unhex, TreeSession, R};

/// One reply keyboard button. `request`: "" (sends its text), "users",
/// "chat", "contact", "location", "poll", "web_app".
#[derive(Debug, Clone, uniffi::Record)]
pub struct KeyButtonInfo {
    pub text: String,
    pub request: String,
    pub request_id: i64,
    /// `users`: at most this many.
    pub max_users: u32,
    /// `poll`: only quizzes (true), only regular polls (false), any (null).
    pub quiz: Option<bool>,
    /// `chat`: a channel is asked for.
    pub channel: bool,
    pub url: Option<String>,
    pub style: Option<String>,
}

/// The reply keyboard a bot gave this device in a chat.
#[derive(Debug, Clone, uniffi::Record)]
pub struct ReplyKeyboardInfo {
    /// The bot message it came with.
    pub msg: String,
    pub rows: Vec<Vec<KeyButtonInfo>>,
    pub persistent: bool,
    pub resize: bool,
    pub one_time: bool,
    pub placeholder: Option<String>,
    /// A one-time keyboard already used.
    pub used: bool,
}

/// A bot message asking for an answer (ForceReply).
#[derive(Debug, Clone, uniffi::Record)]
pub struct ForceReplyInfo {
    pub msg: String,
    pub placeholder: Option<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct DiceInfo {
    pub emoji: String,
    pub value: u32,
    /// The server's signature checks out.
    pub verified: bool,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct GameScoreInfo {
    pub member: String,
    pub score: i64,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct GameInfo {
    pub short_name: String,
    pub title: String,
    pub description: String,
    /// Public picture reference (open with `bot_picture`).
    pub photo: Option<String>,
    pub scores: Vec<GameScoreInfo>,
}

/// One inline result as the app shows it.
#[derive(Debug, Clone, uniffi::Record)]
pub struct InlineResultInfo {
    pub id: String,
    /// article, photo, gif, mpeg4_gif, video, audio, voice, document, location, venue, sticker.
    pub kind: String,
    pub title: Option<String>,
    pub description: Option<String>,
    pub url: Option<String>,
    /// The thumbnail's reference (open with `bot_picture`).
    pub thumb: Option<String>,
    pub width: Option<u32>,
    pub height: Option<u32>,
    /// What choosing it sends: "text", "file", "location", "sticker".
    pub sends: String,
    /// The text it sends (`sends` "text").
    pub text: Option<String>,
    pub buttons: Vec<Vec<BotButton>>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct InlineAnswerInfo {
    pub query: String,
    pub bot: String,
    pub results: Vec<InlineResultInfo>,
    pub next_offset: Option<String>,
    /// answerInlineQuery `button` ("Switch to PM" cell): its text and start parameter.
    pub button_text: Option<String>,
    pub button_start: Option<String>,
    pub button_web_app: Option<String>,
    /// Seconds the app may reuse the answer.
    pub cache_time: Option<u32>,
}

fn blob_ref(r: &tree_client::payload::BlobRef) -> String {
    format!("{}.{}.{}.{}.{}", r.id, r.key, r.size, r.pt_sha256, r.v)
}

fn key_info(k: tree_client::bot_kit::KeyButton) -> KeyButtonInfo {
    let mut i = KeyButtonInfo { text: k.text, request: String::new(), request_id: 0, max_users: 0, quiz: None, channel: false, url: None, style: k.style };
    match k.req {
        None => {}
        Some(KeyRequest::Users { id, max, .. }) => {
            i.request = "users".into();
            i.request_id = id;
            i.max_users = max;
        }
        Some(KeyRequest::Chat { id, channel, .. }) => {
            i.request = "chat".into();
            i.request_id = id;
            i.channel = channel;
        }
        Some(KeyRequest::Contact) => i.request = "contact".into(),
        Some(KeyRequest::Location) => i.request = "location".into(),
        Some(KeyRequest::Poll { quiz }) => {
            i.request = "poll".into();
            i.quiz = quiz;
        }
        Some(KeyRequest::WebApp { url }) => {
            i.request = "web_app".into();
            i.url = Some(url);
        }
    }
    i
}

#[uniffi::export]
impl TreeSession {
    /// The reply keyboard a bot gave this device in the chat, if any.
    pub fn reply_keyboard(&self, group: String) -> R<Option<ReplyKeyboardInfo>> {
        let Some(v) = self.s().reply_keyboard(&unhex(&group, "group")?)? else { return Ok(None) };
        let ReplyMarkup::Keyboard { rows, persistent, resize, one_time, ph, .. } = v.markup else { return Ok(None) };
        Ok(Some(ReplyKeyboardInfo { msg: v.msg, rows: rows.into_iter().map(|r| r.into_iter().map(key_info).collect()).collect(), persistent, resize, one_time, placeholder: ph, used: v.used }))
    }

    /// A bot message asking this device to answer (ForceReply), if any.
    pub fn force_reply(&self, group: String) -> R<Option<ForceReplyInfo>> {
        Ok(self.s().force_reply(&unhex(&group, "group")?)?.map(|(msg, placeholder)| ForceReplyInfo { msg, placeholder }))
    }

    pub fn clear_force_reply(&self, group: String) -> R<()> {
        Ok(self.s().clear_force_reply(&unhex(&group, "group")?)?)
    }

    /// Presses a text (or contact) button of the reply keyboard; returns the sent message.
    pub fn press_key_button(&self, group: String, msg: String, row: u32, col: u32) -> R<String> {
        Ok(self.s().press_key_button(&unhex(&group, "group")?, &msg, row as usize, col as usize)?)
    }

    /// A one-time keyboard was used (the app hides it).
    pub fn mark_keyboard_used(&self, group: String, msg: String) -> R<()> {
        Ok(self.s().mark_keyboard_used(&unhex(&group, "group")?, &msg)?)
    }

    /// Answers a `request_users` button with accounts (and their names).
    pub fn share_users_with_bot(&self, group: String, msg: String, request: i64, accounts: Vec<String>, names: Vec<String>) -> R<()> {
        let users = accounts.into_iter().enumerate().map(|(i, a)| SharedUser { account: a, name: names.get(i).cloned(), username: None }).collect();
        Ok(self.s().share_with_bot(&unhex(&group, "group")?, &msg, request, users, None)?)
    }

    /// Answers a `request_chat` button with a chat (hex id) and its title.
    pub fn share_chat_with_bot(&self, group: String, msg: String, request: i64, chat: String, title: Option<String>) -> R<()> {
        Ok(self.s().share_with_bot(&unhex(&group, "group")?, &msg, request, Vec::new(), Some(SharedChat { id: chat, title }))?)
    }

    /// Throws a die (🎲 🎯 🏀 ⚽ 🎳 🎰); the server draws the face.
    pub fn send_dice(&self, group: String, emoji: String) -> R<String> {
        Ok(self.s().send_dice(&unhex(&group, "group")?, &emoji, None, None)?)
    }

    pub fn dice(&self, group: String, id: String) -> R<Option<DiceInfo>> {
        Ok(self.s().dice(&unhex(&group, "group")?, &id)?.map(|d| DiceInfo { emoji: d.emoji, value: d.value, verified: d.verified }))
    }

    /// A game message with its high scores.
    pub fn game(&self, group: String, id: String) -> R<Option<GameInfo>> {
        let g = unhex(&group, "group")?;
        let s = self.s();
        let Some(m) = s.stored_message(&g, &id)? else { return Ok(None) };
        let Some(gm) = tree_client::bot_kit::message_game(&m) else { return Ok(None) };
        let scores = s.game_scores(&g, &id)?.into_iter().map(|(member, score)| GameScoreInfo { member, score }).collect();
        Ok(Some(GameInfo { short_name: gm.short, title: gm.title, description: gm.desc, photo: gm.photo, scores }))
    }

    /// Presses the game's Play button: the bot answers with its URL (`CallbackAnswer.url`).
    pub fn press_game(&self, group: String, id: String) -> R<String> {
        Ok(self.s().press_game(&unhex(&group, "group")?, &id)?)
    }

    /// Sends "@bot query" to the bot only; the answer comes as `InlineResults`.
    pub fn inline_query(&self, group: String, bot: String, query: String, offset: String, latitude: Option<f64>, longitude: Option<f64>) -> R<String> {
        let loc = latitude.zip(longitude);
        Ok(self.s().inline_query(&unhex(&group, "group")?, &bot, &query, &offset, loc)?)
    }

    /// The bot's answer to inline query `id`.
    pub fn inline_answer(&self, id: String) -> R<Option<InlineAnswerInfo>> {
        let Some(a) = self.s().inline_answer(&id)? else { return Ok(None) };
        let results = a
            .results
            .into_iter()
            .map(|r| {
                let (sends, text) = match &r.msg {
                    InlineContent::Text { text, .. } => ("text", Some(text.clone())),
                    InlineContent::File(_) => ("file", None),
                    InlineContent::Location(_) => ("location", None),
                    InlineContent::Sticker { .. } => ("sticker", None),
                    InlineContent::Game { .. } => ("game", None),
                };
                InlineResultInfo { id: r.id, kind: r.kind, title: r.title, description: r.desc, url: r.url, thumb: r.thumb.as_ref().map(blob_ref), width: r.w, height: r.h, sends: sends.into(), text, buttons: rows(r.kb) }
            })
            .collect();
        Ok(Some(InlineAnswerInfo {
            query: a.query,
            bot: a.bot,
            results,
            next_offset: a.next,
            button_text: a.button.as_ref().map(|b| b.text.clone()),
            button_start: a.button.as_ref().and_then(|b| b.start.clone()),
            button_web_app: a.button.and_then(|b| b.web_app),
            cache_time: a.cache,
        }))
    }

    /// Sends a chosen result "via @bot" into the chat the query was typed in.
    pub fn send_inline_result(&self, id: String, result: String, reply_to: Option<String>) -> R<String> {
        Ok(self.s().send_inline_result(&id, &result, reply_to.as_deref())?)
    }

    // --- a bot's own device (what the gateway does; for tests and tools) ---

    /// A bot's text with buttons and a reply markup in the engine's JSON
    /// (`{"k":"keyboard","rows":[[{"text":"Yes"}]],...}`, `{"k":"remove"}`, `{"k":"force"}`).
    pub fn bot_send_markup(&self, group: String, text: String, buttons: Vec<Vec<BotButton>>, markup_json: Option<String>, reply_to: Option<String>) -> R<String> {
        let rk = match markup_json {
            Some(j) => Some(serde_json::from_str::<ReplyMarkup>(&j).map_err(|e| crate::TreeError::Usage { reason: e.to_string() })?),
            None => None,
        };
        let o = tree_client::TextOptions { reply_to, bot: rk.map(|rk| tree_client::bot_kit::BotExtra { rk: Some(rk), ..Default::default() }), ..Default::default() };
        Ok(self.s().send_bot_text(&unhex(&group, "group")?, &text, &o, unrows(buttons))?)
    }

    /// A bot answers an inline query with results in the engine's JSON (`InlineResult`).
    pub fn bot_answer_inline(&self, id: String, results_json: String, next_offset: Option<String>) -> R<()> {
        let results = serde_json::from_str(&results_json).map_err(|e| crate::TreeError::Usage { reason: e.to_string() })?;
        Ok(self.s().answer_inline(&id, results, next_offset, None, None, false)?)
    }

    /// A bot sends one of its games.
    pub fn bot_send_game(&self, group: String, short_name: String) -> R<String> {
        Ok(self.s().send_game(&unhex(&group, "group")?, &short_name, Vec::new(), None)?)
    }

    /// A bot sets a player's score.
    pub fn bot_set_game_score(&self, group: String, msg: String, member: String, score: i64) -> R<()> {
        let m = crate::member(&member)?;
        Ok(self.s().set_game_score(&unhex(&group, "group")?, &msg, &m, score, false, false)?)
    }

    /// A bot answers a game press with the game's URL.
    pub fn bot_answer_game(&self, group: String, id: String, url: String) -> R<()> {
        Ok(self.s().answer_callback_url(&unhex(&group, "group")?, &id, None, false, Some(&url))?)
    }
}
