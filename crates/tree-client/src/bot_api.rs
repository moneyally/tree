//! What the bot gateway's Bot API 10.5 methods need from the engine
//! (crates/tree-bot-gateway, docs/BOT_GATEWAY.md), and what people's apps
//! read of a bot's per-chat settings. No new payloads: the gateway maps
//! each method onto an engine call that already exists, and these are the
//! few entry points it was missing.

use reqwest::Method;
use serde_json::Value;

use crate::payload::Payload;
use crate::{Error, Session, StoredMessage};

impl Session {
    fn bot_account(&self) -> Result<String, Error> {
        self.bot_self()?.ok_or_else(|| Error::Usage("this is not a bot's device".into()))
    }

    /// The bot's whole profile as its gateway device reads it
    /// (`GET /v1/bots/gateway/profile`): the public view plus per-language
    /// texts, every command list, per-chat menu buttons, domain and default
    /// administrator rights.
    pub fn own_bot_profile(&self) -> Result<Value, Error> {
        self.bot_account()?;
        self.api.bots(&self.creds, Method::GET, "/v1/bots/gateway/profile", None)
    }

    /// Changes the bot's profile from its gateway device
    /// (`PUT /v1/bots/gateway/profile`, the same fields and store as
    /// BotFather's `PUT /v1/bots/{id}/profile`). Returns the new profile.
    pub fn set_own_bot_profile(&self, fields: &Value) -> Result<Value, Error> {
        self.bot_account()?;
        self.api.bots(&self.creds, Method::PUT, "/v1/bots/gateway/profile", Some(fields))
    }

    /// sendChatAction "typing": the bot's device shows "typing" in the chat
    /// (`Payload::Typing`). A bot's device keeps `user.typing` released (it
    /// never types by itself), so this is its only way to send one.
    pub fn bot_typing(&mut self, gid: &[u8]) -> Result<(), Error> {
        self.bot_account()?;
        self.send_payload(gid, &Payload::Typing { on: true })?;
        Ok(())
    }

    /// One message of the chat as this device holds it.
    pub fn stored_message(&self, gid: &[u8], id: &str) -> Result<Option<StoredMessage>, Error> {
        Ok(self.client.message(gid, id)?)
    }

    /// What bot `account` set for this chat (`GET /v1/bots/{id}/chats/{chat}`):
    /// `menu_button` (MenuButtonDefault when none: the bot's default
    /// applies) and the command lists bound to this chat. Only for a member.
    pub fn bot_chat_settings(&self, account: &str, gid: &[u8]) -> Result<Value, Error> {
        self.api.bots(&self.creds, Method::GET, &format!("/v1/bots/{account}/chats/{}", hex::encode(gid)), None)
    }
}
