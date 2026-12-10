//! Secretgram group call relay, an SFU (docs/PROTOCOL.md 8.18).
//!
//! Each participant of a big group call opens one WebRTC connection
//! (ICE-lite here, DTLS-SRTP/SCTP by OpenSSL through str0m) to this relay
//! and one data channel `sframe` on it (unordered, no retransmits). It
//! sends its media frames there, already SFrame-encrypted (RFC 9605) under
//! keys from the chat's MLS group; the relay copies each frame to every
//! other participant of the same room. It never holds a key, never decodes
//! a frame, keeps nothing on disk and logs no frame.
//!
//! A participant may join only with a token the API server issued
//! (`POST /v1/calls/sfu`): `<expiry>:<random>:<base64 HMAC-SHA256(secret,
//! "tree-sfu-v1|" room "|" expiry "|" random)>`, the same shared-secret
//! scheme as TURN credentials. The room id is a hash of the call id; the
//! relay learns which connections share a room, their addresses, timing and
//! frame sizes.

use std::collections::{HashMap, VecDeque};
use std::net::{SocketAddr, UdpSocket};
use std::sync::mpsc::{Receiver, Sender};
use std::time::{Duration, Instant};

use base64::Engine;
use hmac::{Hmac, Mac};
use sha2::Sha256;
use str0m::change::SdpOffer;
use str0m::channel::ChannelId;
use str0m::net::{Protocol, Receive};
use str0m::{Candidate, Event, Input, Output, Rtc};
use subtle::ConstantTimeEq;

/// Participants in one room (the reference's server limit is 100
/// `conferenceCallSizeLimit`; its voice chats in groups have none).
pub const MAX_ROOM: usize = 1000;
/// Largest frame forwarded.
pub const MAX_FRAME: usize = 256 * 1024;
/// Rooms per relay.
pub const MAX_ROOMS: usize = 10_000;

#[derive(Debug, thiserror::Error)]
pub enum Error {
    #[error("bad token")]
    Token,
    #[error("room is full")]
    Full,
    #[error("sdp: {0}")]
    Sdp(String),
    #[error("relay stopped")]
    Stopped,
}

type HmacSha256 = Hmac<Sha256>;

fn mac(secret: &[u8], room: &str, expiry: i64, nonce: &str) -> Vec<u8> {
    let mut m = HmacSha256::new_from_slice(secret).expect("any key length");
    m.update(format!("tree-sfu-v1|{room}|{expiry}|{nonce}").as_bytes());
    m.finalize().into_bytes().to_vec()
}

/// A join token for `room` valid until `expiry` (what the API server issues).
pub fn issue_token(secret: &[u8], room: &str, expiry: i64) -> String {
    let mut n = [0u8; 12];
    getrandom::getrandom(&mut n).expect("random");
    let nonce = hex::encode(n);
    let tag = base64::engine::general_purpose::STANDARD.encode(mac(secret, room, expiry, &nonce));
    format!("{expiry}:{nonce}:{tag}")
}

/// Checks a token for `room` at `now`.
pub fn verify_token(secret: &[u8], room: &str, token: &str, now: i64) -> bool {
    let mut it = token.splitn(3, ':');
    let (Some(exp), Some(nonce), Some(tag)) = (it.next(), it.next(), it.next()) else { return false };
    let Ok(expiry) = exp.parse::<i64>() else { return false };
    let Ok(tag) = base64::engine::general_purpose::STANDARD.decode(tag) else { return false };
    expiry >= now && nonce.len() <= 64 && bool::from(mac(secret, room, expiry, nonce).ct_eq(&tag))
}

fn now_secs() -> i64 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_secs() as i64).unwrap_or(0)
}

struct Client {
    room: String,
    rtc: Rtc,
    channel: Option<ChannelId>,
}

enum Cmd {
    Join { room: String, rtc: Box<Rtc> },
}

/// A running relay: its UDP address and the join entry point.
pub struct Sfu {
    secret: Vec<u8>,
    public: SocketAddr,
    tx: Sender<Cmd>,
    members: std::sync::Arc<std::sync::Mutex<HashMap<String, usize>>>,
}

impl Sfu {
    /// Binds `bind` (UDP) and starts the relay loop; `public` is the address
    /// participants reach it at (the same unless behind a 1:1 NAT).
    pub fn start(bind: SocketAddr, public: Option<SocketAddr>, secret: &[u8]) -> std::io::Result<Sfu> {
        str0m_init();
        let socket = UdpSocket::bind(bind)?;
        let local = socket.local_addr()?;
        let public = public.unwrap_or(local);
        let (tx, rx) = std::sync::mpsc::channel();
        let members = std::sync::Arc::new(std::sync::Mutex::new(HashMap::new()));
        let m2 = members.clone();
        std::thread::Builder::new().name("sfu".into()).spawn(move || run(socket, local, rx, m2))?;
        Ok(Sfu { secret: secret.to_vec(), public, tx, members })
    }

    pub fn addr(&self) -> SocketAddr {
        self.public
    }

    /// A participant joins `room` with its token and SDP offer; returns the
    /// SDP answer.
    pub fn join(&self, room: &str, token: &str, offer: &str) -> Result<String, Error> {
        if room.is_empty() || room.len() > 64 || !verify_token(&self.secret, room, token, now_secs()) {
            return Err(Error::Token);
        }
        {
            let m = self.members.lock().unwrap();
            if m.get(room).copied().unwrap_or(0) >= MAX_ROOM || (m.len() >= MAX_ROOMS && !m.contains_key(room)) {
                return Err(Error::Full);
            }
        }
        let offer = SdpOffer::from_sdp_string(offer).map_err(|e| Error::Sdp(e.to_string()))?;
        let mut rtc = Rtc::builder().set_ice_lite(true).build(Instant::now());
        rtc.add_local_candidate(Candidate::host(self.public, "udp").map_err(|e| Error::Sdp(e.to_string()))?);
        let answer = rtc.sdp_api().accept_offer(offer).map_err(|e| Error::Sdp(e.to_string()))?;
        self.tx.send(Cmd::Join { room: room.to_string(), rtc: Box::new(rtc) }).map_err(|_| Error::Stopped)?;
        Ok(answer.to_sdp_string())
    }

    /// Participants per room now.
    pub fn rooms(&self) -> HashMap<String, usize> {
        self.members.lock().unwrap().clone()
    }
}

fn str0m_init() {
    static ONCE: std::sync::Once = std::sync::Once::new();
    ONCE.call_once(|| str0m::crypto::from_feature_flags().install_process_default());
}

fn run(socket: UdpSocket, local: SocketAddr, rx: Receiver<Cmd>, members: std::sync::Arc<std::sync::Mutex<HashMap<String, usize>>>) {
    let mut clients: Vec<Client> = Vec::new();
    let mut buf = vec![0u8; 2000];
    let mut forward: VecDeque<(usize, String, Vec<u8>)> = VecDeque::new();
    loop {
        while let Ok(Cmd::Join { room, rtc }) = rx.try_recv() {
            clients.push(Client { room, rtc: *rtc, channel: None });
        }
        let before = clients.len();
        clients.retain(|c| c.rtc.is_alive());
        let _ = before;
        {
            let mut m = HashMap::new();
            for c in &clients {
                *m.entry(c.room.clone()).or_insert(0usize) += 1;
            }
            *members.lock().unwrap() = m;
        }
        let mut timeout = Instant::now() + Duration::from_millis(100);
        for (i, c) in clients.iter_mut().enumerate() {
            loop {
                match c.rtc.poll_output() {
                    Ok(Output::Timeout(t)) => {
                        timeout = timeout.min(t);
                        break;
                    }
                    Ok(Output::Transmit(t)) => {
                        let _ = socket.send_to(&t.contents, t.destination);
                    }
                    Ok(Output::Event(e)) => match e {
                        Event::ChannelOpen(id, _) => c.channel = Some(id),
                        Event::ChannelData(d) if d.data.len() <= MAX_FRAME => forward.push_back((i, c.room.clone(), d.data)),
                        _ => {}
                    },
                    Err(_) => {
                        c.rtc.disconnect();
                        break;
                    }
                }
            }
        }
        // Copy each frame to the room's other participants.
        let mut late = Vec::new();
        while let Some((from, room, data)) = forward.pop_front() {
            for (j, c) in clients.iter_mut().enumerate() {
                if j == from || c.room != room {
                    continue;
                }
                if let Some(id) = c.channel {
                    if let Some(mut ch) = c.rtc.channel(id) {
                        let _ = ch.write(true, &data);
                    }
                }
                // Drain after the write (the single-mutation rule).
                while let Ok(o) = c.rtc.poll_output() {
                    match o {
                        Output::Timeout(_) => break,
                        Output::Transmit(t) => {
                            let _ = socket.send_to(&t.contents, t.destination);
                        }
                        // Arrived while draining: forwarded on the next round.
                        Output::Event(Event::ChannelData(d)) if d.data.len() <= MAX_FRAME => late.push((j, c.room.clone(), d.data)),
                        Output::Event(Event::ChannelOpen(id, _)) => c.channel = Some(id),
                        Output::Event(_) => {}
                    }
                }
            }
        }
        forward.extend(late);
        let wait = timeout.saturating_duration_since(Instant::now()).clamp(Duration::from_millis(1), Duration::from_millis(10));
        let _ = socket.set_read_timeout(Some(wait));
        let input = match socket.recv_from(&mut buf) {
            Ok((n, source)) => match buf[..n].try_into() {
                Ok(contents) => Some(Input::Receive(Instant::now(), Receive { proto: Protocol::Udp, source, destination: local, contents })),
                Err(_) => None,
            },
            Err(_) => None,
        };
        match input {
            Some(input) => {
                if let Some(c) = clients.iter_mut().find(|c| c.rtc.accepts(&input)) {
                    if c.rtc.handle_input(input).is_err() {
                        c.rtc.disconnect();
                    }
                }
            }
            None => {
                let now = Instant::now();
                for c in clients.iter_mut() {
                    if c.rtc.handle_input(Input::Timeout(now)).is_err() {
                        c.rtc.disconnect();
                    }
                }
            }
        }
    }
}

/// The relay's HTTP side: `POST /join` `{room, token, offer}` →
/// `{answer}`; `GET /health`.
pub fn router(sfu: std::sync::Arc<Sfu>) -> axum::Router {
    use axum::routing::{get, post};
    #[derive(serde::Deserialize)]
    struct Join {
        room: String,
        token: String,
        offer: String,
    }
    axum::Router::new()
        .route("/health", get(|| async { "ok" }))
        .route(
            "/join",
            post(move |axum::Json(j): axum::Json<Join>| {
                let sfu = sfu.clone();
                async move {
                    if j.offer.len() > 64 * 1024 {
                        return Err((axum::http::StatusCode::PAYLOAD_TOO_LARGE, "offer too large".to_string()));
                    }
                    match sfu.join(&j.room, &j.token, &j.offer) {
                        Ok(answer) => Ok(axum::Json(serde_json::json!({ "answer": answer }))),
                        Err(Error::Token) => Err((axum::http::StatusCode::FORBIDDEN, "BAD_TOKEN".into())),
                        Err(Error::Full) => Err((axum::http::StatusCode::TOO_MANY_REQUESTS, "ROOM_FULL".into())),
                        Err(e) => Err((axum::http::StatusCode::BAD_REQUEST, e.to_string())),
                    }
                }
            }),
        )
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn tokens() {
        let t = issue_token(b"secret", "room1", now_secs() + 60);
        assert!(verify_token(b"secret", "room1", &t, now_secs()));
        assert!(!verify_token(b"secret", "room2", &t, now_secs()), "another room");
        assert!(!verify_token(b"other", "room1", &t, now_secs()), "another secret");
        assert!(!verify_token(b"secret", "room1", &t, now_secs() + 120), "expired");
        assert!(!verify_token(b"secret", "room1", "1:2:3", now_secs()));
    }
}
