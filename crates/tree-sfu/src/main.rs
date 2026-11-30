//! `tree-sfu`: the group call relay as a service (deploy notes in
//! `deploy/README.md` "Calls: group call relay").
//!
//! Environment: `SFU_SECRET` (shared with the API server, never in git),
//! `SFU_HTTP_ADDR` (default 127.0.0.1:8090, put behind the HTTPS proxy),
//! `SFU_UDP_ADDR` (default 0.0.0.0:3480), `SFU_PUBLIC_ADDR` (the public
//! IP:port of the UDP socket).

use std::sync::Arc;

#[tokio::main]
async fn main() {
    let secret = std::env::var("SFU_SECRET").ok().filter(|s| s.len() >= 32).expect("SFU_SECRET (at least 32 characters) must be set");
    let http: std::net::SocketAddr = std::env::var("SFU_HTTP_ADDR").unwrap_or_else(|_| "127.0.0.1:8090".into()).parse().expect("SFU_HTTP_ADDR");
    let udp: std::net::SocketAddr = std::env::var("SFU_UDP_ADDR").unwrap_or_else(|_| "0.0.0.0:3480".into()).parse().expect("SFU_UDP_ADDR");
    let public = std::env::var("SFU_PUBLIC_ADDR").ok().map(|a| a.parse().expect("SFU_PUBLIC_ADDR"));
    let sfu = Arc::new(tree_sfu::Sfu::start(udp, public, secret.as_bytes()).expect("UDP socket"));
    let listener = tokio::net::TcpListener::bind(http).await.expect("HTTP address");
    eprintln!("tree-sfu: media on {}, joins on http://{http}", sfu.addr());
    axum::serve(listener, tree_sfu::router(sfu)).await.expect("server");
}
