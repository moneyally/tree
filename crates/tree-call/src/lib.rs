//! Secretgram call media (docs/PROTOCOL.md 8.17).
//!
//! - Transport: WebRTC by str0m (ICE, DTLS-SRTP with OpenSSL, RTP/RTCP),
//!   TURN relays by turn-client-proto. No media passes the API server.
//! - End-to-end: every frame is encrypted with SFrame (RFC 9605, the sframe
//!   crate) under keys from the chat's MLS exporter (RFC 9420 §8.5, RFC 9605
//!   §5.2), so a relay or a man in the middle of the transport sees nothing.
//! - Codecs: Opus (libopus) and H.264 (OpenH264), both built from source.
//!
//! Nothing here is home-made cryptography: it wires audited or standard
//! libraries together.

pub mod codec;
pub mod keys;
pub mod link;
pub mod media;

pub use codec::VideoFrame;
pub use link::{LinkConfig, TurnServer};
pub use media::{CallMedia, MediaEvent};

#[derive(Debug, thiserror::Error)]
pub enum Error {
    #[error("crypto: {0}")]
    Crypto(String),
    #[error("codec: {0}")]
    Codec(&'static str),
    #[error("network: {0}")]
    Net(String),
    #[error("sdp: {0}")]
    Sdp(String),
}

/// Installs the OpenSSL backend for DTLS-SRTP once per process.
pub fn init() {
    static ONCE: std::sync::Once = std::sync::Once::new();
    ONCE.call_once(|| str0m::crypto::from_feature_flags().install_process_default());
}
