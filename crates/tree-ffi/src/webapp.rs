//! Mini apps for the apps (docs/BOTFATHER_SPEC.md 3, 7). Only type
//! conversions; the behaviour is in `tree_client::webapp`.

use serde_json::Value;
use tree_client::webapp::LaunchRequest;

use crate::{unhex, TreeError, TreeSession, R};

/// A signed launch: `init_data` is the page's `tgWebAppData`.
#[derive(Debug, Clone, uniffi::Record)]
pub struct WebAppLaunchInfo {
    pub init_data: String,
    pub launch_id: String,
    pub query_id: Option<String>,
    pub chat_type: Option<String>,
    pub chat_instance: Option<String>,
}

/// A bot's answer to one of this device's launches (answerWebAppQuery).
#[derive(Debug, Clone, uniffi::Record)]
pub struct WebAppAnswerInfo {
    pub query_id: String,
    pub bot: String,
    pub group: Option<String>,
    /// The InlineQueryResult as JSON.
    pub result_json: String,
    /// What the message will say (None: nothing to send).
    pub text: Option<String>,
}

/// A prepared inline message (shareMessage).
#[derive(Debug, Clone, uniffi::Record)]
pub struct WebAppPrepared {
    pub result_json: String,
    pub text: Option<String>,
    pub allow_user_chats: bool,
    pub allow_bot_chats: bool,
    pub allow_group_chats: bool,
    pub allow_channel_chats: bool,
}

/// What the person allowed a bot from its mini app.
#[derive(Debug, Clone, uniffi::Record)]
pub struct WebAppAccess {
    pub write: bool,
    pub emoji: bool,
}

/// A mini app a bot asks this person to open for a join request.
#[derive(Debug, Clone, uniffi::Record)]
pub struct WebAppJoinQuery {
    pub query_id: String,
    pub bot: String,
    pub chat: String,
    pub url: String,
}

fn json(s: &str, what: &str) -> R<Value> {
    serde_json::from_str(s).map_err(|_| TreeError::Usage { reason: format!("{what} is not JSON") })
}

fn group(g: &Option<String>) -> R<Option<Vec<u8>>> {
    g.as_deref().filter(|g| !g.is_empty()).map(|g| unhex(g, "group")).transpose()
}

#[uniffi::export]
impl TreeSession {
    /// Signs a launch of bot `bot`'s mini app (`kind`: main, keyboard,
    /// inline_button, menu, inline_mode, direct, attach, join_request,
    /// settings). The name fields are this person's own profile.
    #[allow(clippy::too_many_arguments)]
    pub fn webapp_launch(
        &self,
        bot: String,
        kind: String,
        group: Option<String>,
        start_param: Option<String>,
        first_name: String,
        last_name: Option<String>,
        username: Option<String>,
        language_code: Option<String>,
        join_query: Option<String>,
    ) -> R<WebAppLaunchInfo> {
        let r = LaunchRequest { bot, kind, group: self::group(&group)?, start_param, first_name, last_name, username, language_code, join_query };
        let l = self.s().webapp_launch(&r)?;
        Ok(WebAppLaunchInfo { init_data: l.init_data, launch_id: l.launch_id, query_id: l.query_id, chat_type: l.chat_type, chat_instance: l.chat_instance })
    }

    /// The server's web app public key (hex): what bots check initData with.
    pub fn webapp_public_key(&self) -> R<String> {
        Ok(hex::encode(self.s().webapp_public_key()?))
    }

    /// Bots' answers to this device's launches, opened (each comes once).
    pub fn webapp_answers(&self) -> R<Vec<WebAppAnswerInfo>> {
        Ok(self
            .s()
            .webapp_answers()?
            .into_iter()
            .map(|a| WebAppAnswerInfo { text: tree_client::webapp::result_text(&a.result), query_id: a.query_id, bot: a.bot, group: a.group.map(hex::encode), result_json: a.result.to_string() })
            .collect())
    }

    /// Sends a bot's result as this person's message "via @bot".
    pub fn webapp_send_result(&self, group: String, bot: String, result_json: String) -> R<String> {
        Ok(self.s().webapp_send_result(&unhex(&group, "group")?, &bot, &json(&result_json, "result")?)?)
    }

    /// The 1:1 chat with a bot, if this device has one.
    pub fn bot_chat(&self, bot: String) -> R<Option<String>> {
        Ok(self.s().bot_chat(&bot)?.map(hex::encode))
    }

    /// The menu button bot `bot` set for this chat (MenuButton JSON); a
    /// `default` one means the bot's own default applies (`Bot.menu_*`).
    pub fn bot_chat_menu(&self, bot: String, group: String) -> R<String> {
        Ok(self.s().bot_chat_settings(&bot, &unhex(&group, "group")?)?["menu_button"].to_string())
    }

    /// Bots this device has a 1:1 chat with (their accounts), for the attachment menu.
    pub fn bot_chat_accounts(&self) -> R<Vec<String>> {
        Ok(self.s().bot_chats()?.into_iter().map(|(b, _)| b).collect())
    }

    /// WebApp.sendData (keyboard button mini apps, 1:1 with the bot).
    pub fn webapp_send_data(&self, group: String, bot: String, data: String, button_text: String) -> R<()> {
        Ok(self.s().webapp_send_data(&unhex(&group, "group")?, &bot, &data, &button_text)?)
    }

    /// requestChat results to the bot (prepared button `button_id`, its
    /// `request_id`): `users_json` an array of {account, name, username},
    /// `chat_json` {id, title} (or none).
    pub fn webapp_send_shared(&self, group: String, bot: String, button_id: String, request: i64, users_json: String, chat_json: Option<String>) -> R<()> {
        let users: Vec<tree_client::bot_kit::SharedUser> = serde_json::from_value(json(&users_json, "users")?).map_err(|_| TreeError::Usage { reason: "users".into() })?;
        let chat = match chat_json.as_deref() {
            Some(c) => Some(serde_json::from_value::<tree_client::bot_kit::SharedChat>(json(c, "chat")?).map_err(|_| TreeError::Usage { reason: "chat".into() })?),
            None => None,
        };
        Ok(self.s().webapp_send_shared(&unhex(&group, "group")?, &bot, &button_id, request, users, chat)?)
    }

    /// A prepared inline message for shareMessage(id).
    pub fn webapp_prepared(&self, bot: String, id: String) -> R<WebAppPrepared> {
        let (r, allow) = self.s().webapp_prepared(&bot, &id)?;
        let f = |k: &str| allow[k].as_bool().unwrap_or(false);
        Ok(WebAppPrepared {
            text: tree_client::webapp::result_text(&r),
            result_json: r.to_string(),
            allow_user_chats: f("allow_user_chats"),
            allow_bot_chats: f("allow_bot_chats"),
            allow_group_chats: f("allow_group_chats"),
            allow_channel_chats: f("allow_channel_chats"),
        })
    }

    /// A prepared keyboard button (JSON) for requestChat(id).
    pub fn webapp_button(&self, bot: String, id: String) -> R<String> {
        Ok(self.s().webapp_button(&bot, &id)?.to_string())
    }

    /// What this person allowed the bot; `write` / `emoji` change it.
    pub fn webapp_access(&self, bot: String, write: Option<bool>, emoji: Option<bool>) -> R<WebAppAccess> {
        let (write, emoji) = self.s().webapp_access(&bot, write, emoji)?;
        Ok(WebAppAccess { write, emoji })
    }

    /// Mini apps bots ask this person to open for join requests.
    pub fn webapp_join_requests(&self) -> R<Vec<WebAppJoinQuery>> {
        Ok(self.s().webapp_join_requests()?.into_iter().map(|(query_id, bot, chat, url)| WebAppJoinQuery { query_id, bot, chat, url }).collect())
    }

    /// CloudStorage.setItem.
    pub fn webapp_cloud_set(&self, bot: String, key: String, value: String) -> R<()> {
        Ok(self.s().webapp_cloud_set(&bot, &key, &value)?)
    }

    /// CloudStorage.getItems ("" for a key that is not stored).
    pub fn webapp_cloud_get(&self, bot: String, keys: Vec<String>) -> R<Vec<String>> {
        Ok(self.s().webapp_cloud_get(&bot, &keys)?)
    }

    /// CloudStorage.removeItems.
    pub fn webapp_cloud_remove(&self, bot: String, keys: Vec<String>) -> R<()> {
        Ok(self.s().webapp_cloud_remove(&bot, &keys)?)
    }

    /// CloudStorage.getKeys.
    pub fn webapp_cloud_keys(&self, bot: String) -> R<Vec<String>> {
        Ok(self.s().webapp_cloud_keys(&bot)?)
    }

    /// DeviceStorage (`secure` false) / SecureStorage (true) setItem; none removes.
    pub fn webapp_local_set(&self, secure: bool, bot: String, key: String, value: Option<String>) -> R<()> {
        Ok(self.s().webapp_local_set(secure, &bot, &key, value.as_deref())?)
    }

    pub fn webapp_local_get(&self, secure: bool, bot: String, key: String) -> R<Option<String>> {
        Ok(self.s().webapp_local_get(secure, &bot, &key)?)
    }

    pub fn webapp_local_clear(&self, secure: bool, bot: String) -> R<()> {
        Ok(self.s().webapp_local_clear(secure, &bot)?)
    }
}
