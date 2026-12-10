//! Feature registry: every feature has an apply and a release.
//!
//! Apps draw their settings screens from [`Registry::list`], so one
//! definition here produces the toggle on every platform.
//!
//! Rules:
//! * apply/release are idempotent and always return the current status;
//! * `AlwaysOn` features can never be released (e.g. end-to-end encryption);
//! * `AlwaysOff` features can never be applied (e.g. sending points between users);
//! * a feature released at the server layer locks the same key in lower layers;
//! * a user preference released for a chat (by a chat admin) is locked for
//!   the users of that chat (`LOCKED_BY_CHAT`);
//! * chat and server settings need an admin, bot settings the bot owner
//!   ([`Caller::is_admin`] means "has authority over the scope");
//! * plan-gated features need the plan when applied; security and
//!   moderation features are never plan-gated (security is not sold).
//!
//! Internally every feature has a [`Kind`], derived from its key, lock,
//! scope and plan, so the public [`Feature`] definition stays as it is.

use std::collections::BTreeMap;

/// Who controls a feature. Server > Chat > User for locking purposes.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord)]
pub enum Scope {
    /// Operator flag on the server.
    Server,
    /// Group setting, agreed by all members' devices; set by admins.
    Chat,
    /// Personal setting, synced only between the user's own devices.
    User,
    /// Bot setting, set by the bot owner.
    Bot,
}

/// Permanent locks.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Lock {
    None,
    /// Can never be released. The reason is shown when the button is pressed.
    AlwaysOn(&'static str),
    /// Can never be applied. The reason is shown when the button is pressed.
    AlwaysOff(&'static str),
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Plan {
    Free,
    Pro,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum State {
    Applied,
    Released,
}

/// Static definition of a feature.
#[derive(Debug, Clone)]
pub struct Feature {
    pub key: &'static str,
    pub scope: Scope,
    pub default: State,
    pub lock: Lock,
    pub plan: Plan,
    /// Roadmap stage in which the feature ships.
    pub stage: u8,
}

/// What the API and the settings screen show for one feature.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Status {
    pub key: &'static str,
    pub state: State,
    pub option: Option<String>,
    pub locked_by: Option<LockReason>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum LockReason {
    Always(&'static str),
    Server,
    Chat,
    Plan,
}

/// Error codes, identical to the server API codes.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum FeatureError {
    Unknown(String),
    /// `LOCKED_ALWAYS`
    LockedAlways(&'static str),
    /// `RELEASED_ALWAYS`
    ReleasedAlways(&'static str),
    /// `LOCKED_BY_SERVER`
    LockedByServer,
    /// `LOCKED_BY_CHAT`
    LockedByChat,
    /// `NOT_ADMIN`
    NotAdmin,
    /// `PLAN_REQUIRED`
    PlanRequired,
    /// `INVALID_OPTION`: the option does not fit the feature (see
    /// [`option_format`]); the text says what would.
    InvalidOption(String),
}

impl FeatureError {
    pub fn code(&self) -> &'static str {
        match self {
            Self::Unknown(_) => "UNKNOWN_FEATURE",
            Self::LockedAlways(_) => "LOCKED_ALWAYS",
            Self::ReleasedAlways(_) => "RELEASED_ALWAYS",
            Self::LockedByServer => "LOCKED_BY_SERVER",
            Self::LockedByChat => "LOCKED_BY_CHAT",
            Self::NotAdmin => "NOT_ADMIN",
            Self::PlanRequired => "PLAN_REQUIRED",
            Self::InvalidOption(_) => "INVALID_OPTION",
        }
    }
}

/// Context of the caller for one apply/release.
#[derive(Debug, Clone, Copy)]
pub struct Caller {
    pub plan: Plan,
    /// Authority over the feature's scope: chat admin for Chat, operator for
    /// Server, bot owner for Bot. Not needed for User scope.
    pub is_admin: bool,
}

/// What a feature is about. Decides which rules apply to it.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(crate) enum Kind {
    /// Protects keys, devices or content. Never plan-gated, never locked by
    /// a chat.
    SecurityPolicy,
    /// A setting of the group, set by its admins.
    ChatPolicy,
    /// A personal preference. A chat may release it for its members.
    UserPreference,
    /// Abuse and safety controls, and operator flags. Never plan-gated.
    ModerationPolicy,
    /// Points and paid plans.
    BillingCapability,
}

/// Device and content protection.
const SECURITY_KEYS: &[&str] = &[
    "chat.e2e",
    "chat.disappearing",
    "chat.screenshot_block",
    "chat.view_once",
    "chat.private_to_public",
    "chat.forwarding",
    "chat.export",
    "user.app_lock",
    "user.notification_content",
    "user.key_change_warning",
    "user.device_link_code",
    "user.incognito_keyboard",
    "user.app_switcher_blur",
    "user.pc_screen_security",
    "user.discoverable",
    "user.recovery_phrase",
    "user.username_link",
    "user.profile_photo_visibility",
    // A bot in a group receives only what is addressed to it (bot lanes,
    // PROTOCOL.md 8.16).
    "bot.privacy_mode",
];

/// Reporting, spam and stranger protection.
const MODERATION_KEYS: &[&str] = &[
    "user.report",
    "user.message_requests",
    "user.stranger_block",
    "user.stranger_labels",
    "user.group_safety_notice",
    "user.group_add",
    // Group moderation (Wave 3): log of admin actions, join approval, slow
    // mode, restricting members.
    "chat.admin_log",
    "chat.join_approval",
    "chat.slow_mode",
    "chat.restrict",
    // Whether bots may be in the group (Wave 5): released, receivers drop
    // what bots send and nobody can add one.
    "chat.bots",
];

/// Bot features about money: points, payments and tips.
const BOT_MONEY_KEYS: &[&str] = &["bot.pay_out_points", "bot.payments", "bot.tips"];

pub(crate) fn kind(f: &Feature) -> Kind {
    let prefix = f.key.split('.').next().unwrap_or("");
    if SECURITY_KEYS.contains(&f.key) {
        Kind::SecurityPolicy
    } else if MODERATION_KEYS.contains(&f.key) || f.scope == Scope::Server {
        Kind::ModerationPolicy
    } else if f.plan == Plan::Pro || matches!(prefix, "points" | "pro") || BOT_MONEY_KEYS.contains(&f.key) {
        Kind::BillingCapability
    } else if f.scope == Scope::Chat {
        Kind::ChatPolicy
    } else {
        Kind::UserPreference
    }
}

/// Feature definitions plus current state per scope.
pub struct Registry {
    defs: BTreeMap<&'static str, Feature>,
    state: BTreeMap<(Scope, &'static str), (State, Option<String>)>,
}

impl Registry {
    /// Registry with the stage-1 features from the design document.
    pub fn standard() -> Self {
        let mut r = Self { defs: BTreeMap::new(), state: BTreeMap::new() };
        for f in standard_features() {
            r.defs.insert(f.key, f);
        }
        r
    }

    /// Adds or replaces a feature definition. A permanently locked feature
    /// can never be redefined, so its lock can never be weakened (F-005).
    ///
    /// Security and moderation features can never require a paid plan.
    pub fn define(&mut self, f: Feature) -> Result<(), FeatureError> {
        if let Some(old) = self.defs.get(f.key) {
            match old.lock {
                Lock::AlwaysOn(r) => return Err(FeatureError::LockedAlways(r)),
                Lock::AlwaysOff(r) => return Err(FeatureError::ReleasedAlways(r)),
                Lock::None => {}
            }
        }
        // (kind() looks at security and moderation before the plan)
        if f.plan != Plan::Free && matches!(kind(&f), Kind::SecurityPolicy | Kind::ModerationPolicy) {
            return Err(FeatureError::LockedAlways(NOT_SOLD));
        }
        self.defs.insert(f.key, f);
        Ok(())
    }

    fn def(&self, key: &str) -> Result<&Feature, FeatureError> {
        self.defs.get(key).ok_or_else(|| FeatureError::Unknown(key.to_string()))
    }

    fn raw_state(&self, scope: Scope, f: &Feature) -> (State, Option<String>) {
        match f.lock {
            Lock::AlwaysOn(_) => return (State::Applied, None),
            Lock::AlwaysOff(_) => return (State::Released, None),
            Lock::None => {}
        }
        self.state.get(&(scope, f.key)).cloned().unwrap_or((f.default, None))
    }

    /// A server-level flag with the same key released => locked below.
    fn server_lock(&self, f: &Feature) -> bool {
        f.scope != Scope::Server
            && self
                .state
                .get(&(Scope::Server, f.key))
                .is_some_and(|(s, _)| *s == State::Released)
    }

    /// A user preference released by the chat => locked for its users.
    fn chat_lock(&self, f: &Feature) -> bool {
        f.scope == Scope::User
            && self
                .state
                .get(&(Scope::Chat, f.key))
                .is_some_and(|(s, _)| *s == State::Released)
    }

    pub fn status(&self, key: &str) -> Result<Status, FeatureError> {
        let f = self.def(key)?;
        let (state, option) = self.raw_state(f.scope, f);
        let locked_by = match f.lock {
            Lock::AlwaysOn(r) | Lock::AlwaysOff(r) => Some(LockReason::Always(r)),
            Lock::None if self.server_lock(f) => Some(LockReason::Server),
            Lock::None if self.chat_lock(f) => Some(LockReason::Chat),
            Lock::None => None,
        };
        let state = if matches!(locked_by, Some(LockReason::Server | LockReason::Chat)) { State::Released } else { state };
        Ok(Status { key: f.key, state, option, locked_by })
    }

    /// All features of one scope, for drawing a settings screen.
    pub fn list(&self, scope: Scope) -> Vec<Status> {
        self.defs
            .values()
            .filter(|f| f.scope == scope)
            .filter_map(|f| self.status(f.key).ok())
            .collect()
    }

    pub fn apply(&mut self, key: &str, option: Option<String>, who: Caller) -> Result<Status, FeatureError> {
        let f = self.def(key)?.clone();
        if let Lock::AlwaysOff(r) = f.lock {
            return Err(FeatureError::ReleasedAlways(r));
        }
        self.check_common(&f, who)?;
        if f.plan == Plan::Pro && who.plan != Plan::Pro {
            return Err(FeatureError::PlanRequired);
        }
        if matches!(f.lock, Lock::None) {
            let option = check_option(f.key, option)?;
            self.state.insert((f.scope, f.key), (State::Applied, option));
        }
        self.status(key)
    }

    pub fn release(&mut self, key: &str, who: Caller) -> Result<Status, FeatureError> {
        let f = self.def(key)?.clone();
        if let Lock::AlwaysOn(r) = f.lock {
            return Err(FeatureError::LockedAlways(r));
        }
        self.check_common(&f, who)?;
        if matches!(f.lock, Lock::None) {
            self.state.insert((f.scope, f.key), (State::Released, None));
        }
        self.status(key)
    }

    fn check_common(&self, f: &Feature, who: Caller) -> Result<(), FeatureError> {
        if matches!(f.scope, Scope::Chat | Scope::Server | Scope::Bot) && !who.is_admin {
            return Err(FeatureError::NotAdmin);
        }
        if self.server_lock(f) {
            return Err(FeatureError::LockedByServer);
        }
        if self.chat_lock(f) {
            return Err(FeatureError::LockedByChat);
        }
        Ok(())
    }

    /// A chat admin releases a user preference for everyone in the chat
    /// (e.g. no read receipts in this chat). Members then see it released
    /// and locked (`LOCKED_BY_CHAT`). Only plain user preferences can be
    /// locked this way, never security, moderation or billing features.
    pub fn release_for_chat(&mut self, key: &str, who: Caller) -> Result<Status, FeatureError> {
        let f = self.chat_lockable(key, who)?;
        self.state.insert((Scope::Chat, f.key), (State::Released, None));
        self.status(key)
    }

    /// Undoes [`Registry::release_for_chat`]: members choose again.
    pub fn apply_for_chat(&mut self, key: &str, who: Caller) -> Result<Status, FeatureError> {
        let f = self.chat_lockable(key, who)?;
        self.state.remove(&(Scope::Chat, f.key));
        self.status(key)
    }

    fn chat_lockable(&self, key: &str, who: Caller) -> Result<Feature, FeatureError> {
        let f = self.def(key)?.clone();
        if f.scope != Scope::User || f.lock != Lock::None || kind(&f) != Kind::UserPreference {
            return Err(FeatureError::LockedAlways(NOT_CHAT_LOCKABLE));
        }
        if !who.is_admin {
            return Err(FeatureError::NotAdmin);
        }
        if self.server_lock(&f) {
            return Err(FeatureError::LockedByServer);
        }
        Ok(f)
    }

    /// Operator flag for a key that also exists at a lower scope.
    pub fn set_server_flag(&mut self, key: &'static str, state: State) {
        self.state.insert((Scope::Server, key), (state, None));
    }
}

/// What the option of a feature may be. Defined here only, for every
/// platform: the registry refuses anything else with `INVALID_OPTION`, group
/// settings carrying anything else are rejected (PROTOCOL.md 6.11), and the
/// apps draw their choices from [`option_choices`].
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum OptionFormat {
    /// The feature takes no option.
    Nothing,
    /// A duration between `min` and `max` seconds: whole seconds (`90`) or
    /// a whole number with one unit, `s`, `m`, `h`, `d` or `w` (`30m`, `1d`,
    /// `2w`). `default` is stored when the feature is applied without one.
    Duration { min: i64, max: i64, default: Option<&'static str> },
    /// One of these words. No option means the first one.
    OneOf(&'static [&'static str]),
    /// `user.auto_download`: `<network>[:<size>]` (see [`AutoDownload`]).
    /// `default` is stored when the feature is applied without one.
    AutoDownload { default: &'static str },
    /// A text of at most `max` characters (no option: none).
    Text { max: usize },
    /// A whole number from `min` to `max`; `default` is stored when the
    /// feature is applied without one.
    Count { min: i64, max: i64, default: &'static str },
    /// A feature defined at run time with no declared format: kept as given.
    Free,
}

const MINUTE: i64 = 60;
const HOUR: i64 = 3600;
const DAY: i64 = 86400;

/// The option format of `key` (see [`OptionFormat`]).
pub fn option_format(key: &str) -> OptionFormat {
    use OptionFormat::*;
    match key {
        // How long after arrival a message disappears.
        "chat.disappearing" => Duration { min: 1, max: 365 * DAY, default: Some("1d") },
        // How long after arrival a message can still be edited / deleted
        // for everyone (no option: 24 hours).
        "chat.edit" | "chat.delete_for_all" => Duration { min: 1, max: 30 * DAY, default: None },
        "chat.mention_all" => OneOf(&["admins", "all"]),
        "user.group_add" => OneOf(&["contacts", "nobody"]),
        // How the app unlocks (no option: the passphrase).
        "user.app_lock" => OneOf(&["passphrase", "pin", "bio"]),
        "user.auto_download" => AutoDownload { default: AUTO_DOWNLOAD_DEFAULT },
        // Downloaded media older than this is deleted from the device
        // (no option: 90 days).
        "user.storage_clean" => Duration { min: 1, max: 365 * DAY, default: Some("90d") },
        // Who gets the profile photo: everyone in the user's chats (default),
        // only chats whose other members are all contacts, or nobody.
        "user.profile_photo_visibility" => OneOf(&["chats", "contacts", "nobody"]),
        // Who may create topics: admins (and roles that manage topics), or
        // every member.
        "chat.topics" => OneOf(&["admins", "all"]),
        // The text new members see once (group settings, PROTOCOL.md 6.11).
        "chat.welcome" => Text { max: WELCOME_MAX },
        // How many recent messages a new member receives.
        "chat.history_share" => Count { min: 25, max: 100, default: "50" },
        // Non-admins may send one message per this interval.
        "chat.slow_mode" => Duration { min: 10, max: HOUR, default: Some("30s") },
        k if standard_features().iter().any(|f| f.key == k) => Nothing,
        _ => Free,
    }
}

/// Longest welcome text (`chat.welcome`), in characters.
pub const WELCOME_MAX: usize = 500;

/// Seconds in a duration option (`90`, `30s`, `5m`, `1h`, `1d`, `2w`), or
/// `None` if it is not one.
pub fn parse_duration(s: &str) -> Option<i64> {
    let s = s.trim();
    let (num, unit) = match s.char_indices().last() {
        Some((i, c)) if c.is_ascii_alphabetic() => (&s[..i], c),
        _ => (s, 's'),
    };
    if num.is_empty() || num.len() > 9 || !num.bytes().all(|b| b.is_ascii_digit()) {
        return None;
    }
    let n: i64 = num.parse().ok()?;
    let mul = match unit {
        's' => 1,
        'm' => MINUTE,
        'h' => HOUR,
        'd' => DAY,
        'w' => 7 * DAY,
        _ => return None,
    };
    n.checked_mul(mul)
}

/// Checks `option` for `key` and returns what is stored: the option as
/// given (trimmed), or the format's default when there is none.
pub fn check_option(key: &str, option: Option<String>) -> Result<Option<String>, FeatureError> {
    let format = option_format(key);
    let bad = |want: String| Err(FeatureError::InvalidOption(format!("{key}: {want}")));
    match (format, option.map(|o| o.trim().to_string())) {
        (OptionFormat::Free, o) => Ok(o),
        (OptionFormat::AutoDownload { default }, None) => Ok(Some(default.to_string())),
        (OptionFormat::AutoDownload { .. }, Some(o)) => match AutoDownload::parse(&o) {
            Some(_) => Ok(Some(o)),
            None => bad("wifi, wifi+mobile or never, optionally with a size limit up to 2g (e.g. wifi:20m)".into()),
        },
        (OptionFormat::Duration { default, .. }, None) => Ok(default.map(str::to_string)),
        (OptionFormat::Count { default, .. }, None) => Ok(Some(default.to_string())),
        (OptionFormat::Text { max }, Some(o)) => {
            if o.is_empty() || o.chars().count() > max || o.chars().any(|c| c.is_control() && c != '\n') {
                bad(format!("a text of 1 to {max} characters"))
            } else {
                Ok(Some(o))
            }
        }
        (OptionFormat::Count { min, max, .. }, Some(o)) => match o.parse::<i64>() {
            Ok(n) if (min..=max).contains(&n) && o.bytes().all(|b| b.is_ascii_digit()) => Ok(Some(o)),
            _ => bad(format!("a whole number from {min} to {max}")),
        },
        (_, None) => Ok(None),
        (OptionFormat::Nothing, Some(_)) => bad("takes no option".into()),
        (OptionFormat::OneOf(words), Some(o)) => {
            if words.contains(&o.as_str()) {
                Ok(Some(o))
            } else {
                bad(format!("one of {}", words.join(", ")))
            }
        }
        (OptionFormat::Duration { min, max, .. }, Some(o)) => match parse_duration(&o) {
            Some(n) if (min..=max).contains(&n) => Ok(Some(o)),
            _ => bad(format!("a duration from {min} to {max} seconds, e.g. 90, 30m, 1h, 1d, 2w")),
        },
    }
}

/// Seconds of a duration feature's option, or of its default (`None` if
/// the feature has no duration or none is set).
pub fn option_seconds(key: &str, option: Option<&str>) -> Option<i64> {
    let OptionFormat::Duration { min, max, default } = option_format(key) else { return None };
    option.or(default).and_then(parse_duration).filter(|n| (min..=max).contains(n))
}

/// The number of a count feature's option, or of its default (`None` if
/// the feature has no count).
pub fn option_count(key: &str, option: Option<&str>) -> Option<i64> {
    let OptionFormat::Count { min, max, default } = option_format(key) else { return None };
    let n = option.and_then(|o| o.parse::<i64>().ok()).filter(|n| (min..=max).contains(n));
    n.or_else(|| default.parse().ok())
}

/// Values the apps offer for a feature's option (empty: no option, or a
/// free text the app asks for, [`OptionFormat::Text`]).
pub fn option_choices(key: &str) -> Vec<String> {
    let v: &[&str] = match (key, option_format(key)) {
        ("chat.disappearing", _) => &["5m", "1h", "1d", "7d", "30d"],
        ("user.storage_clean", _) => &["30d", "90d", "365d"],
        ("chat.slow_mode", _) => &["10s", "30s", "1m", "5m", "15m", "1h"],
        (_, OptionFormat::Count { .. }) => &["25", "50", "100"],
        (_, OptionFormat::Duration { .. }) => &["15m", "1h", "1d", "7d"],
        (_, OptionFormat::OneOf(words)) => words,
        (_, OptionFormat::AutoDownload { .. }) => &["wifi:5m", "wifi:20m", "wifi:100m", "wifi+mobile:5m", "wifi+mobile:20m", "never"],
        _ => &[],
    };
    v.iter().map(|s| s.to_string()).collect()
}

/// Whether a standard feature is applied by default (`None` for unknown keys).
pub fn standard_default(key: &str) -> Option<bool> {
    standard_features().into_iter().find(|f| f.key == key).map(|f| f.default == State::Applied)
}

/// The permanent lock of a standard feature (`None` for unknown keys).
pub fn standard_lock(key: &str) -> Option<Lock> {
    standard_features().into_iter().find(|f| f.key == key).map(|f| f.lock)
}

/// A chat setting that contradicts a permanent lock (e.g. `chat.e2e`
/// released). Such a setting never takes effect: devices reject commits
/// that write one and ignore one that is already there.
pub fn contradicts_lock(key: &str, applied: bool) -> bool {
    match standard_lock(key) {
        Some(Lock::AlwaysOn(_)) => !applied,
        Some(Lock::AlwaysOff(_)) => applied,
        _ => false,
    }
}

/// `user.auto_download` when applied without an option.
pub const AUTO_DOWNLOAD_DEFAULT: &str = "wifi:20m";

/// The network a device is on, as its app reports it.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Network {
    /// Wi-Fi or any other unmetered network (wired).
    Wifi,
    /// A metered mobile network.
    Mobile,
    /// Offline or unknown: nothing downloads by itself.
    None,
}

/// The `user.auto_download` option: on which networks received files are
/// fetched without a tap, and up to which plaintext size. Written
/// `<network>[:<size>]`: network `wifi`, `wifi+mobile` or `never`; size a
/// whole number with `k`, `m` or `g` (powers of 1024), at most `2g`
/// (default `20m`).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct AutoDownload {
    pub wifi: bool,
    pub mobile: bool,
    pub max_bytes: u64,
}

impl AutoDownload {
    pub const DEFAULT_MAX: u64 = 20 << 20;

    pub fn parse(s: &str) -> Option<Self> {
        let (net, size) = match s.trim().split_once(':') {
            Some((n, z)) => (n, Some(z)),
            None => (s.trim(), None),
        };
        let (wifi, mobile) = match net {
            "wifi" => (true, false),
            "wifi+mobile" => (true, true),
            "never" => (false, false),
            _ => return None,
        };
        let max_bytes = match size {
            None => Self::DEFAULT_MAX,
            Some(z) => {
                let (num, mul) = match z.chars().last()? {
                    'k' => (&z[..z.len() - 1], 1u64 << 10),
                    'm' => (&z[..z.len() - 1], 1 << 20),
                    'g' => (&z[..z.len() - 1], 1 << 30),
                    _ => (z, 1),
                };
                if num.is_empty() || num.len() > 10 || !num.bytes().all(|b| b.is_ascii_digit()) {
                    return None;
                }
                num.parse::<u64>().ok()?.checked_mul(mul).filter(|n| *n <= 2 << 30)?
            }
        };
        Some(AutoDownload { wifi, mobile, max_bytes })
    }

    /// Whether a file of `size` plaintext bytes downloads by itself on
    /// `network` (other rules, such as "contacts only", are the caller's).
    pub fn allows(&self, network: Network, size: u64) -> bool {
        let net = match network {
            Network::Wifi => self.wifi,
            Network::Mobile => self.mobile,
            Network::None => false,
        };
        net && size <= self.max_bytes
    }
}

const NOT_SOLD: &str = "security and safety features are never sold";
const NOT_CHAT_LOCKABLE: &str = "a chat can only lock personal preferences, not security settings";

const fn feat(key: &'static str, scope: Scope, default: State, stage: u8) -> Feature {
    Feature { key, scope, default, lock: Lock::None, plan: Plan::Free, stage }
}

/// Stage-1 features and permanent locks from the design document.
pub fn standard_features() -> Vec<Feature> {
    use Scope::*;
    use State::*;
    let mut v = vec![
        // chat
        feat("chat.disappearing", Chat, Released, 1),
        feat("chat.media", Chat, Applied, 1),
        feat("chat.voice", Chat, Applied, 1),
        feat("chat.reactions", Chat, Applied, 1),
        feat("chat.edit", Chat, Applied, 1),
        feat("chat.delete_for_all", Chat, Applied, 1),
        feat("chat.screenshot_block", Chat, Released, 1),
        feat("chat.invite_link", Chat, Released, 1),
        feat("chat.formatting", Chat, Applied, 1),
        feat("chat.view_once", Chat, Applied, 1),
        feat("chat.mention_all", Chat, Applied, 1),
        // Rich chats (design stage 3, PRODUCT_PLAN.md wave 2 part A):
        // pinned messages and polls (admins, or either person in a 1:1,
        // pin); forwarding out of the chat and exporting it (apps hide
        // forward / save / copy and the client refuses while released).
        feat("chat.pins", Chat, Applied, 3),
        feat("chat.polls", Chat, Applied, 3),
        feat("chat.forwarding", Chat, Applied, 3),
        feat("chat.export", Chat, Applied, 3),
        // Voice and video calls (docs/PROTOCOL.md 8.18): 1:1 calls in a
        // 1:1 chat, group calls in a group. Released: nobody in the chat
        // can start one (the callee's "Calls" privacy rule still applies).
        feat("chat.calls", Chat, Applied, 3),
        // Rich chats (Wave 2 part B, APP_PROTOCOL.md 8): sticker and custom
        // emoji packs, GIFs found through the server relay, location and
        // live location, events with replies, round video notes, and
        // members' display names / photos for this chat only.
        feat("chat.stickers", Chat, Applied, 3),
        feat("chat.gifs", Chat, Applied, 3),
        feat("chat.location", Chat, Applied, 3),
        feat("chat.events", Chat, Applied, 3),
        feat("chat.video_notes", Chat, Applied, 3),
        feat("chat.allow_per_chat_profiles", Chat, Applied, 3),
        // Groups and communities (Wave 3, APP_PROTOCOL.md 9): topics
        // (threads), roles with permissions, any member may add members
        // (released: admins and roles with `add` only), a device-local log
        // of admin actions, a welcome text for new members, recent history
        // for new members, the next admin when the last one leaves, join
        // approval for invite links, slow mode, restricted members.
        feat("chat.topics", Chat, Released, 3),
        feat("chat.roles", Chat, Applied, 3),
        feat("chat.member_adds", Chat, Applied, 3),
        feat("chat.admin_log", Chat, Applied, 3),
        feat("chat.welcome", Chat, Released, 3),
        feat("chat.history_share", Chat, Released, 3),
        feat("chat.owner_succession", Chat, Applied, 3),
        feat("chat.join_approval", Chat, Released, 3),
        feat("chat.slow_mode", Chat, Released, 3),
        feat("chat.restrict", Chat, Applied, 3),
        // Public spaces and channels (Wave 4, PROTOCOL.md 8.15, APP_PROTOCOL.md 10):
        // a public group or channel in the server's directory and search
        // (public spaces only: a private group can never be listed); in a
        // channel, subscribers may comment on posts; the posting admin's
        // name is shown. The channel keys apply to public channels (server)
        // and to private, end-to-end channels (group settings).
        feat("chat.public_listing", Chat, Released, 3),
        feat("channel.comments", Chat, Released, 3),
        feat("channel.signatures", Chat, Released, 3),
        // Bot platform (Wave 5, design stage 2, PROTOCOL.md 8.16): admins
        // allow bots in the group (released: no bot can be added, and what
        // a bot sends is dropped).
        feat("chat.bots", Chat, Applied, 2),
        // bot (set by the bot's owner, kept by the server): a bot in a group
        // gets only messages addressed to it (privacy mode, enforced by the
        // senders' devices); the bot may be added to groups (released: 1:1
        // chats only); inline queries (flag only for now); listed in the bot
        // directory.
        feat("bot.privacy_mode", Bot, Applied, 2),
        feat("bot.join_groups", Bot, Applied, 2),
        feat("bot.inline", Bot, Released, 2),
        feat("bot.directory", Bot, Released, 2),
        // user
        feat("user.read_receipts", User, Applied, 1),
        feat("user.typing", User, Applied, 1),
        feat("user.link_preview", User, Applied, 1),
        feat("user.discoverable", User, Applied, 1),
        feat("user.message_requests", User, Applied, 1),
        feat("user.stranger_block", User, Released, 1),
        feat("user.app_lock", User, Released, 1),
        feat("user.notification_content", User, Released, 1),
        feat("user.last_seen", User, Released, 1),
        feat("user.search_index", User, Applied, 1),
        feat("user.auto_download", User, Applied, 1),
        feat("user.peek", User, Applied, 1),
        // Ghost mode (device only, each its own switch, all released by
        // default): send no read receipts / typing / "seen" while still
        // showing the others' (the reciprocal rules of user.read_receipts,
        // user.typing and user.last_seen then hold only for what this device
        // receives); keep what others deleted or edited, on this device
        // only (`tree_ghost`), shown faded.
        feat("user.ghost_no_read", User, Released, 3),
        feat("user.ghost_no_typing", User, Released, 3),
        feat("user.ghost_offline", User, Released, 3),
        feat("user.ghost_keep_deleted", User, Released, 3),
        feat("user.ghost_keep_edits", User, Released, 3),
        feat("user.quiet_folder", User, Released, 1),
        feat("user.stranger_labels", User, Applied, 1),
        feat("user.group_safety_notice", User, Applied, 1),
        feat("user.group_add", User, Applied, 1),
        feat("user.incognito_keyboard", User, Applied, 1),
        feat("user.app_switcher_blur", User, Applied, 1),
        feat("user.pc_screen_security", User, Applied, 1),
        feat("user.username", User, Released, 1),
        // Applied once the user made a recovery phrase (the app does that at
        // sign-up); released = the server forgets the recovery key.
        feat("user.recovery_phrase", User, Released, 1),
        feat("user.note_to_self", User, Applied, 1),
        feat("user.folders", User, Applied, 1),
        // Off by default as in the reference (it suggests folders, never makes them); still in 설정.
        feat("user.default_folders", User, Released, 1),
        // Chat list (device only): drafts kept per chat; a new message
        // brings an archived chat back unless it is muted; a link (and QR
        // code) that finds the @username, resettable (PROTOCOL.md 8.4).
        feat("user.drafts", User, Applied, 1),
        feat("user.unarchive_on_message", User, Applied, 1),
        // New chats from non-contacts start archived (reference archive settings).
        feat("user.archive_non_contacts", User, Released, 3),
        feat("user.username_link", User, Released, 1),
        // Deletes downloaded media files older than the option on this
        // device (message texts stay).
        feat("user.storage_clean", User, Released, 3),
        // Profile photo (encrypted attachment, shared inside MLS only) and a
        // display name / photo for one chat only (APP_PROTOCOL.md 8.6, 8.7).
        feat("user.profile_photo_visibility", User, Applied, 3),
        feat("user.per_chat_profile", User, Released, 3),
        // server flags
        feat("server.signups", Server, Applied, 1),
        // Anti-spam (design: limits for new accounts and for accounts with
        // verified reports); operators may release them.
        feat("server.new_account_limits", Server, Applied, 1),
        feat("server.report_limits", Server, Applied, 1),
        feat("server.bot_platform", Server, Applied, 2),
        feat("server.calls", Server, Applied, 3),
        // Secretgram Premium (docs/PARITY.md 14): subscriptions and the
        // signed premium status; released: no premium endpoints.
        feat("server.premium", Server, Applied, 3),
        // Public groups and channels (not end-to-end; plaintext on the server).
        feat("server.public_spaces", Server, Applied, 3),
        // Relays the operator may offer (off until applied and configured):
        // GIF search and map tiles, fetched by the server so the provider
        // never sees the user's address (PROTOCOL.md 8.12).
        feat("server.gif_relay", Server, Released, 3),
        feat("server.map_relay", Server, Released, 3),
    ];
    let locked = [
        ("chat.e2e", Chat, Lock::AlwaysOn("end-to-end encryption is why Tree exists")),
        ("user.report", User, Lock::AlwaysOn("reporting is required for safety and app stores")),
        ("user.key_change_warning", User, Lock::AlwaysOn("without it a man-in-the-middle goes unnoticed")),
        ("user.device_link_code", User, Lock::AlwaysOn("QR-only device linking is phishable")),
        ("points.send_to_user", User, Lock::AlwaysOff("points never move between people")),
        ("points.sell_or_exchange", User, Lock::AlwaysOff("points are not money or a token")),
        ("bot.pay_out_points", Bot, Lock::AlwaysOff("bots can receive points but never pay them out")),
        ("chat.private_to_public", Chat, Lock::AlwaysOff("old private messages must never become public")),
    ];
    for (key, scope, lock) in locked {
        let default = if matches!(lock, Lock::AlwaysOn(_)) { Applied } else { Released };
        v.push(Feature { key, scope, default, lock, plan: Plan::Free, stage: 1 });
    }
    // Money through bots waits for design stage 4: the owner's identity has
    // to be verified and the rules checked by a lawyer first.
    let later = [
        ("bot.payments", Lock::AlwaysOff("bot payments wait for stage 4: identity verification and legal review")),
        ("bot.tips", Lock::AlwaysOff("tips to bots wait for stage 4: identity verification and legal review")),
    ];
    for (key, lock) in later {
        v.push(Feature { key, scope: Bot, default: Released, lock, plan: Plan::Free, stage: 4 });
    }
    v
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn kinds_of_standard_features() {
        let all = standard_features();
        let k = |key: &str| kind(all.iter().find(|f| f.key == key).unwrap());
        assert_eq!(k("chat.e2e"), Kind::SecurityPolicy);
        assert_eq!(k("user.app_lock"), Kind::SecurityPolicy);
        assert_eq!(k("user.report"), Kind::ModerationPolicy);
        assert_eq!(k("server.signups"), Kind::ModerationPolicy);
        assert_eq!(k("points.send_to_user"), Kind::BillingCapability);
        assert_eq!(k("bot.pay_out_points"), Kind::BillingCapability);
        assert_eq!(k("bot.payments"), Kind::BillingCapability);
        assert_eq!(k("bot.tips"), Kind::BillingCapability);
        assert_eq!(k("bot.privacy_mode"), Kind::SecurityPolicy);
        assert_eq!(k("chat.bots"), Kind::ModerationPolicy);
        assert_eq!(k("bot.directory"), Kind::UserPreference);
        assert_eq!(k("chat.reactions"), Kind::ChatPolicy);
        assert_eq!(k("user.read_receipts"), Kind::UserPreference);
        // Every listed key exists, so the lists cannot silently rot.
        for key in SECURITY_KEYS.iter().chain(MODERATION_KEYS) {
            assert!(all.iter().any(|f| f.key == *key), "{key}");
        }
        let pro = Feature { key: "user.pro_theme", scope: Scope::User, default: State::Released, lock: Lock::None, plan: Plan::Pro, stage: 3 };
        assert_eq!(kind(&pro), Kind::BillingCapability);
        let bot = Feature { key: "bot.inline", scope: Scope::Bot, default: State::Released, lock: Lock::None, plan: Plan::Free, stage: 2 };
        assert_eq!(kind(&bot), Kind::UserPreference);
    }

    #[test]
    fn auto_download_option() {
        let p = |s: &str| AutoDownload::parse(s);
        assert_eq!(p("wifi"), Some(AutoDownload { wifi: true, mobile: false, max_bytes: 20 << 20 }));
        assert_eq!(p("wifi+mobile:5m"), Some(AutoDownload { wifi: true, mobile: true, max_bytes: 5 << 20 }));
        assert_eq!(p("never").map(|a| (a.wifi, a.mobile)), Some((false, false)));
        assert_eq!(p("wifi:2g").map(|a| a.max_bytes), Some(2 << 30));
        assert_eq!(p("wifi:1500").map(|a| a.max_bytes), Some(1500));
        for bad in ["", "lte", "wifi:", "wifi:3g", "wifi:-1m", "wifi:1t", "wifi:m", "mobile"] {
            assert_eq!(p(bad), None, "{bad}");
        }
        let a = p("wifi:1k").unwrap();
        assert!(a.allows(Network::Wifi, 1024) && !a.allows(Network::Wifi, 1025));
        assert!(!a.allows(Network::Mobile, 1) && !a.allows(Network::None, 1));
        assert!(p("wifi+mobile").unwrap().allows(Network::Mobile, 1));
        // The registry checks it and stores the default.
        let mut r = Registry::standard();
        let me = Caller { plan: Plan::Free, is_admin: false };
        assert_eq!(r.apply("user.auto_download", None, me).unwrap().option.as_deref(), Some(AUTO_DOWNLOAD_DEFAULT));
        assert_eq!(r.apply("user.auto_download", Some("lte".into()), me).unwrap_err().code(), "INVALID_OPTION");
        assert_eq!(r.apply("user.auto_download", Some(" wifi+mobile:5m ".into()), me).unwrap().option.as_deref(), Some("wifi+mobile:5m"));
        assert!(option_choices("user.auto_download").iter().all(|c| p(c).is_some()));
        assert!(option_choices("user.typing").is_empty());
    }
}
