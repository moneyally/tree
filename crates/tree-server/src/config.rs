//! Server configuration, read from environment variables.

use std::net::SocketAddr;
use std::str::FromStr;

/// All tunables. [`Config::default`] is suitable for production except
/// `admin_token_sha256`, which must be set to use the operator endpoints.
#[derive(Debug, Clone)]
pub struct Config {
    /// `DATABASE_URL`, e.g. `sqlite:///data/tree.db`.
    pub database_url: String,
    /// `BIND_ADDR`.
    pub bind_addr: SocketAddr,
    /// `ADMIN_TOKEN_SHA256`: hex SHA-256 of the operator token. Unset = operator endpoints disabled.
    pub admin_token_sha256: Option<[u8; 32]>,
    /// `POW_BITS`: leading zero bits required for signup proof-of-work.
    pub pow_bits: u32,
    /// `MESSAGE_TTL_SECS`: undelivered messages older than this are purged.
    pub message_ttl_secs: u64,
    /// `PURGE_INTERVAL_SECS`: how often the purge task runs.
    pub purge_interval_secs: u64,
    /// `CLOCK_SKEW_SECS`: accepted distance between request timestamp and server time.
    pub clock_skew_secs: u64,
    /// `LONG_POLL_MAX_SECS`: upper bound for `GET /v1/messages?wait=N`.
    pub long_poll_max_secs: u64,
    /// `MAX_DEVICES_PER_ACCOUNT`.
    pub max_devices_per_account: u32,
    /// `MAX_KEY_PACKAGES_PER_DEVICE`: stored, unclaimed key packages per device.
    pub max_key_packages_per_device: u32,
    /// `MAX_KEY_PACKAGES_PER_UPLOAD`.
    pub max_key_packages_per_upload: usize,
    /// `MAX_KEY_PACKAGE_BYTES`: size of one decoded key package.
    pub max_key_package_bytes: usize,
    /// `MAX_MESSAGE_BYTES`: size of one decoded message body.
    pub max_message_bytes: usize,
    /// `MAX_RECIPIENTS`: device mailboxes per send or commit (a 1,000-member
    /// group with two devices each has 2,000).
    pub max_recipients: usize,
    /// `MAX_COMMIT_BYTES`: size of one decoded commit (a cold 2,000-leaf
    /// hybrid commit is about 2.3 MB, docs/BENCHMARKS.md).
    pub max_commit_bytes: usize,
    /// `MAX_WELCOME_BYTES`: size of one decoded welcome (about 2.8 MB at
    /// 2,000 leaves).
    pub max_welcome_bytes: usize,
    /// `ATTACHMENT_DIR`: where encrypted attachments are stored.
    pub attachment_dir: std::path::PathBuf,
    /// `MAX_ATTACHMENT_BYTES`: size of one encrypted attachment (the padded
    /// ciphertext). Default: a 2 GiB file plus its encryption overhead.
    pub max_attachment_bytes: u64,
    /// `UPLOAD_CHUNK_BYTES`: size of one upload / download part.
    pub upload_chunk_bytes: usize,
    /// `UPLOAD_QUOTA_BYTES_PER_DAY`: attachment bytes one account may start
    /// uploading per day (UTC).
    pub upload_quota_bytes_per_day: u64,
    /// `MAX_LIVE_BYTES_PER_ACCOUNT`: attachment bytes one account may have
    /// started uploading within the attachment lifetime (`MESSAGE_TTL_SECS`),
    /// an upper bound on what it holds on the server at any time.
    pub max_live_bytes_per_account: u64,
    /// `MIN_FREE_DISK_BYTES`: uploads are refused (`507`) when the file
    /// system of `ATTACHMENT_DIR` would have less than this free after the
    /// upload and the unfinished ones (0: no check).
    pub min_free_disk_bytes: u64,
    /// `MAX_TOTAL_ATTACHMENT_BYTES`: all stored attachments and unfinished
    /// uploads together, for systems where free space cannot be read
    /// (0: no limit).
    pub max_total_attachment_bytes: u64,
    /// `MAX_MAILBOX_MESSAGES`: pending messages per device mailbox.
    pub max_mailbox_messages: u32,
    /// `MAX_IDEMPOTENCY_KEYS`: idempotency records kept per sending device
    /// (the oldest are dropped beyond it; all expire with the message TTL).
    pub max_idempotency_keys: u32,
    /// `FETCH_LIMIT`: messages returned per fetch.
    pub fetch_limit: u32,
    /// `RATE_PER_SEC` / `RATE_BURST`: per-device token bucket.
    pub rate_per_sec: f64,
    pub rate_burst: f64,
    /// `SIGNUP_PER_HOUR` / `SIGNUP_BURST`: per-IP (IPv6: per /64) signup bucket, memory only.
    pub signup_per_hour: f64,
    pub signup_burst: f64,
    /// `TRUST_FORWARDED_FOR`: take the client address from the last
    /// `X-Forwarded-For` entry (set only behind a reverse proxy that overwrites it).
    pub trust_forwarded_for: bool,
    /// `PUSH_ALLOWED_HOSTS`: comma-separated push gateway host names devices
    /// may register endpoints at (PROTOCOL.md 8.8). Empty = push off. Only
    /// these hosts are ever contacted (no server-side request forgery).
    pub push_allowed_hosts: Vec<String>,
    /// `PUSH_ALLOW_HTTP`: accept `http://` endpoints (tests only).
    pub push_allow_http: bool,
    /// `PUSH_INTERVAL_SECS`: at most one wake-up per device this often.
    pub push_interval_secs: u64,
    /// `PUBLIC_PUSH_INTERVAL_SECS`: subscribers of a public space are woken
    /// at most once per space this often (default 60).
    pub public_push_interval_secs: u64,
    /// `GIF_PROVIDER_URL`: the GIF search endpoint the relay asks
    /// (PROTOCOL.md 8.12). Unset = no GIF relay (there is no default
    /// provider).
    pub gif_provider_url: Option<String>,
    /// `GIF_PROVIDER_KEY`: sent to the provider as a bearer token, if set.
    /// From the environment only; never in git.
    pub gif_provider_key: Option<Secret>,
    /// `MAP_TILE_URL`: tile URL template with `{z}`, `{x}`, `{y}`. Unset =
    /// no map relay.
    pub map_tile_url: Option<String>,
    /// `RELAY_MAX_BYTES`: largest answer the relays pass on.
    pub relay_max_bytes: usize,
    /// `RELAY_ALLOW_HTTP`: allow `http://` and local upstreams (tests only).
    pub relay_allow_http: bool,
    /// `PASSKEY_RP_ID`: the WebAuthn relying-party id (the domain the apps are
    /// associated with). Unset = passkeys off (src/passkeys.rs).
    pub passkey_rp_id: Option<String>,
    /// `MAX_BOTS_PER_OWNER`: bots one account may own (PROTOCOL.md 8.16).
    pub max_bots_per_owner: u32,
    /// `BOT_TOKEN_KEY`: 64 hex characters, the key of the bot token HMACs.
    /// Unset: a random key kept in the database. Set from the environment
    /// (never in git), a copy of the database alone cannot check tokens.
    pub bot_token_key: Option<SecretKey>,
    /// `BOT_RATE_PER_SEC` / `BOT_RATE_BURST`: one token bucket per bot,
    /// over all its requests (on top of the per-device bucket).
    pub bot_rate_per_sec: f64,
    pub bot_rate_burst: f64,
    /// `STUN_URLS`: comma-separated `stun:` URLs the apps use to learn
    /// their public address for calls (docs/PROTOCOL.md 8.18). Unset: none.
    pub stun_urls: Vec<String>,
    /// `TURN_URLS`: comma-separated `turn:` / `turns:` URLs of the call
    /// relays (coturn). Unset: no relay (calls between NATs may fail).
    pub turn_urls: Vec<String>,
    /// `TURN_SECRET`: the relay's `static-auth-secret` (coturn
    /// `use-auth-secret`), from the environment only; never in git.
    pub turn_secret: Option<Secret>,
    /// `TURN_TTL_SECS`: how long one set of relay credentials works
    /// (default 86400, as the TURN REST API draft suggests).
    pub turn_ttl_secs: u64,
    /// `SFU_URL`: HTTPS base URL of the group call relay (`tree-sfu`),
    /// e.g. `https://sfu.example.org`. Unset: group calls connect every
    /// participant to every other (at most 8).
    pub sfu_url: Option<String>,
    /// `SFU_SECRET`: shared with the relay (its join tokens); environment only.
    pub sfu_secret: Option<Secret>,
}

/// A configured key: never printed by `Debug`.
#[derive(Clone, PartialEq, Eq)]
pub struct SecretKey(pub [u8; 32]);

impl std::fmt::Debug for SecretKey {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str("SecretKey(..)")
    }
}

/// A configured secret: never printed by `Debug`.
#[derive(Clone, PartialEq, Eq)]
pub struct Secret(pub String);

impl std::fmt::Debug for Secret {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str("Secret(..)")
    }
}

fn env_list(name: &str) -> Vec<String> {
    std::env::var(name).unwrap_or_default().split(',').map(|u| u.trim().to_string()).filter(|u| !u.is_empty()).collect()
}

fn env_opt(name: &str) -> Option<String> {
    std::env::var(name).ok().map(|v| v.trim().to_string()).filter(|v| !v.is_empty())
}

impl Default for Config {
    fn default() -> Self {
        Self {
            database_url: "sqlite://tree-server.db".into(),
            bind_addr: "127.0.0.1:8080".parse().expect("valid default address"),
            admin_token_sha256: None,
            pow_bits: 20,
            message_ttl_secs: 30 * 24 * 3600,
            purge_interval_secs: 3600,
            clock_skew_secs: 300,
            long_poll_max_secs: 25,
            max_devices_per_account: 10,
            max_key_packages_per_device: 200,
            max_key_packages_per_upload: 100,
            max_key_package_bytes: 16 * 1024,
            max_message_bytes: 256 * 1024,
            max_recipients: 2048,
            max_commit_bytes: 4 * 1024 * 1024,
            max_welcome_bytes: 4 * 1024 * 1024,
            attachment_dir: "attachments".into(),
            max_attachment_bytes: DEFAULT_MAX_ATTACHMENT,
            upload_chunk_bytes: 1024 * 1024,
            upload_quota_bytes_per_day: 20 * 1024 * 1024 * 1024,
            max_live_bytes_per_account: 5 * 1024 * 1024 * 1024,
            min_free_disk_bytes: 1024 * 1024 * 1024,
            max_total_attachment_bytes: 0,
            max_mailbox_messages: 10_000,
            max_idempotency_keys: 10_000,
            fetch_limit: 100,
            rate_per_sec: 20.0,
            rate_burst: 200.0,
            signup_per_hour: 20.0,
            signup_burst: 10.0,
            trust_forwarded_for: false,
            push_allowed_hosts: Vec::new(),
            push_allow_http: false,
            push_interval_secs: 5,
            public_push_interval_secs: 60,
            gif_provider_url: None,
            gif_provider_key: None,
            map_tile_url: None,
            relay_max_bytes: 8 * 1024 * 1024,
            relay_allow_http: false,
            passkey_rp_id: None,
            max_bots_per_owner: 20,
            bot_token_key: None,
            bot_rate_per_sec: 10.0,
            bot_rate_burst: 200.0,
            stun_urls: Vec::new(),
            turn_urls: Vec::new(),
            turn_secret: None,
            turn_ttl_secs: 86400,
            sfu_url: None,
            sfu_secret: None,
        }
    }
}

/// Default `MAX_ATTACHMENT_BYTES`: a 2 GiB file padded to its bucket (2 GiB)
/// plus the key commitment and one 16-byte tag per 1 MiB chunk
/// (PROTOCOL.md 6.12), rounded up to 64 KiB.
pub const DEFAULT_MAX_ATTACHMENT: u64 = (2 << 30) + 64 * 1024;

#[derive(Debug)]
pub struct ConfigError(pub String);

impl std::fmt::Display for ConfigError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "configuration error: {}", self.0)
    }
}

impl std::error::Error for ConfigError {}

fn env_parse<T: FromStr>(name: &str, default: T) -> Result<T, ConfigError> {
    match std::env::var(name) {
        Ok(v) if !v.trim().is_empty() => v
            .trim()
            .parse()
            .map_err(|_| ConfigError(format!("{name} has an invalid value"))),
        _ => Ok(default),
    }
}

/// Parses a hex SHA-256 digest (64 hex characters).
pub fn parse_sha256_hex(s: &str) -> Option<[u8; 32]> {
    let bytes = hex::decode(s.trim()).ok()?;
    bytes.try_into().ok()
}

impl Config {
    pub fn from_env() -> Result<Self, ConfigError> {
        let d = Self::default();
        let admin_token_sha256 = match std::env::var("ADMIN_TOKEN_SHA256") {
            Ok(v) if !v.trim().is_empty() => Some(parse_sha256_hex(&v).ok_or_else(|| {
                ConfigError("ADMIN_TOKEN_SHA256 must be 64 hex characters".into())
            })?),
            _ => None,
        };
        let bot_token_key = match std::env::var("BOT_TOKEN_KEY") {
            Ok(v) if !v.trim().is_empty() => Some(SecretKey(parse_sha256_hex(&v).ok_or_else(|| {
                ConfigError("BOT_TOKEN_KEY must be 64 hex characters".into())
            })?)),
            _ => None,
        };
        let cfg = Self {
            database_url: env_parse("DATABASE_URL", d.database_url)?,
            bind_addr: env_parse("BIND_ADDR", d.bind_addr)?,
            admin_token_sha256,
            pow_bits: env_parse("POW_BITS", d.pow_bits)?,
            message_ttl_secs: env_parse("MESSAGE_TTL_SECS", d.message_ttl_secs)?,
            purge_interval_secs: env_parse("PURGE_INTERVAL_SECS", d.purge_interval_secs)?,
            clock_skew_secs: env_parse("CLOCK_SKEW_SECS", d.clock_skew_secs)?,
            long_poll_max_secs: env_parse("LONG_POLL_MAX_SECS", d.long_poll_max_secs)?,
            max_devices_per_account: env_parse(
                "MAX_DEVICES_PER_ACCOUNT",
                d.max_devices_per_account,
            )?,
            max_key_packages_per_device: env_parse(
                "MAX_KEY_PACKAGES_PER_DEVICE",
                d.max_key_packages_per_device,
            )?,
            max_key_packages_per_upload: env_parse(
                "MAX_KEY_PACKAGES_PER_UPLOAD",
                d.max_key_packages_per_upload,
            )?,
            max_key_package_bytes: env_parse("MAX_KEY_PACKAGE_BYTES", d.max_key_package_bytes)?,
            max_message_bytes: env_parse("MAX_MESSAGE_BYTES", d.max_message_bytes)?,
            max_recipients: env_parse("MAX_RECIPIENTS", d.max_recipients)?,
            max_commit_bytes: env_parse("MAX_COMMIT_BYTES", d.max_commit_bytes)?,
            max_welcome_bytes: env_parse("MAX_WELCOME_BYTES", d.max_welcome_bytes)?,
            attachment_dir: env_parse("ATTACHMENT_DIR", d.attachment_dir)?,
            max_attachment_bytes: env_parse("MAX_ATTACHMENT_BYTES", d.max_attachment_bytes)?,
            upload_chunk_bytes: env_parse("UPLOAD_CHUNK_BYTES", d.upload_chunk_bytes)?,
            upload_quota_bytes_per_day: env_parse("UPLOAD_QUOTA_BYTES_PER_DAY", d.upload_quota_bytes_per_day)?,
            max_live_bytes_per_account: env_parse("MAX_LIVE_BYTES_PER_ACCOUNT", d.max_live_bytes_per_account)?,
            min_free_disk_bytes: env_parse("MIN_FREE_DISK_BYTES", d.min_free_disk_bytes)?,
            max_total_attachment_bytes: env_parse("MAX_TOTAL_ATTACHMENT_BYTES", d.max_total_attachment_bytes)?,
            max_mailbox_messages: env_parse("MAX_MAILBOX_MESSAGES", d.max_mailbox_messages)?,
            max_idempotency_keys: env_parse("MAX_IDEMPOTENCY_KEYS", d.max_idempotency_keys)?,
            fetch_limit: env_parse("FETCH_LIMIT", d.fetch_limit)?,
            rate_per_sec: env_parse("RATE_PER_SEC", d.rate_per_sec)?,
            rate_burst: env_parse("RATE_BURST", d.rate_burst)?,
            signup_per_hour: env_parse("SIGNUP_PER_HOUR", d.signup_per_hour)?,
            signup_burst: env_parse("SIGNUP_BURST", d.signup_burst)?,
            trust_forwarded_for: env_parse("TRUST_FORWARDED_FOR", d.trust_forwarded_for)?,
            push_allowed_hosts: std::env::var("PUSH_ALLOWED_HOSTS")
                .unwrap_or_default()
                .split(',')
                .map(|h| h.trim().to_ascii_lowercase())
                .filter(|h| !h.is_empty())
                .collect(),
            push_allow_http: env_parse("PUSH_ALLOW_HTTP", d.push_allow_http)?,
            push_interval_secs: env_parse("PUSH_INTERVAL_SECS", d.push_interval_secs)?,
            public_push_interval_secs: env_parse("PUBLIC_PUSH_INTERVAL_SECS", d.public_push_interval_secs)?,
            gif_provider_url: env_opt("GIF_PROVIDER_URL"),
            gif_provider_key: env_opt("GIF_PROVIDER_KEY").map(Secret),
            map_tile_url: env_opt("MAP_TILE_URL"),
            relay_max_bytes: env_parse("RELAY_MAX_BYTES", d.relay_max_bytes)?,
            relay_allow_http: env_parse("RELAY_ALLOW_HTTP", d.relay_allow_http)?,
            passkey_rp_id: std::env::var("PASSKEY_RP_ID").ok().map(|v| v.trim().to_string()).filter(|v| !v.is_empty()),
            max_bots_per_owner: env_parse("MAX_BOTS_PER_OWNER", d.max_bots_per_owner)?,
            bot_token_key,
            bot_rate_per_sec: env_parse("BOT_RATE_PER_SEC", d.bot_rate_per_sec)?,
            bot_rate_burst: env_parse("BOT_RATE_BURST", d.bot_rate_burst)?,
            stun_urls: env_list("STUN_URLS"),
            turn_urls: env_list("TURN_URLS"),
            turn_secret: env_opt("TURN_SECRET").map(Secret),
            turn_ttl_secs: env_parse("TURN_TTL_SECS", d.turn_ttl_secs)?,
            sfu_url: env_opt("SFU_URL"),
            sfu_secret: env_opt("SFU_SECRET").map(Secret),
        };
        cfg.validate()?;
        Ok(cfg)
    }

    pub fn validate(&self) -> Result<(), ConfigError> {
        if self.pow_bits > 40 {
            return Err(ConfigError("POW_BITS must be at most 40".into()));
        }
        if self.fetch_limit == 0
            || self.max_recipients == 0
            || self.max_commit_bytes == 0
            || self.max_welcome_bytes == 0
            || self.max_attachment_bytes == 0
            || self.upload_quota_bytes_per_day == 0
            || self.max_live_bytes_per_account == 0
            || self.max_key_packages_per_upload == 0
            || self.max_idempotency_keys == 0
        {
            return Err(ConfigError("limits must be positive".into()));
        }
        if !(self.rate_per_sec > 0.0 && self.rate_burst >= 1.0) {
            return Err(ConfigError(
                "RATE_PER_SEC must be > 0 and RATE_BURST >= 1".into(),
            ));
        }
        if !(self.signup_per_hour > 0.0 && self.signup_burst >= 1.0) {
            return Err(ConfigError(
                "SIGNUP_PER_HOUR must be > 0 and SIGNUP_BURST >= 1".into(),
            ));
        }
        if !(4096..=16 * 1024 * 1024).contains(&self.upload_chunk_bytes) {
            return Err(ConfigError("UPLOAD_CHUNK_BYTES must be from 4096 to 16777216".into()));
        }
        if self.push_interval_secs == 0 {
            return Err(ConfigError("PUSH_INTERVAL_SECS must be positive".into()));
        }
        if self.public_push_interval_secs == 0 {
            return Err(ConfigError("PUBLIC_PUSH_INTERVAL_SECS must be positive".into()));
        }
        if self.purge_interval_secs == 0 {
            return Err(ConfigError("PURGE_INTERVAL_SECS must be positive".into()));
        }
        if !(self.bot_rate_per_sec > 0.0 && self.bot_rate_burst >= 1.0) {
            return Err(ConfigError("BOT_RATE_PER_SEC must be > 0 and BOT_RATE_BURST >= 1".into()));
        }
        if self.turn_urls.iter().any(|u| !(u.starts_with("turn:") || u.starts_with("turns:"))) || self.stun_urls.iter().any(|u| !u.starts_with("stun:")) {
            return Err(ConfigError("TURN_URLS take turn:/turns: URLs, STUN_URLS stun: URLs".into()));
        }
        if !self.turn_urls.is_empty() && self.turn_secret.is_none() {
            return Err(ConfigError("TURN_URLS needs TURN_SECRET".into()));
        }
        if self.sfu_url.is_some() && self.sfu_secret.as_ref().is_none_or(|s| s.0.len() < 32) {
            return Err(ConfigError("SFU_URL needs SFU_SECRET (at least 32 characters)".into()));
        }
        if !(60..=7 * 86400).contains(&self.turn_ttl_secs) {
            return Err(ConfigError("TURN_TTL_SECS must be from 60 to 604800".into()));
        }
        if self.relay_max_bytes == 0 {
            return Err(ConfigError("RELAY_MAX_BYTES must be positive".into()));
        }
        if self.map_tile_url.as_deref().is_some_and(|t| !(t.contains("{z}") && t.contains("{x}") && t.contains("{y}"))) {
            return Err(ConfigError("MAP_TILE_URL must contain {z}, {x} and {y}".into()));
        }
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The only test that touches the process environment (no other test
    /// reads these variables).
    #[test]
    fn from_env_reads_every_kind_of_value() {
        let set = |k: &str, v: &str| std::env::set_var(k, v);
        set("POW_BITS", "12");
        set("MAX_RECIPIENTS", "77");
        set("TRUST_FORWARDED_FOR", "true");
        set("PUSH_ALLOWED_HOSTS", " Push.Example , other.example:8443 ,");
        set("ADMIN_TOKEN_SHA256", &"ab".repeat(32));
        set("GIF_PROVIDER_URL", " https://gifs.example/search ");
        set("GIF_PROVIDER_KEY", "not-a-real-key");
        set("MAP_TILE_URL", "https://tiles.example/{z}/{x}/{y}.png");
        set("BOT_TOKEN_KEY", &"cd".repeat(32));
        set("MAX_BOTS_PER_OWNER", "3");
        let c = Config::from_env().unwrap();
        assert_eq!(c.bot_token_key, Some(SecretKey([0xcd; 32])));
        assert!(!format!("{c:?}").contains("205, 205"), "the bot token key is never printed");
        assert_eq!(c.max_bots_per_owner, 3);
        set("BOT_TOKEN_KEY", "short");
        assert!(Config::from_env().is_err());
        for k in ["BOT_TOKEN_KEY", "MAX_BOTS_PER_OWNER"] {
            std::env::remove_var(k);
        }
        assert_eq!(c.gif_provider_url.as_deref(), Some("https://gifs.example/search"));
        assert_eq!(c.gif_provider_key, Some(Secret("not-a-real-key".into())));
        assert!(!format!("{c:?}").contains("not-a-real-key"), "the key is never printed");
        assert_eq!(c.map_tile_url.as_deref(), Some("https://tiles.example/{z}/{x}/{y}.png"));
        set("MAP_TILE_URL", "https://tiles.example/tile.png");
        assert!(Config::from_env().is_err(), "a template needs z, x and y");
        for k in ["GIF_PROVIDER_URL", "GIF_PROVIDER_KEY", "MAP_TILE_URL"] {
            std::env::remove_var(k);
        }
        assert_eq!((c.pow_bits, c.max_recipients, c.trust_forwarded_for), (12, 77, true));
        assert_eq!(c.push_allowed_hosts, vec!["push.example".to_string(), "other.example:8443".into()]);
        assert_eq!(c.admin_token_sha256, Some([0xab; 32]));
        set("POW_BITS", "lots");
        assert!(Config::from_env().is_err());
        set("POW_BITS", "12");
        set("ADMIN_TOKEN_SHA256", "short");
        assert!(Config::from_env().is_err());
        for k in ["POW_BITS", "MAX_RECIPIENTS", "TRUST_FORWARDED_FOR", "PUSH_ALLOWED_HOSTS", "ADMIN_TOKEN_SHA256"] {
            std::env::remove_var(k);
        }
        assert_eq!(Config::from_env().unwrap().pow_bits, Config::default().pow_bits);
    }

    #[test]
    fn validate_refuses_unusable_limits() {
        assert!(Config::default().validate().is_ok());
        let bad: Vec<fn(&mut Config)> = vec![
            |c| c.pow_bits = 41,
            |c| c.fetch_limit = 0,
            |c| c.max_recipients = 0,
            |c| c.max_commit_bytes = 0,
            |c| c.max_welcome_bytes = 0,
            |c| c.max_attachment_bytes = 0,
            |c| c.upload_quota_bytes_per_day = 0,
            |c| c.max_live_bytes_per_account = 0,
            |c| c.upload_chunk_bytes = 100,
            |c| c.upload_chunk_bytes = 64 * 1024 * 1024,
            |c| c.max_key_packages_per_upload = 0,
            |c| c.max_idempotency_keys = 0,
            |c| c.rate_per_sec = 0.0,
            |c| c.rate_burst = 0.5,
            |c| c.signup_per_hour = 0.0,
            |c| c.signup_burst = 0.5,
            |c| c.purge_interval_secs = 0,
            |c| c.push_interval_secs = 0,
            |c| c.public_push_interval_secs = 0,
            |c| c.relay_max_bytes = 0,
            |c| c.bot_rate_per_sec = 0.0,
            |c| c.bot_rate_burst = 0.0,
        ];
        for (i, f) in bad.into_iter().enumerate() {
            let mut c = Config::default();
            f(&mut c);
            assert!(c.validate().is_err(), "case {i}");
        }
        assert!(Config { pow_bits: 40, ..Config::default() }.validate().is_ok());
    }
}
