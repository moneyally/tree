//! One WebRTC connection to one other participant: ICE (host, server
//! reflexive and relayed candidates), DTLS-SRTP by OpenSSL, RTP for one
//! Opus and one H.264 stream (str0m, sans-I/O, driven by a thread here).
//!
//! The frames that pass through are already SFrame-encrypted (`media.rs`):
//! this layer protects the hop (and hides the media from the relay a second
//! time), not the content.

use std::collections::HashMap;
use std::net::{IpAddr, SocketAddr, UdpSocket};
use std::sync::mpsc::{Receiver, Sender, TryRecvError};
use std::sync::Arc;
use std::thread::JoinHandle;
use std::time::{Duration, Instant};

use str0m::change::{SdpAnswer, SdpOffer, SdpPendingOffer};
use str0m::media::{Direction, Frequency, KeyframeRequestKind, MediaKind, MediaTime, Mid};
use str0m::net::{Protocol, Receive};
use str0m::{Candidate, Event, IceConnectionState, Input, Output, Rtc};
use turn_client_proto::api::{TurnClientApi, TurnConfig, TurnEvent, TurnRecvRet};
use turn_client_proto::types::TurnCredentials;
use turn_client_proto::udp::TurnClientUdp;

use crate::Error;

/// A TURN relay with its time-limited credentials.
#[derive(Debug, Clone)]
pub struct TurnServer {
    pub addr: SocketAddr,
    pub username: String,
    pub password: String,
}

/// How a link connects.
#[derive(Debug, Clone)]
pub struct LinkConfig {
    /// This side makes the offer.
    pub offerer: bool,
    pub video: bool,
    /// Only relay candidates ("Peer-to-Peer" refused by either side): the
    /// other side never learns this device's addresses.
    pub relay_only: bool,
    /// Address the UDP socket binds to (0.0.0.0 normally, 127.0.0.1 in tests).
    pub bind: IpAddr,
    /// Host addresses to announce (empty: the socket's own address, or the
    /// address of the default route when bound to 0.0.0.0).
    pub announce: Vec<IpAddr>,
    pub stun: Vec<SocketAddr>,
    pub turn: Vec<TurnServer>,
    /// How long to wait for server-reflexive and relayed candidates before
    /// the offer or answer goes out.
    pub gather: Duration,
    /// A link to the group call relay (`tree-sfu`): frames go on one
    /// data channel `sframe` (unordered, no retransmits), each prefixed with
    /// its kind (0 audio, 1 video), instead of RTP.
    pub sfu: bool,
}

impl Default for LinkConfig {
    fn default() -> Self {
        LinkConfig { offerer: true, video: false, relay_only: false, bind: IpAddr::from([0, 0, 0, 0]), announce: Vec::new(), stun: Vec::new(), turn: Vec::new(), gather: Duration::from_millis(1500), sfu: false }
    }
}

/// To the link thread.
pub enum LinkCmd {
    RemoteSdp(String),
    RemoteCandidate(String),
    Audio(Arc<[u8]>, u64),
    Video(Arc<[u8]>, u64),
    RequestKeyframe,
    Close,
}

/// From the link thread (with the participant's id).
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum LinkEvent {
    /// Send to the other side: `kind` "offer" or "answer".
    LocalSdp { kind: String, sdp: String },
    /// A candidate found after the SDP went out (trickle ICE).
    LocalCandidate(String),
    Connected,
    Disconnected,
    Failed(String),
    Audio(Vec<u8>),
    Video(Vec<u8>),
    KeyframeWanted,
}

pub struct Link {
    tx: Sender<LinkCmd>,
    handle: Option<JoinHandle<()>>,
}

impl Link {
    pub fn start(peer: String, cfg: LinkConfig, events: Sender<(String, LinkEvent)>) -> Result<Link, Error> {
        crate::init();
        let socket = UdpSocket::bind(SocketAddr::new(cfg.bind, 0)).map_err(|e| Error::Net(e.to_string()))?;
        let (tx, rx) = std::sync::mpsc::channel();
        let handle = std::thread::Builder::new()
            .name(format!("call-link-{}", &peer[..peer.len().min(8)]))
            .spawn(move || {
                let mut d = Driver::new(peer.clone(), cfg, socket, events.clone());
                if let Err(e) = d.run(rx) {
                    let _ = events.send((peer, LinkEvent::Failed(e.to_string())));
                }
            })
            .map_err(|e| Error::Net(e.to_string()))?;
        Ok(Link { tx, handle: Some(handle) })
    }

    pub fn send(&self, cmd: LinkCmd) {
        let _ = self.tx.send(cmd);
    }
}

impl Drop for Link {
    fn drop(&mut self) {
        let _ = self.tx.send(LinkCmd::Close);
        if let Some(h) = self.handle.take() {
            let _ = h.join();
        }
    }
}

struct Turn {
    client: TurnClientUdp,
    server: SocketAddr,
    relayed: Option<SocketAddr>,
}

struct Driver {
    peer: String,
    cfg: LinkConfig,
    socket: UdpSocket,
    local: SocketAddr,
    events: Sender<(String, LinkEvent)>,
    rtc: Rtc,
    turn: Option<Turn>,
    stun_pending: HashMap<SocketAddr, Instant>,
    srflx: Vec<SocketAddr>,
    started: Instant,
    sdp_sent: bool,
    pending: Option<SdpPendingOffer>,
    audio: Option<Mid>,
    video: Option<Mid>,
    channel: Option<str0m::channel::ChannelId>,
    connected: bool,
    remote_ips: Vec<IpAddr>,
}

fn sans(now: Instant) -> turn_client_proto::stun::Instant {
    turn_client_proto::stun::Instant::from_std(now)
}

/// The address of the default route (no packet is sent).
fn default_ip() -> Option<IpAddr> {
    let s = UdpSocket::bind("0.0.0.0:0").ok()?;
    s.connect("192.0.2.1:9").ok()?;
    s.local_addr().ok().map(|a| a.ip())
}

impl Driver {
    fn new(peer: String, cfg: LinkConfig, socket: UdpSocket, events: Sender<(String, LinkEvent)>) -> Self {
        let local = socket.local_addr().expect("bound socket");
        let rtc = Rtc::builder().clear_codecs().enable_opus(true, false).enable_h264(true).build(Instant::now());
        Driver {
            peer,
            cfg,
            socket,
            local,
            events,
            rtc,
            turn: None,
            stun_pending: HashMap::new(),
            srflx: Vec::new(),
            started: Instant::now(),
            sdp_sent: false,
            pending: None,
            audio: None,
            video: None,
            channel: None,
            connected: false,
            remote_ips: Vec::new(),
        }
    }

    fn emit(&self, e: LinkEvent) {
        let _ = self.events.send((self.peer.clone(), e));
    }

    fn add_local(&mut self, c: Candidate) {
        let sdp = c.to_sdp_string();
        if self.rtc.add_local_candidate(c).is_some() && self.sdp_sent {
            self.emit(LinkEvent::LocalCandidate(sdp));
        }
    }

    fn gather(&mut self) -> Result<(), Error> {
        if !self.cfg.relay_only {
            let ips: Vec<IpAddr> = if !self.cfg.announce.is_empty() {
                self.cfg.announce.clone()
            } else if self.local.ip().is_unspecified() {
                default_ip().into_iter().collect()
            } else {
                vec![self.local.ip()]
            };
            for ip in ips {
                if let Ok(c) = Candidate::host(SocketAddr::new(ip, self.local.port()), "udp") {
                    self.add_local(c);
                }
            }
            for s in self.cfg.stun.clone() {
                let req = stun_binding_request();
                let _ = self.socket.send_to(&req, s);
                self.stun_pending.insert(s, Instant::now());
            }
        }
        if let Some(t) = self.cfg.turn.first().cloned() {
            let creds = TurnCredentials::new(&t.username, &t.password);
            let client = TurnClientUdp::allocate(self.local, t.addr, TurnConfig::new(creds));
            self.turn = Some(Turn { client, server: t.addr, relayed: None });
        } else if self.cfg.relay_only {
            return Err(Error::Net("relay only, but no relay is configured".into()));
        }
        Ok(())
    }

    fn gathering_done(&self) -> bool {
        let waited = self.started.elapsed() >= self.cfg.gather;
        let turn_done = self.turn.as_ref().is_none_or(|t| t.relayed.is_some());
        let stun_done = self.stun_pending.is_empty();
        (turn_done && stun_done) || (waited && !(self.cfg.relay_only && self.turn.as_ref().is_some_and(|t| t.relayed.is_none())))
    }

    fn make_offer(&mut self) -> Result<(), Error> {
        let mut change = self.rtc.sdp_api();
        if self.cfg.sfu {
            change.add_channel_with_config(str0m::channel::ChannelConfig {
                label: "sframe".into(),
                ordered: false,
                reliability: str0m::channel::Reliability::MaxRetransmits { retransmits: 0 },
                ..Default::default()
            });
        } else {
            let a = change.add_media(MediaKind::Audio, Direction::SendRecv, None, None, None);
            let v = self.cfg.video.then(|| change.add_media(MediaKind::Video, Direction::SendRecv, None, None, None));
            self.audio = Some(a);
            self.video = v;
        }
        let (offer, pending) = change.apply().ok_or_else(|| Error::Net("no offer".into()))?;
        self.pending = Some(pending);
        self.sdp_sent = true;
        self.emit(LinkEvent::LocalSdp { kind: "offer".into(), sdp: offer.to_sdp_string() });
        Ok(())
    }

    fn on_remote_sdp(&mut self, sdp: &str) -> Result<(), Error> {
        if let Some(p) = self.pending.take() {
            let answer = SdpAnswer::from_sdp_string(sdp).map_err(|e| Error::Sdp(e.to_string()))?;
            self.permit_from_sdp(sdp);
            self.rtc.sdp_api().accept_answer(p, answer).map_err(|e| Error::Sdp(e.to_string()))?;
        } else {
            let offer = SdpOffer::from_sdp_string(sdp).map_err(|e| Error::Sdp(e.to_string()))?;
            self.permit_from_sdp(sdp);
            let answer = self.rtc.sdp_api().accept_offer(offer).map_err(|e| Error::Sdp(e.to_string()))?;
            self.sdp_sent = true;
            self.emit(LinkEvent::LocalSdp { kind: "answer".into(), sdp: answer.to_sdp_string() });
        }
        Ok(())
    }

    /// TURN permissions for the addresses the other side announced.
    fn permit_from_sdp(&mut self, sdp: &str) {
        for line in sdp.lines() {
            if let Some(c) = line.strip_prefix("a=") {
                if let Ok(c) = Candidate::from_sdp_string(c) {
                    self.permit(c.addr().ip());
                }
            }
        }
    }

    fn permit(&mut self, ip: IpAddr) {
        if self.remote_ips.contains(&ip) {
            return;
        }
        self.remote_ips.push(ip);
        let now = Instant::now();
        if let Some(t) = &mut self.turn {
            if t.relayed.is_some() && !t.client.have_permission(turn_client_proto::stun::types::TransportType::Udp, ip) {
                let _ = t.client.create_permission(turn_client_proto::stun::types::TransportType::Udp, ip, sans(now));
            }
        }
    }

    fn handle_cmd(&mut self, cmd: LinkCmd) -> Result<bool, Error> {
        if self.cfg.sfu {
            let framed = match &cmd {
                LinkCmd::Audio(d, _) => Some((0u8, d.clone())),
                LinkCmd::Video(d, _) => Some((1u8, d.clone())),
                _ => None,
            };
            if let Some((kind, d)) = framed {
                if let Some(mut ch) = self.channel.and_then(|id| self.rtc.channel(id)) {
                    let mut buf = Vec::with_capacity(d.len() + 1);
                    buf.push(kind);
                    buf.extend_from_slice(&d);
                    let _ = ch.write(true, &buf);
                }
                return Ok(true);
            }
        }
        match cmd {
            LinkCmd::RemoteSdp(s) => self.on_remote_sdp(&s)?,
            LinkCmd::RemoteCandidate(s) => {
                let s = s.strip_prefix("a=").unwrap_or(&s).to_string();
                if let Ok(c) = Candidate::from_sdp_string(&s) {
                    self.permit(c.addr().ip());
                    self.rtc.add_remote_candidate(c);
                }
            }
            LinkCmd::Audio(data, ts) => {
                if let Some(mid) = self.audio {
                    if let Some(w) = self.rtc.writer(mid) {
                        let pt = w.payload_params().find(|p| p.spec().codec == str0m::format::Codec::Opus).map(|p| p.pt());
                        if let Some(pt) = pt {
                            let _ = w.write(pt, Instant::now(), MediaTime::new(ts, Frequency::FORTY_EIGHT_KHZ), data);
                        }
                    }
                }
            }
            LinkCmd::Video(data, ts) => {
                if let Some(mid) = self.video {
                    if let Some(w) = self.rtc.writer(mid) {
                        let pt = w.payload_params().find(|p| p.spec().codec == str0m::format::Codec::H264).map(|p| p.pt());
                        if let Some(pt) = pt {
                            let _ = w.write(pt, Instant::now(), MediaTime::from_90khz(ts), data);
                        }
                    }
                }
            }
            LinkCmd::RequestKeyframe => {
                if let Some(mid) = self.video {
                    if let Some(mut w) = self.rtc.writer(mid) {
                        let _ = w.request_keyframe(None, KeyframeRequestKind::Pli);
                    }
                }
            }
            LinkCmd::Close => {
                self.rtc.disconnect();
                return Ok(false);
            }
        }
        Ok(true)
    }

    fn drain(&mut self) -> Result<Instant, Error> {
        loop {
            match self.rtc.poll_output().map_err(|e| Error::Net(e.to_string()))? {
                Output::Timeout(t) => return Ok(t),
                Output::Transmit(t) => {
                    let relayed = self.turn.as_ref().and_then(|t| t.relayed);
                    if Some(t.source) == relayed {
                        let now = Instant::now();
                        self.permit(t.destination.ip());
                        let turn = self.turn.as_mut().expect("relay");
                        if let Ok(Some(b)) = turn.client.send_to(turn_client_proto::stun::types::TransportType::Udp, t.destination, &t.contents[..], sans(now)) {
                            let tr = b.build();
                            let _ = self.socket.send_to(&tr.data, tr.to);
                        }
                    } else {
                        let _ = self.socket.send_to(&t.contents, t.destination);
                    }
                }
                Output::Event(e) => match e {
                    Event::Connected => {
                        self.connected = true;
                        self.emit(LinkEvent::Connected);
                    }
                    Event::IceConnectionStateChange(IceConnectionState::Disconnected) => {
                        self.connected = false;
                        self.emit(LinkEvent::Disconnected);
                    }
                    Event::MediaAdded(m) => match m.kind {
                        MediaKind::Audio => self.audio = Some(m.mid),
                        MediaKind::Video => self.video = Some(m.mid),
                    },
                    Event::MediaData(d) => {
                        if Some(d.mid) == self.audio {
                            self.emit(LinkEvent::Audio(d.data.to_vec()));
                        } else if Some(d.mid) == self.video {
                            self.emit(LinkEvent::Video(d.data.to_vec()));
                        }
                    }
                    Event::KeyframeRequest(_) => self.emit(LinkEvent::KeyframeWanted),
                    Event::ChannelOpen(id, _) => self.channel = Some(id),
                    Event::ChannelData(d) if self.cfg.sfu && !d.data.is_empty() => match d.data[0] {
                        0 => self.emit(LinkEvent::Audio(d.data[1..].to_vec())),
                        1 => self.emit(LinkEvent::Video(d.data[1..].to_vec())),
                        _ => {}
                    },
                    _ => {}
                },
            }
        }
    }

    fn pump_turn(&mut self) {
        let now = Instant::now();
        let mut relayed_new = None;
        if let Some(t) = &mut self.turn {
            while let Some(tr) = t.client.poll_transmit(sans(now)) {
                let _ = self.socket.send_to(&tr.data, tr.to);
            }
            let _ = t.client.poll(sans(now));
            while let Some(ev) = t.client.poll_event() {
                if let TurnEvent::AllocationCreated(_, addr) = ev {
                    if t.relayed.is_none() {
                        t.relayed = Some(addr);
                        relayed_new = Some(addr);
                    }
                }
            }
        }
        if let Some(addr) = relayed_new {
            let ips = std::mem::take(&mut self.remote_ips);
            for ip in ips {
                self.permit(ip);
            }
            if let Ok(c) = Candidate::relayed(addr, self.local, "udp") {
                self.add_local(c);
            }
        }
    }

    fn receive(&mut self, buf: &[u8], from: SocketAddr) -> Result<(), Error> {
        let now = Instant::now();
        if self.stun_pending.remove(&from).is_some() {
            if let Some(mapped) = stun_mapped_address(buf) {
                if !self.srflx.contains(&mapped) && mapped != self.local {
                    self.srflx.push(mapped);
                    if let Ok(c) = Candidate::server_reflexive(mapped, self.local, "udp") {
                        self.add_local(c);
                    }
                }
                return Ok(());
            }
        }
        if let Some(t) = &mut self.turn {
            if from == t.server {
                let tr = turn_client_proto::stun::agent::Transmit::new(buf, turn_client_proto::stun::types::TransportType::Udp, from, self.local);
                let relayed = t.relayed;
                match t.client.recv(tr, sans(now)) {
                    TurnRecvRet::PeerData(p) => {
                        if let (Some(dst), Ok(contents)) = (relayed, p.data().try_into()) {
                            let input = Input::Receive(now, Receive { proto: Protocol::Udp, source: p.peer, destination: dst, contents });
                            self.rtc.handle_input(input).map_err(|e| Error::Net(e.to_string()))?;
                        }
                    }
                    _ => {}
                }
                return Ok(());
            }
        }
        if let Ok(contents) = buf.try_into() {
            let input = Input::Receive(now, Receive { proto: Protocol::Udp, source: from, destination: self.local_for(from), contents });
            self.rtc.handle_input(input).map_err(|e| Error::Net(e.to_string()))?;
        }
        Ok(())
    }

    /// The local address str0m knows the packet arrived on.
    fn local_for(&self, _from: SocketAddr) -> SocketAddr {
        if self.local.ip().is_unspecified() {
            let ip = self.cfg.announce.first().copied().or_else(default_ip).unwrap_or(self.local.ip());
            SocketAddr::new(ip, self.local.port())
        } else {
            self.local
        }
    }

    fn run(&mut self, rx: Receiver<LinkCmd>) -> Result<(), Error> {
        self.gather()?;
        let mut buf = vec![0u8; 2000];
        loop {
            // Commands: one mutation, then drain.
            loop {
                match rx.try_recv() {
                    Ok(cmd) => {
                        if !self.handle_cmd(cmd)? {
                            let _ = self.drain();
                            return Ok(());
                        }
                        self.drain()?;
                    }
                    Err(TryRecvError::Empty) => break,
                    Err(TryRecvError::Disconnected) => return Ok(()),
                }
            }
            if self.cfg.offerer && !self.sdp_sent && self.gathering_done() {
                self.make_offer()?;
            }
            self.pump_turn();
            let timeout = self.drain()?;
            let wait = timeout.saturating_duration_since(Instant::now()).clamp(Duration::from_millis(1), Duration::from_millis(5));
            self.socket.set_read_timeout(Some(wait)).map_err(|e| Error::Net(e.to_string()))?;
            match self.socket.recv_from(&mut buf) {
                Ok((n, from)) => {
                    let data = buf[..n].to_vec();
                    self.receive(&data, from)?;
                }
                Err(e) if matches!(e.kind(), std::io::ErrorKind::WouldBlock | std::io::ErrorKind::TimedOut) => {
                    self.rtc.handle_input(Input::Timeout(Instant::now())).map_err(|e| Error::Net(e.to_string()))?;
                }
                Err(_) => {}
            }
            self.drain()?;
            if !self.rtc.is_alive() {
                self.emit(LinkEvent::Disconnected);
                return Ok(());
            }
        }
    }
}

/// A STUN Binding request (RFC 8489 §6) with a random transaction id.
fn stun_binding_request() -> Vec<u8> {
    use turn_client_proto::stun::types::message::{Message, MessageWriteVec, BINDING};
    use turn_client_proto::stun::types::prelude::MessageWrite;
    Message::builder_request(BINDING, MessageWriteVec::new()).finish()
}

/// The XOR-MAPPED-ADDRESS of a Binding success response.
fn stun_mapped_address(buf: &[u8]) -> Option<SocketAddr> {
    use turn_client_proto::stun::types::attribute::XorMappedAddress;
    use turn_client_proto::stun::types::message::Message;
    let m = Message::from_bytes(buf).ok()?;
    let x = m.attribute::<XorMappedAddress>().ok()?;
    Some(x.addr(m.transaction_id()))
}
