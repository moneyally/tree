//! Bots for the apps (Wave 5, PROTOCOL.md 8.16): the bot factory, the bot
//! label, inline buttons. Only type conversions; the behaviour is in
//! `tree_client::bots`.

use serde_json::{json, Value};
use tree_client::{BotApp, BotCommand, BotInfo, Button, OwnedBot};

use crate::{unhex, Commit, TreeSession, R};

/// A command a bot lists (`/command`).
#[derive(Debug, Clone, uniffi::Record)]
pub struct BotCommandInfo {
    pub command: String,
    pub description: String,
}

/// What anyone may know about a bot.
#[derive(Debug, Clone, uniffi::Record)]
pub struct Bot {
    pub account: String,
    pub username: String,
    pub description: String,
    pub commands: Vec<BotCommandInfo>,
    /// `bot.privacy_mode`: in groups it gets only what is addressed to it.
    pub privacy_mode: bool,
    pub join_groups: bool,
    pub inline: bool,
    pub directory: bool,
    /// Display name (/setname); the username when none was set.
    pub name: String,
    /// Short description (/setabouttext).
    pub about: String,
    pub userpic: Option<String>,
    pub description_pic: Option<String>,
    pub inline_placeholder: String,
    pub inline_geo: bool,
    /// 0 (off), 1, 10, 100, 1000.
    pub inline_feedback: u32,
    /// "default", "commands" or "web_app".
    pub menu_type: String,
    pub menu_text: Option<String>,
    pub menu_url: Option<String>,
    pub main_app_url: Option<String>,
    /// "fullsize", "compact" or "fullscreen".
    pub main_app_mode: Option<String>,
    /// setMySettings flags that are on.
    pub settings: Vec<String>,
}

impl From<BotInfo> for Bot {
    fn from(b: BotInfo) -> Self {
        let name = b.display_name().to_string();
        let web = b.menu_web_app();
        let str_of = |v: &Option<Value>, k: &str| v.as_ref().and_then(|x| x[k].as_str()).map(str::to_string);
        let main_app_url = str_of(&b.main_app, "url");
        let main_app_mode = str_of(&b.main_app, "mode");
        let settings = b.settings.as_object().into_iter().flatten().filter(|(_, v)| v.as_bool() == Some(true)).map(|(k, _)| k.clone()).collect();
        Bot {
            name,
            about: b.about,
            userpic: b.userpic,
            description_pic: b.description_pic,
            inline_placeholder: b.inline_placeholder,
            inline_geo: b.inline_geo,
            inline_feedback: b.inline_feedback,
            menu_type: b.menu_button["type"].as_str().unwrap_or("default").to_string(),
            menu_text: web.as_ref().map(|w| w.0.clone()),
            menu_url: web.map(|w| w.1),
            main_app_url,
            main_app_mode,
            settings,
            account: b.account,
            username: b.username,
            description: b.description,
            commands: b.commands.into_iter().map(|c| BotCommandInfo { command: c.command, description: c.description }).collect(),
            privacy_mode: b.privacy_mode,
            join_groups: b.join_groups,
            inline: b.inline,
            directory: b.directory,
        }
    }
}

/// One bot feature on the owner's screen; `locked`: why it can never be
/// applied (bot payments and tips).
#[derive(Debug, Clone, uniffi::Record)]
pub struct BotFeatureInfo {
    pub key: String,
    pub applied: bool,
    pub locked: Option<String>,
}

/// A bot as its owner sees it.
#[derive(Debug, Clone, uniffi::Record)]
pub struct MyBot {
    pub bot: Bot,
    pub token_active: bool,
    pub gateway_devices: u32,
    pub contacts: u32,
    pub reports_open: u32,
    pub features: Vec<BotFeatureInfo>,
    pub domain: String,
    /// Default administrator rights that are on, for groups / channels.
    pub admin_rights_groups: Vec<String>,
    pub admin_rights_channels: Vec<String>,
}

fn on(v: &Option<Value>) -> Vec<String> {
    v.as_ref().and_then(Value::as_object).into_iter().flatten().filter(|(_, x)| x.as_bool() == Some(true)).map(|(k, _)| k.clone()).collect()
}

/// A change to a bot's profile and settings (BotFather); `None` leaves a
/// field as it is. Empty strings clear `userpic`, `description_pic`,
/// `domain`; `clear_main_app` removes the main mini app.
#[derive(Debug, Clone, Default, uniffi::Record)]
pub struct BotEdit {
    #[uniffi(default = None)]
    pub name: Option<String>,
    #[uniffi(default = None)]
    pub about: Option<String>,
    #[uniffi(default = None)]
    pub description: Option<String>,
    #[uniffi(default = None)]
    pub commands: Option<Vec<BotCommandInfo>>,
    #[uniffi(default = None)]
    pub userpic: Option<String>,
    #[uniffi(default = None)]
    pub description_pic: Option<String>,
    #[uniffi(default = None)]
    pub inline_placeholder: Option<String>,
    #[uniffi(default = None)]
    pub inline_geo: Option<bool>,
    #[uniffi(default = None)]
    pub inline_feedback: Option<u32>,
    /// "default", "commands" or "web_app" (with `menu_text`, `menu_url`).
    #[uniffi(default = None)]
    pub menu_type: Option<String>,
    #[uniffi(default = None)]
    pub menu_text: Option<String>,
    #[uniffi(default = None)]
    pub menu_url: Option<String>,
    #[uniffi(default = None)]
    pub domain: Option<String>,
    #[uniffi(default = None)]
    pub main_app_url: Option<String>,
    #[uniffi(default = None)]
    pub main_app_mode: Option<String>,
    #[uniffi(default = false)]
    pub clear_main_app: bool,
    /// Rights on (all others off) for groups / channels.
    #[uniffi(default = None)]
    pub admin_rights_groups: Option<Vec<String>>,
    #[uniffi(default = None)]
    pub admin_rights_channels: Option<Vec<String>>,
    /// setMySettings flags to set on / off.
    #[uniffi(default = [])]
    pub settings_on: Vec<String>,
    #[uniffi(default = [])]
    pub settings_off: Vec<String>,
}

impl BotEdit {
    fn json(&self) -> Value {
        let mut v = json!({});
        let mut put = |k: &str, x: Value| v[k] = x;
        if let Some(x) = &self.name { put("name", json!(x)) }
        if let Some(x) = &self.about { put("about", json!(x)) }
        if let Some(x) = &self.description { put("description", json!(x)) }
        if let Some(x) = &self.commands {
            put("commands", json!(x.iter().map(|c| json!({ "command": c.command, "description": c.description })).collect::<Vec<_>>()))
        }
        if let Some(x) = &self.userpic { put("userpic", json!(x)) }
        if let Some(x) = &self.description_pic { put("description_pic", json!(x)) }
        if let Some(x) = &self.inline_placeholder { put("inline_placeholder", json!(x)) }
        if let Some(x) = self.inline_geo { put("inline_geo", json!(x)) }
        if let Some(x) = self.inline_feedback { put("inline_feedback", json!(x)) }
        if let Some(t) = &self.menu_type {
            let b = if t == "web_app" {
                json!({ "type": "web_app", "text": self.menu_text.clone().unwrap_or_default(), "web_app": { "url": self.menu_url.clone().unwrap_or_default() } })
            } else {
                json!({ "type": t })
            };
            put("menu_button", b)
        }
        if let Some(x) = &self.domain { put("domain", json!(x)) }
        if self.clear_main_app {
            put("main_app", Value::Null)
        } else if let Some(u) = &self.main_app_url {
            put("main_app", json!({ "url": u, "mode": self.main_app_mode.clone().unwrap_or_else(|| "fullsize".into()) }))
        }
        let rights = |l: &Vec<String>| Value::Object(l.iter().map(|k| (k.clone(), json!(true))).collect());
        if let Some(x) = &self.admin_rights_groups { put("admin_rights_groups", rights(x)) }
        if let Some(x) = &self.admin_rights_channels { put("admin_rights_channels", rights(x)) }
        if !self.settings_on.is_empty() || !self.settings_off.is_empty() {
            let mut m = serde_json::Map::new();
            for k in &self.settings_on { m.insert(k.clone(), json!(true)); }
            for k in &self.settings_off { m.insert(k.clone(), json!(false)); }
            put("settings", Value::Object(m))
        }
        v
    }
}

/// A direct-link mini app ("app") or game ("game") of a bot.
#[derive(Debug, Clone, uniffi::Record)]
pub struct BotAppInfo {
    pub kind: String,
    pub short_name: String,
    pub title: String,
    pub description: String,
    pub photo: Option<String>,
    pub gif: Option<String>,
    pub url: String,
}

impl From<BotApp> for BotAppInfo {
    fn from(a: BotApp) -> Self {
        BotAppInfo { kind: a.kind, short_name: a.short_name, title: a.title, description: a.description, photo: a.photo, gif: a.gif, url: a.url }
    }
}

impl From<OwnedBot> for MyBot {
    fn from(b: OwnedBot) -> Self {
        MyBot {
            bot: b.info.into(),
            token_active: b.token_active,
            gateway_devices: b.gateway_devices,
            contacts: b.contacts,
            reports_open: b.reports_open,
            features: b.features.into_iter().map(|f| BotFeatureInfo { key: f.key, applied: f.applied, locked: f.locked }).collect(),
            domain: b.domain,
            admin_rights_groups: on(&b.admin_rights_groups),
            admin_rights_channels: on(&b.admin_rights_channels),
        }
    }
}

/// A new bot and its token: shown once, then only the gateway has it.
#[derive(Debug, Clone, uniffi::Record)]
pub struct NewBot {
    pub bot: MyBot,
    pub token: String,
}

/// An inline button under a bot's message (`kind`: "callback", "url",
/// "switch", "copy", "game", "web_app"; tree_client::bot_kit).
#[derive(Debug, Clone, uniffi::Record)]
pub struct BotButton {
    pub text: String,
    pub data: String,
    #[uniffi(default = "callback")]
    pub kind: String,
    /// `url` / `login_url` (`login`), `web_app`.
    #[uniffi(default = None)]
    pub url: Option<String>,
    #[uniffi(default = false)]
    pub login: bool,
    /// switch_inline_query*: the query; `current`: in this chat.
    #[uniffi(default = None)]
    pub query: Option<String>,
    #[uniffi(default = false)]
    pub current: bool,
    /// switch_inline_query_chosen_chat: the kinds of chat to pick from.
    #[uniffi(default = None)]
    pub chosen: Option<Vec<String>>,
    #[uniffi(default = None)]
    pub copy: Option<String>,
    /// "danger", "success", "primary".
    #[uniffi(default = None)]
    pub style: Option<String>,
}

impl From<Button> for BotButton {
    fn from(b: Button) -> Self {
        let kind = b.kind().to_string();
        let chosen = b.sw.as_ref().and_then(|s| s.chosen.as_ref()).map(|c| {
            [("users", c.users), ("bots", c.bots), ("groups", c.groups), ("channels", c.channels)].iter().filter(|x| x.1).map(|x| x.0.to_string()).collect()
        });
        BotButton {
            url: b.url.clone().or(b.web_app.clone()),
            login: b.login,
            query: b.sw.as_ref().map(|s| s.q.clone()),
            current: b.sw.as_ref().is_some_and(|s| s.cur),
            chosen,
            copy: b.copy,
            style: b.style,
            kind,
            text: b.text,
            data: b.data,
        }
    }
}

impl From<BotButton> for Button {
    fn from(b: BotButton) -> Self {
        let mut out = Button::link(&b.text, "");
        out.style = b.style;
        match b.kind.as_str() {
            "url" => {
                out.url = b.url;
                out.login = b.login;
            }
            "web_app" => out.web_app = b.url,
            "switch" => {
                let has = |k: &str| b.chosen.as_ref().is_some_and(|c| c.iter().any(|x| x == k));
                out.sw = Some(tree_client::bot_kit::SwitchInline {
                    q: b.query.unwrap_or_default(),
                    cur: b.current,
                    chosen: b.chosen.as_ref().map(|_| tree_client::bot_kit::ChosenChats { users: has("users"), bots: has("bots"), groups: has("groups"), channels: has("channels") }),
                })
            }
            "copy" => out.copy = b.copy,
            "game" => out.game = true,
            _ => out.data = b.data,
        }
        out
    }
}

pub(crate) fn rows(kb: Vec<Vec<Button>>) -> Vec<Vec<BotButton>> {
    kb.into_iter().map(|r| r.into_iter().map(BotButton::from).collect()).collect()
}

pub(crate) fn unrows(kb: Vec<Vec<BotButton>>) -> Vec<Vec<Button>> {
    kb.into_iter().map(|r| r.into_iter().map(Button::from).collect()).collect()
}

#[uniffi::export]
impl TreeSession {
    // --- the bot factory (owners) ---

    /// Creates a bot (the same proof of work as a signup, `pow_bits` as the
    /// server requires). The token is in the answer only this once.
    pub fn create_bot(&self, username: String, pow_bits: u32) -> R<NewBot> {
        let (b, token) = self.s().create_bot(&username, pow_bits)?;
        Ok(NewBot { bot: b.into(), token })
    }

    pub fn my_bots(&self) -> R<Vec<MyBot>> {
        Ok(self.s().my_bots()?.into_iter().map(Into::into).collect())
    }

    pub fn set_bot_profile(&self, account: String, description: Option<String>, commands: Option<Vec<BotCommandInfo>>) -> R<MyBot> {
        let commands: Option<Vec<BotCommand>> = commands.map(|v| v.into_iter().map(|c| BotCommand { command: c.command, description: c.description }).collect());
        Ok(self.s().set_bot_profile(&account, description.as_deref(), commands.as_deref())?.into())
    }

    /// Changes the bot's profile and settings (BotFather /setname,
    /// /setabouttext, /setuserpic, /setinline, /setmenubutton, ...).
    pub fn edit_bot(&self, account: String, edit: BotEdit) -> R<MyBot> {
        Ok(self.s().edit_bot(&account, &edit.json())?.into())
    }

    /// Uploads a public bot picture; returns the reference for [`BotEdit`] or an app.
    pub fn upload_bot_picture(&self, bytes: Vec<u8>) -> R<String> {
        Ok(self.s().upload_bot_picture(&bytes)?)
    }

    pub fn bot_picture(&self, reference: String) -> R<Vec<u8>> {
        Ok(self.s().bot_picture(&reference)?)
    }

    pub fn bot_apps(&self, account: String) -> R<Vec<BotAppInfo>> {
        Ok(self.s().bot_apps(&account)?.into_iter().map(Into::into).collect())
    }

    /// Creates or changes a mini app (`kind` "app") or a game ("game").
    pub fn put_bot_app(&self, account: String, app: BotAppInfo) -> R<BotAppInfo> {
        let a = BotApp { kind: app.kind, short_name: app.short_name, title: app.title, description: app.description, photo: app.photo, gif: app.gif, url: app.url };
        Ok(self.s().put_bot_app(&account, &a)?.into())
    }

    pub fn delete_bot_app(&self, account: String, kind: String, short_name: String) -> R<()> {
        Ok(self.s().delete_bot_app(&account, &kind, &short_name)?)
    }

    /// Gives the bot to a person who has talked to it (permanent; the token stops).
    pub fn transfer_bot(&self, account: String, to: String) -> R<()> {
        Ok(self.s().transfer_bot(&account, &to)?)
    }

    /// `bot.privacy_mode`, `bot.join_groups`, `bot.inline`, `bot.directory`;
    /// `bot.payments` and `bot.tips` are refused (`RELEASED_ALWAYS`).
    pub fn set_bot_feature(&self, account: String, key: String, apply: bool) -> R<MyBot> {
        Ok(self.s().set_bot_feature(&account, &key, apply)?.into())
    }

    /// A new token (shown once); the old one and its gateway device stop now.
    pub fn rotate_bot_token(&self, account: String) -> R<String> {
        Ok(self.s().rotate_bot_token(&account)?)
    }

    pub fn revoke_bot_token(&self, account: String) -> R<MyBot> {
        Ok(self.s().revoke_bot_token(&account)?.into())
    }

    pub fn delete_bot(&self, account: String) -> R<()> {
        Ok(self.s().delete_bot(&account)?)
    }

    // --- bots for everyone ---

    pub fn bot_directory(&self, query: String) -> R<Vec<Bot>> {
        Ok(self.s().bot_directory(&query)?.into_iter().map(Into::into).collect())
    }

    pub fn find_bot(&self, username: String) -> R<Option<Bot>> {
        Ok(self.s().find_bot(&username)?.map(Into::into))
    }

    /// Whether an account is a bot, as the server says (cached briefly).
    pub fn bot_info(&self, account: String) -> R<Option<Bot>> {
        Ok(self.s().bot_info(&account)?.map(Into::into))
    }

    /// Adds a bot (account id or @username) to a chat; refused while the
    /// chat releases `chat.bots`.
    pub fn add_bot(&self, group: String, who: String) -> R<Commit> {
        Ok(self.s().add_bot(&unhex(&group, "group")?, &who)?.0.into())
    }

    /// Blocks a bot: its messages are dropped, and it can no longer reach
    /// this account.
    pub fn block_bot(&self, account: String) -> R<()> {
        Ok(self.s().block_bot(&account)?)
    }

    /// Asks the server about the chat's bots now (labels, settings).
    pub fn refresh_bots(&self, group: String) -> R<()> {
        Ok(self.s().refresh_bots(&unhex(&group, "group")?)?)
    }

    /// The buttons under a bot's message.
    pub fn buttons(&self, group: String, id: String) -> R<Vec<Vec<BotButton>>> {
        Ok(rows(self.s().buttons(&unhex(&group, "group")?, &id)?))
    }

    /// Presses a button: only that bot gets it. Returns the press id; the
    /// bot's answer comes as `CallbackAnswer`.
    pub fn press_button(&self, group: String, id: String, data: String) -> R<String> {
        Ok(self.s().press_button(&unhex(&group, "group")?, &id, &data)?)
    }

    // --- a bot's own device (what the gateway does; for tests and tools) ---

    /// A bot's device sends a text with buttons.
    pub fn send_buttons(&self, group: String, text: String, buttons: Vec<Vec<BotButton>>, reply_to: Option<String>) -> R<String> {
        Ok(self.s().send_buttons(&unhex(&group, "group")?, &text, unrows(buttons), reply_to.as_deref())?)
    }

    /// A bot's device answers a press (`CallbackQuery`).
    pub fn answer_callback(&self, group: String, id: String, text: Option<String>, alert: bool) -> R<()> {
        Ok(self.s().answer_callback(&unhex(&group, "group")?, &id, text.as_deref(), alert)?)
    }
}

#[uniffi::export]
impl TreeSession {
    /// A bot's device in a new profile, registered with the bot token
    /// (normally the gateway does this, docs/BOT_GATEWAY.md).
    #[uniffi::constructor]
    pub fn create_bot_device(path: String, passphrase: String, server: String, token: String) -> R<std::sync::Arc<Self>> {
        Ok(Self::wrap(tree_client::Session::create_bot_device(&path, &passphrase, &server, &token)?))
    }
}
