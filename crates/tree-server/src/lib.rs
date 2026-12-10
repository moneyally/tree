//! Tree server.
//!
//! Stores and forwards ciphertext. It never sees plaintext or MLS keys:
//! messages and key packages are opaque byte strings.
//!
//! * [`accounts`] — signup with proof-of-work, device list and removal
//! * [`links`] — device linking with a two-sided confirmation code
//! * [`keypackages`] — one-time MLS key packages
//! * [`messages`] — per-device mailboxes with long-poll
//! * [`commits`] — commit ordering: first commit per group and epoch wins
//! * [`invites`] — group invite links (hash of the secret, expiry, use limit)
//! * [`push`] — content-free wake-ups to allowed push gateways
//! * [`recovery`] — a new device joins its account with the recovery phrase
//! * [`usernames`] — @usernames and their links, stored as hashes only
//! * [`attachments`] — encrypted attachments (padded ciphertext, uploaded in resumable parts)
//! * [`reports`] — reports with message franking, account suspension
//! * [`public`] — public groups and channels: plaintext, a separate data path (not end-to-end)
//! * [`bots`] — bot accounts, tokens (stored as HMACs), gateway devices, the bot directory
//! * [`features`] — operator flags with apply/release
//! * [`relay`] — GIF search and map tiles fetched for devices (off by default)
//!
//! Privacy: no IP addresses, message bodies or key packages are logged. Logs
//! carry method, route template, status and latency only. The sender of a
//! message is known only while its request is processed and is never stored
//! with the message; a send with an idempotency key leaves a record of the
//! sending device and the day, without recipients or body, for one to two
//! days, holding only an HMAC of the request under a key that is never
//! stored, so a copy of the database cannot join it to a message
//! ([`messages`], PROTOCOL.md 8.10).

pub mod accounts;
pub mod attachments;
pub mod auth;
pub mod bot_api;
pub mod bots;
pub mod calls;
pub mod commits;
pub mod config;
pub mod error;
pub mod features;
pub mod invites;
pub mod keypackages;
pub mod limits;
pub mod links;
pub mod messages;
pub mod premium;
pub mod dice;
pub mod public;
pub mod push;
pub mod recovery;
pub mod recovery_password;
pub mod passkeys;
pub mod relay;
pub mod reports;
pub mod usernames;
pub mod util;
pub mod webapp;
pub mod wire;

use std::collections::HashMap;
use std::net::{IpAddr, SocketAddr};
use std::ops::Deref;
use std::str::FromStr;
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use axum::extract::{MatchedPath, Request, State};
use axum::http::{HeaderMap, StatusCode};
use axum::middleware::{self, Next};
use axum::response::Response;
use axum::routing::{delete, get, post, put};
use axum::{Json, Router};
use serde_json::json;
use sqlx::sqlite::{SqliteConnectOptions, SqliteJournalMode, SqlitePoolOptions, SqliteSynchronous};
use sqlx::SqlitePool;
use tokio::net::TcpListener;
use tokio::sync::{oneshot, Notify};
use tokio::task::JoinHandle;

pub use config::Config;
use error::{ApiError, ApiResult};
use limits::{ip_key, RateLimiter, ReplayCache};

pub type BoxError = Box<dyn std::error::Error + Send + Sync>;

/// Shared server state.
#[derive(Clone)]
pub struct AppState(Arc<Inner>);

pub struct Inner {
    pub db: SqlitePool,
    pub cfg: Config,
    pub replay: ReplayCache,
    pub device_limiter: RateLimiter<String>,
    pub signup_limiter: RateLimiter<[u8; 16]>,
    pub waiters: Waiters,
    pub franking: tokio::sync::OnceCell<[u8; 32]>,
    /// Devices to wake through their push endpoint (see [`push`]).
    pub push: Option<tokio::sync::mpsc::Sender<String>>,
    /// GIF and map relays (see [`relay`]).
    pub relay: relay::Relay,
    /// Keys of the idempotency request tags, in memory only (PROTOCOL.md 8.10).
    pub request_tags: messages::RequestTagKeys,
    /// One writer per upload at a time (see [`attachments::UploadLocks`]).
    pub upload_locks: attachments::UploadLocks,
    /// Public spaces with new posts, for their subscribers' wake-ups.
    pub public_wakes: public::PublicWakes,
    /// One bucket per bot over all its requests (see [`bots`]).
    pub bot_limiter: RateLimiter<String>,
    /// The key of the bot token HMACs (configured, or kept in the database).
    pub bot_key: tokio::sync::OnceCell<[u8; 32]>,
    /// Open gateway registration challenges (memory only).
    pub bot_challenges: bots::Challenges,
}

impl Deref for AppState {
    type Target = Inner;
    fn deref(&self) -> &Inner {
        &self.0
    }
}

impl AppState {
    pub fn new(db: SqlitePool, cfg: Config) -> Self {
        Self::with_push(db, cfg, None)
    }

    pub fn with_push(db: SqlitePool, cfg: Config, push: Option<tokio::sync::mpsc::Sender<String>>) -> Self {
        Self(Arc::new(Inner {
            device_limiter: RateLimiter::new(cfg.rate_per_sec, cfg.rate_burst),
            signup_limiter: RateLimiter::new(cfg.signup_per_hour / 3600.0, cfg.signup_burst),
            replay: ReplayCache::new(),
            waiters: Waiters::default(),
            franking: tokio::sync::OnceCell::new(),
            push,
            relay: relay::Relay::new(cfg.relay_allow_http),
            request_tags: messages::RequestTagKeys::default(),
            upload_locks: attachments::UploadLocks::default(),
            public_wakes: public::PublicWakes::default(),
            bot_limiter: RateLimiter::new(cfg.bot_rate_per_sec, cfg.bot_rate_burst),
            bot_key: tokio::sync::OnceCell::new(),
            bot_challenges: bots::Challenges::default(),
            db,
            cfg,
        }))
    }

    /// Takes `cost` tokens from the device's bucket.
    pub fn rate_device(&self, device_id: &str, cost: f64) -> ApiResult<()> {
        self.device_limiter
            .take(&device_id.to_string(), cost)
            .map_err(ApiError::rate_limited)
    }

    /// Takes `cost` tokens from the bot's bucket (every request of the bot's
    /// devices, and its gateway registrations).
    pub fn rate_bot(&self, bot: &str, cost: f64) -> ApiResult<()> {
        self.bot_limiter.take(&bot.to_string(), cost).map_err(ApiError::rate_limited)
    }

    /// Something arrived for `device_id`: wake its long-poll and, if it has
    /// a push endpoint, the app.
    pub fn wake(&self, device_id: &str) {
        self.waiters.notify(device_id);
        if let Some(p) = &self.push {
            let _ = p.try_send(device_id.to_string());
        }
    }

    /// The server's franking key (created in the database on first use).
    pub async fn franking_key(&self) -> ApiResult<[u8; 32]> {
        Ok(*self.franking.get_or_try_init(|| reports::franking_key(&self.db)).await?)
    }

    /// Client address for the signup limit. Used only in memory.
    pub fn client_ip(&self, headers: &HeaderMap, peer: SocketAddr) -> IpAddr {
        if self.cfg.trust_forwarded_for {
            let forwarded = headers
                .get("x-forwarded-for")
                .and_then(|v| v.to_str().ok())
                .and_then(|v| v.rsplit(',').next())
                .and_then(|v| IpAddr::from_str(v.trim()).ok());
            if let Some(ip) = forwarded {
                return ip;
            }
        }
        peer.ip()
    }

    pub fn rate_signup(&self, ip: IpAddr) -> ApiResult<()> {
        self.signup_limiter
            .take(&ip_key(ip), 1.0)
            .map_err(ApiError::rate_limited)
    }
}

/// Wake-up signals for long-polling devices.
#[derive(Default)]
pub struct Waiters {
    map: Mutex<HashMap<String, Arc<Notify>>>,
}

impl Waiters {
    pub fn subscribe(&self, device_id: &str) -> Arc<Notify> {
        let mut map = self.map.lock().unwrap_or_else(|e| e.into_inner());
        map.entry(device_id.to_string()).or_default().clone()
    }

    pub fn notify(&self, device_id: &str) {
        let map = self.map.lock().unwrap_or_else(|e| e.into_inner());
        if let Some(n) = map.get(device_id) {
            n.notify_waiters();
        }
    }

    /// Drops a subscription; removes the entry once nobody waits on it.
    pub fn unsubscribe(&self, device_id: &str, n: Arc<Notify>) {
        drop(n);
        let mut map = self.map.lock().unwrap_or_else(|e| e.into_inner());
        if map
            .get(device_id)
            .is_some_and(|e| Arc::strong_count(e) == 1)
        {
            map.remove(device_id);
        }
    }

    pub fn len(&self) -> usize {
        self.map.lock().unwrap_or_else(|e| e.into_inner()).len()
    }

    pub fn is_empty(&self) -> bool {
        self.len() == 0
    }
}

/// Opens the database and applies the embedded migrations.
pub async fn open_db(url: &str) -> Result<SqlitePool, BoxError> {
    let opts = SqliteConnectOptions::from_str(url)?
        .create_if_missing(true)
        .journal_mode(SqliteJournalMode::Wal)
        .synchronous(SqliteSynchronous::Normal)
        .foreign_keys(true)
        .busy_timeout(Duration::from_secs(10))
        // Deleted ciphertext is overwritten in the database file, not just unlinked.
        .pragma("secure_delete", "ON");
    let pool = SqlitePoolOptions::new()
        .max_connections(8)
        .connect_with(opts)
        .await?;
    sqlx::migrate!("./migrations").run(&pool).await?;
    features::seed(&pool).await?;
    Ok(pool)
}

/// The HTTP API.
pub fn router(state: AppState) -> Router {
    Router::new()
        .route("/healthz", get(healthz))
        .route("/v1/accounts", post(accounts::signup).delete(accounts::delete_account))
        .route(
            "/v1/devices",
            post(links::add_device_refused).get(accounts::list_devices),
        )
        .route("/v1/links", post(links::create))
        .route("/v1/links/{link_id}", get(links::status))
        .route("/v1/links/{link_id}/complete", post(links::complete))
        .route("/v1/links/{link_id}/cancel", post(links::cancel))
        .route("/v1/links/{link_id}/new", get(links::new_status).post(links::new_step))
        .route("/v1/devices/{device_id}", delete(accounts::remove_device))
        .route("/v1/keypackages", post(keypackages::upload))
        .route("/v1/keypackages/claim", post(keypackages::claim))
        .route("/v1/keypackages/count", get(keypackages::count))
        .route("/v1/keypackages/last-resort", put(keypackages::set_last_resort))
        .route("/v1/messages", post(messages::send).get(messages::fetch))
        .route("/v1/messages/ack", post(messages::ack))
        .route("/v1/commits", post(commits::submit))
        .route("/v1/uploads", post(attachments::create))
        .route("/v1/uploads/{id}", get(attachments::status).delete(attachments::cancel))
        .route("/v1/uploads/{id}/{index}", put(attachments::put_part))
        .route("/v1/attachments/{id}", get(attachments::download).delete(attachments::delete))
        .route("/v1/usernames/apply", post(usernames::apply))
        .route("/v1/usernames/release", post(usernames::release))
        .route("/v1/usernames/lookup", post(usernames::lookup))
        .route("/v1/usernames/link/apply", post(usernames::link_apply))
        .route("/v1/usernames/link/release", post(usernames::link_release))
        .route("/v1/usernames/link/lookup", post(usernames::link_lookup))
        .route("/v1/invites", post(invites::create))
        .route("/v1/invites/{token_hash}", delete(invites::revoke))
        .route("/v1/invites/join", post(invites::join))
        .route("/v1/invites/requests", get(invites::requests))
        .route("/v1/invites/requests/ack", post(invites::ack))
        .route("/v1/recovery", get(recovery::get))
        .route("/v1/recovery/apply", post(recovery::apply))
        .route("/v1/recovery/release", post(recovery::release))
        .route("/v1/recovery/recover", post(recovery::recover))
        .route("/v1/recovery/password", put(recovery_password::set).delete(recovery_password::clear))
        .route("/v1/recovery/password/{lookup}", get(recovery_password::hint))
        .route("/v1/passkeys", get(passkeys::list).post(passkeys::add))
        .route("/v1/passkeys/options", get(passkeys::options))
        .route("/v1/passkeys/login/options", post(passkeys::login_options))
        .route("/v1/passkeys/login", post(passkeys::login))
        .route("/v1/passkeys/{id}", delete(passkeys::delete))
        .route("/v1/push", post(push::set).delete(push::clear))
        .route("/v1/franking", post(reports::frank))
        .route("/v1/reports", post(reports::report).get(reports::list))
        .route("/v1/reports/{id}/resolve", post(reports::resolve))
        .route("/v1/accounts/{id}/suspend/{action}", post(reports::suspend))
        .route("/v1/public/spaces", post(public::create))
        .route("/v1/public/spaces/{id}", get(public::get).delete(public::delete_space))
        .route("/v1/public/spaces/{id}/profile", post(public::profile))
        .route("/v1/public/spaces/{id}/features/{key}/{action}", post(public::feature))
        .route("/v1/public/spaces/{id}/join", post(public::join))
        .route("/v1/public/spaces/{id}/leave", post(public::leave))
        .route("/v1/public/spaces/{id}/notify/{action}", post(public::notify))
        .route("/v1/public/spaces/{id}/admins/{account}/{action}", post(public::admin))
        .route("/v1/public/spaces/{id}/bans/{account}/{action}", post(public::ban))
        .route("/v1/public/spaces/{id}/posts", post(public::post).get(public::posts))
        .route("/v1/public/posts/{post}", put(public::edit).delete(public::delete_post))
        .route("/v1/public/handles/{handle}", get(public::by_handle))
        .route("/v1/public/directory", get(public::directory))
        .route("/v1/public/subscriptions", get(public::subscriptions))
        .route("/v1/public/reports", post(public::report))
        .route("/v1/dice/key", get(dice::key))
        .route("/v1/dice", post(dice::throw))
        .route("/v1/premium/key", get(premium::key))
        .route("/v1/premium", get(premium::status))
        .route("/v1/premium/purchase", post(premium::purchase))
        .route("/v1/accounts/{id}/premium", post(premium::grant))
        .route("/v1/bots", post(bots::create).get(bots::mine))
        .route("/v1/bots/lookup", post(bots::lookup))
        .route("/v1/bots/directory", get(bots::directory))
        .route("/v1/bots/by-username/{name}", get(bots::by_username))
        .route("/v1/bots/gateway/challenge", post(bots::gateway_challenge))
        .route("/v1/bots/gateway/register", post(bots::gateway_register))
        .route("/v1/bots/gateway/me", get(bots::gateway_me))
        .route("/v1/bots/gateway/profile", get(bot_api::gateway_profile).put(bot_api::gateway_set_profile))
        .route("/v1/bots/{id}", get(bots::get).delete(bots::delete))
        .route("/v1/bots/{id}/profile", put(bots::profile))
        .route("/v1/bots/{id}/apps", get(bots::apps))
        .route("/v1/bots/{id}/apps/{kind}/{short}", put(bots::put_app).delete(bots::delete_app))
        .route("/v1/bots/{id}/transfer", post(bots::transfer))
        .route("/v1/bots/{id}/features/{key}/{action}", post(bots::feature))
        .route("/v1/bots/{id}/token/{action}", post(bots::token))
        .route("/v1/bots/{id}/stop", post(bots::stop))
        .route("/v1/bots/{id}/chats/{chat}", get(bot_api::chat_view))
        .route("/v1/calls/ice", get(calls::ice_servers))
        .route("/v1/calls/sfu", post(calls::sfu))
        .route("/v1/relay", get(relay::status))
        .route("/v1/relay/gif/search", post(relay::gif_search))
        .route("/v1/relay/gif/media/{id}", get(relay::gif_media))
        .route("/v1/relay/map/{z}/{x}/{y}", get(relay::map_tile))
        .route("/v1/features", get(features::list))
        .route("/v1/features/{key}/apply", post(features::apply))
        .route("/v1/features/{key}/release", post(features::release))
        .merge(webapp::routes())
        .fallback(not_found)
        .method_not_allowed_fallback(method_not_allowed)
        .layer(middleware::from_fn(log_requests))
        .with_state(state)
}

async fn healthz(State(state): State<AppState>) -> ApiResult<Json<serde_json::Value>> {
    sqlx::query("SELECT 1").execute(&state.db).await?;
    Ok(Json(json!({ "status": "ok" })))
}

async fn not_found() -> ApiError {
    ApiError::not_found("no such endpoint")
}

async fn method_not_allowed() -> ApiError {
    ApiError::new(
        StatusCode::METHOD_NOT_ALLOWED,
        "METHOD_NOT_ALLOWED",
        "method not allowed",
    )
}

/// Logs method, route template, status and latency. Never addresses, bodies or ids.
async fn log_requests(req: Request, next: Next) -> Response {
    let method = req.method().clone();
    let route = req
        .extensions()
        .get::<MatchedPath>()
        .map(|p| p.as_str().to_owned())
        .unwrap_or_else(|| "-".to_owned());
    let start = Instant::now();
    let resp = next.run(req).await;
    tracing::info!(
        target: "tree_server::http",
        method = %method,
        route = %route,
        status = resp.status().as_u16(),
        ms = start.elapsed().as_millis() as u64,
    );
    resp
}

/// Deletes undelivered messages older than the TTL and any orphaned bodies,
/// idempotency records older than yesterday, attachments older than the TTL,
/// uploads unfinished after a day, and the ordering record of
/// groups none of whose devices exist any more.
/// Returns the number of bodies removed.
pub async fn purge_expired(state: &AppState, now: i64) -> Result<u64, sqlx::Error> {
    let cutoff = now - state.cfg.message_ttl_secs as i64;
    let expired = sqlx::query("DELETE FROM blobs WHERE received_at < ?")
        .bind(cutoff)
        .execute(&state.db)
        .await?
        .rows_affected();
    let orphans = sqlx::query(
        "DELETE FROM blobs WHERE NOT EXISTS (SELECT 1 FROM deliveries d WHERE d.blob_id = blobs.id)",
    )
    .execute(&state.db)
    .await?
    .rows_affected();
    sqlx::query(
        "DELETE FROM groups WHERE NOT EXISTS (SELECT 1 FROM group_devices g WHERE g.group_id = groups.group_id)",
    )
    .execute(&state.db)
    .await?;
    let files = attachments::purge(state, cutoff, now).await?;
    let uploads = attachments::purge_uploads(state, now).await?;
    let invites = invites::purge(&state.db, now).await?;
    let links = links::purge(&state.db, now).await?;
    let reports = reports::purge(&state.db, now.div_euclid(86400)).await?;
    let keys = messages::purge_idempotency(&state.db, now).await?;
    let tombstones = public::purge(&state.db, cutoff).await?;
    Ok(expired + orphans + files + uploads + invites + links + reports + keys + tombstones)
}

/// A running server.
pub struct Server {
    pub addr: SocketAddr,
    pub state: AppState,
    shutdown: Option<oneshot::Sender<()>>,
    http: JoinHandle<std::io::Result<()>>,
    background: Vec<JoinHandle<()>>,
}

/// Opens the database, binds `cfg.bind_addr` and serves until [`Server::shutdown`].
pub async fn start(cfg: Config) -> Result<Server, BoxError> {
    cfg.validate()?;
    let db = open_db(&cfg.database_url).await?;
    let listener = TcpListener::bind(cfg.bind_addr).await?;
    let addr = listener.local_addr()?;
    let (push_tx, push_rx) = tokio::sync::mpsc::channel(push::QUEUE);
    let push_on = !cfg.push_allowed_hosts.is_empty();
    let state = AppState::with_push(db, cfg, push_on.then_some(push_tx));

    let mut background = Vec::new();
    if push_on {
        background.push(push::spawn(state.clone(), push_rx));
        background.push(public::spawn_wakes(state.clone()));
    }
    {
        let state = state.clone();
        background.push(tokio::spawn(async move {
            let mut tick =
                tokio::time::interval(Duration::from_secs(state.cfg.purge_interval_secs));
            loop {
                tick.tick().await;
                match purge_expired(&state, util::now_secs()).await {
                    Ok(n) => tracing::info!(target: "tree_server::purge", removed = n),
                    Err(e) => tracing::error!(target: "tree_server::purge", error = %e),
                }
            }
        }));
    }
    {
        let state = state.clone();
        background.push(tokio::spawn(async move {
            let mut tick = tokio::time::interval(Duration::from_secs(30));
            loop {
                tick.tick().await;
                state.replay.prune(util::now_secs());
                state.device_limiter.prune();
                state.signup_limiter.prune();
                state.bot_limiter.prune();
                state.bot_challenges.prune(util::now_secs());
            }
        }));
    }

    let (tx, rx) = oneshot::channel::<()>();
    let app = router(state.clone()).into_make_service_with_connect_info::<SocketAddr>();
    let http = tokio::spawn(async move {
        axum::serve(listener, app)
            .with_graceful_shutdown(async {
                let _ = rx.await;
            })
            .await
    });
    tracing::info!(target: "tree_server", %addr, "listening");
    Ok(Server {
        addr,
        state,
        shutdown: Some(tx),
        http,
        background,
    })
}

impl Server {
    /// Stops accepting connections, lets in-flight requests finish and stops background tasks.
    pub async fn shutdown(mut self) -> std::io::Result<()> {
        if let Some(tx) = self.shutdown.take() {
            let _ = tx.send(());
        }
        for t in &self.background {
            t.abort();
        }
        let result = (&mut self.http).await.unwrap_or(Ok(()));
        self.state.db.close().await;
        result
    }
}
