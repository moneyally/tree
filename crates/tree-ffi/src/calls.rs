//! Calls for the apps (docs/PROTOCOL.md 8.18): the call state machine and
//! call log of `tree_client::calls`, and the media engine of `tree-call`
//! ([`CallEngine`]). Only type conversions.

use std::sync::Arc;
use std::time::Duration;

use tree_client::calls::{ActiveCall, CallLogRow, GroupCallInfo, Participant};

use crate::{member, unhex, TreeError, TreeSession, R};

#[derive(Debug, Clone, uniffi::Record)]
pub struct CallParticipantInfo {
    pub member: String,
    pub mic: bool,
    pub cam: bool,
    pub screen: bool,
    pub hand: bool,
    pub muted_by_admin: bool,
    /// It records the call on its device.
    pub rec: bool,
}

impl From<Participant> for CallParticipantInfo {
    fn from(p: Participant) -> Self {
        CallParticipantInfo { member: p.member, mic: p.mic, cam: p.cam, screen: p.screen, hand: p.hand, muted_by_admin: p.muted_by_admin, rec: p.rec }
    }
}

/// The call this device is in (or was, until dismissed).
#[derive(Debug, Clone, uniffi::Record)]
pub struct CallInfo {
    pub id: String,
    pub group: String,
    pub outgoing: bool,
    pub video: bool,
    pub conf: bool,
    /// requesting, waiting, ringing, incoming, exchanging_keys, connecting,
    /// established, reconnecting, ended, busy, failed.
    pub state: String,
    pub caller: String,
    pub peer_account: Option<String>,
    pub peer_member: Option<String>,
    pub started_at: i64,
    pub connected_at: Option<i64>,
    pub reason: Option<String>,
    pub duration: u32,
    pub mic: bool,
    pub cam: bool,
    pub screen: bool,
    pub hand: bool,
    pub muted_by_admin: bool,
    pub participants: Vec<CallParticipantInfo>,
    /// A direct connection is allowed by both sides' Peer-to-Peer rules.
    pub p2p: bool,
    /// A group call through the relay (one link, to the relay).
    pub sfu: bool,
    /// New participants join muted (a live stream).
    pub muted_new: bool,
    /// This device records the call.
    pub rec: bool,
}

impl From<ActiveCall> for CallInfo {
    fn from(c: ActiveCall) -> Self {
        CallInfo {
            p2p: c.p2p(),
            sfu: c.sfu,
            muted_new: c.muted_new,
            rec: c.rec,
            id: c.id,
            group: hex::encode(&c.group),
            outgoing: c.outgoing,
            video: c.video,
            conf: c.conf,
            state: c.state.as_str().into(),
            caller: c.caller,
            peer_account: c.peer_account,
            peer_member: c.peer_member,
            started_at: c.started_at,
            connected_at: c.connected_at,
            reason: c.reason,
            duration: c.duration,
            mic: c.mic,
            cam: c.cam,
            screen: c.screen,
            hand: c.hand,
            muted_by_admin: c.muted_by_admin,
            participants: c.participants.into_iter().map(Into::into).collect(),
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct GroupCallBar {
    pub id: String,
    pub by: String,
    pub started_at: i64,
    pub video: bool,
    pub participants: Vec<CallParticipantInfo>,
    pub sfu: bool,
    pub muted_new: bool,
}

impl From<GroupCallInfo> for GroupCallBar {
    fn from(g: GroupCallInfo) -> Self {
        GroupCallBar { id: g.id, by: g.by, started_at: g.started_at, video: g.video, participants: g.participants.into_iter().map(Into::into).collect(), sfu: g.sfu, muted_new: g.muted_new }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct CallLogEntry {
    pub group: String,
    pub msg: String,
    pub call: String,
    pub at: i64,
    pub duration: u32,
    pub reason: String,
}

/// A call log row (consecutive calls with one person and of one kind).
#[derive(Debug, Clone, uniffi::Record)]
pub struct CallLogRowInfo {
    pub group: String,
    pub account: Option<String>,
    pub outgoing: bool,
    pub missed: bool,
    pub video: bool,
    pub calls: Vec<CallLogEntry>,
}

impl From<CallLogRow> for CallLogRowInfo {
    fn from(r: CallLogRow) -> Self {
        CallLogRowInfo {
            group: hex::encode(&r.group),
            account: r.account,
            outgoing: r.outgoing,
            missed: r.missed,
            video: r.video,
            calls: r.calls.into_iter().map(|i| CallLogEntry { group: hex::encode(i.group), msg: i.msg, call: i.call, at: i.at, duration: i.duration, reason: i.reason }).collect(),
        }
    }
}

/// SFrame keys of the call in the current epoch.
#[derive(Debug, Clone, uniffi::Record)]
pub struct CallKeyInfo {
    pub epoch: u64,
    pub base_key: Vec<u8>,
    pub own_index: u32,
    /// Leaf index of each member (hex id), for pictures by participant.
    pub indices: Vec<u32>,
    pub members: Vec<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct IceServerInfo {
    pub urls: Vec<String>,
    pub username: Option<String>,
    pub credential: Option<String>,
}

/// The reference's wording key for a call line (`CallMessageOutgoing`, ...).
#[uniffi::export]
pub fn call_line_kind(data: Vec<u8>, outgoing: bool) -> Option<String> {
    let l: tree_client::calls::CallLine = serde_json::from_slice(&data).ok()?;
    Some(tree_client::calls::line_kind(&l, outgoing).to_string())
}

#[uniffi::export]
impl TreeSession {
    pub fn start_call(&self, group: String, video: bool) -> R<CallInfo> {
        Ok(self.s().start_call(&unhex(&group, "group")?, video)?.into())
    }
    pub fn join_group_call(&self, group: String, video: bool) -> R<CallInfo> {
        Ok(self.s().join_group_call(&unhex(&group, "group")?, video)?.into())
    }
    pub fn accept_call(&self, call: String) -> R<CallInfo> {
        Ok(self.s().accept_call(&call)?.into())
    }
    pub fn decline_call(&self, call: String) -> R<()> {
        Ok(self.s().decline_call(&call)?)
    }
    pub fn hangup_call(&self, call: String, end_for_all: bool) -> R<()> {
        Ok(self.s().hangup_call(&call, end_for_all)?)
    }
    pub fn active_call(&self) -> R<Option<CallInfo>> {
        Ok(self.s().active_call()?.map(Into::into))
    }
    pub fn dismiss_call(&self) -> R<()> {
        Ok(self.s().dismiss_call()?)
    }
    pub fn group_call(&self, group: String) -> R<Option<GroupCallBar>> {
        Ok(self.s().group_call(&unhex(&group, "group")?)?.map(Into::into))
    }
    pub fn call_tick(&self) -> R<Option<CallInfo>> {
        Ok(self.s().call_tick()?.map(Into::into))
    }
    pub fn call_connected(&self, call: String) -> R<CallInfo> {
        Ok(self.s().call_connected(&call)?.into())
    }
    pub fn call_connecting(&self, call: String, reconnecting: bool) -> R<CallInfo> {
        Ok(self.s().call_connecting(&call, reconnecting)?.into())
    }
    pub fn call_failed(&self, call: String) -> R<()> {
        Ok(self.s().call_failed(&call)?)
    }
    pub fn set_call_media(&self, call: String, mic: bool, cam: bool, screen: bool) -> R<CallInfo> {
        Ok(self.s().set_call_media(&call, mic, cam, screen)?.into())
    }
    pub fn raise_hand(&self, call: String, up: bool) -> R<CallInfo> {
        Ok(self.s().raise_hand(&call, up)?.into())
    }
    pub fn mute_participant(&self, call: String, member_id: String, on: bool) -> R<()> {
        Ok(self.s().mute_participant(&call, &member(&member_id)?, on)?)
    }
    pub fn call_signal(&self, call: String, to: String, kind: String, data: String) -> R<()> {
        Ok(self.s().call_signal(&call, &member(&to)?, &kind, &data)?)
    }
    pub fn call_emoji(&self, call: String) -> R<Vec<String>> {
        Ok(self.s().call_emoji(&call)?)
    }
    pub fn call_keys(&self, call: String) -> R<CallKeyInfo> {
        let k = self.s().call_keys(&call)?;
        Ok(CallKeyInfo {
            epoch: k.epoch,
            base_key: k.base_key.to_vec(),
            own_index: k.own_index,
            indices: k.members.iter().map(|(i, _)| *i).collect(),
            members: k.members.iter().map(|(_, m)| m.to_hex()).collect(),
        })
    }
    pub fn call_log(&self) -> R<Vec<CallLogRowInfo>> {
        Ok(self.s().call_log()?.into_iter().map(Into::into).collect())
    }
    /// `msgs`: (group hex, message id) pairs flattened as "group:id".
    pub fn delete_calls(&self, msgs: Vec<String>, for_everyone: bool) -> R<()> {
        let mut items = Vec::new();
        for m in msgs {
            let (g, id) = m.split_once(':').ok_or_else(|| TreeError::Usage { reason: "group:id".into() })?;
            items.push((unhex(g, "group")?, id.to_string()));
        }
        Ok(self.s().delete_calls(&items, for_everyone)?)
    }
    /// The relay's answer to this device's SDP offer (group calls through the relay).
    pub fn call_sfu_join(&self, call: String, offer: String) -> R<String> {
        Ok(self.s().call_sfu_join(&call, &offer)?)
    }
    pub fn set_call_recording(&self, call: String, on: bool) -> R<CallInfo> {
        Ok(self.s().set_call_recording(&call, on)?.into())
    }
    pub fn set_call_muted_new(&self, call: String, muted: bool) -> R<CallInfo> {
        Ok(self.s().set_call_muted_new(&call, muted)?.into())
    }
    pub fn create_call_link(&self, group: String) -> R<String> {
        Ok(self.s().create_call_link(&unhex(&group, "group")?)?)
    }
    pub fn join_call_link(&self, link: String) -> R<String> {
        Ok(self.s().join_call_link(&link)?)
    }
    pub fn rate_call(&self, call: String, stars: u8) -> R<()> {
        Ok(self.s().rate_call(&call, stars)?)
    }
    pub fn call_ui_setting(&self, key: String) -> R<Option<String>> {
        Ok(self.s().call_ui_setting(&key)?)
    }
    pub fn set_call_ui_setting(&self, key: String, value: Option<String>) -> R<()> {
        Ok(self.s().set_call_ui_setting(&key, value.as_deref())?)
    }
    pub fn call_ice_servers(&self) -> R<Vec<IceServerInfo>> {
        Ok(self.s().call_ice_servers()?.0.into_iter().map(|s| IceServerInfo { urls: s.urls, username: s.username, credential: s.credential }).collect())
    }
}

/// What the media engine reports.
#[derive(Debug, Clone, uniffi::Enum)]
pub enum CallMediaEvent {
    /// Send with `TreeSession::call_signal(call, peer, kind, data)`.
    Signal { peer: String, kind: String, data: String },
    Connected { peer: String },
    Disconnected { peer: String },
    Failed { peer: String, reason: String },
}

/// A decoded picture (RGBA).
#[derive(Debug, Clone, uniffi::Record)]
pub struct CallPicture {
    pub width: u32,
    pub height: u32,
    pub rgba: Vec<u8>,
}

/// The media of one call: WebRTC links to the participants, SFrame keys
/// from `call_keys`, Opus and H.264. Feed it 20 ms of microphone audio and
/// camera frames; pull mixed audio and pictures.
#[derive(uniffi::Object)]
pub struct CallEngine {
    m: tree_call::CallMedia,
}

fn engine_err(e: tree_call::Error) -> TreeError {
    TreeError::Other { reason: e.to_string() }
}

fn parse_turn(servers: &[IceServerInfo]) -> (Vec<std::net::SocketAddr>, Vec<tree_call::TurnServer>) {
    use std::net::ToSocketAddrs;
    let mut stun = Vec::new();
    let mut turn = Vec::new();
    for s in servers {
        for u in &s.urls {
            let (scheme, rest) = match u.split_once(':') {
                Some(x) => x,
                None => continue,
            };
            let host = rest.split('?').next().unwrap_or(rest);
            let host = if host.contains(':') { host.to_string() } else { format!("{host}:3478") };
            let Some(addr) = host.to_socket_addrs().ok().and_then(|mut a| a.next()) else { continue };
            match scheme {
                "stun" => stun.push(addr),
                // TURN over UDP; turns: (TLS) is for networks that block UDP.
                "turn" if !u.contains("transport=tcp") => {
                    if let (Some(user), Some(pass)) = (&s.username, &s.credential) {
                        turn.push(tree_call::TurnServer { addr, username: user.clone(), password: pass.clone() });
                    }
                }
                _ => {}
            }
        }
    }
    (stun, turn)
}

#[uniffi::export]
impl CallEngine {
    /// `p2p`: both sides allow a direct connection (else relay only).
    /// `loopback`: bind to 127.0.0.1 (tests and the desktop's self-test).
    #[uniffi::constructor]
    /// `sfu`: one link, to the group call relay (peer "sfu").
    pub fn new(keys: CallKeyInfo, video: bool, p2p: bool, ice: Vec<IceServerInfo>, loopback: bool, sfu: bool) -> R<Arc<Self>> {
        let (stun, turn) = parse_turn(&ice);
        // The relay is our server: connecting to it reveals nothing to other participants.
        let mut cfg = tree_call::LinkConfig { video, relay_only: !p2p && !sfu, stun, turn, sfu, ..Default::default() };
        if loopback {
            cfg.bind = "127.0.0.1".parse().expect("address");
            cfg.gather = Duration::from_millis(50);
        }
        Ok(Arc::new(CallEngine { m: tree_call::CallMedia::new(keys.epoch, &keys.base_key, keys.own_index, cfg).map_err(engine_err)? }))
    }
    pub fn set_keys(&self, keys: CallKeyInfo) -> R<()> {
        self.m.set_epoch(keys.epoch, &keys.base_key, keys.own_index).map_err(engine_err)
    }
    pub fn add_peer(&self, peer: String, offerer: bool) -> R<()> {
        self.m.add_peer(&peer, offerer).map_err(engine_err)
    }
    pub fn remove_peer(&self, peer: String) {
        self.m.remove_peer(&peer)
    }
    pub fn signal(&self, peer: String, kind: String, data: String) -> R<()> {
        self.m.signal(&peer, &kind, &data).map_err(engine_err)
    }
    pub fn poll(&self) -> Vec<CallMediaEvent> {
        self.m
            .poll()
            .into_iter()
            .map(|e| match e {
                tree_call::MediaEvent::Signal { peer, kind, data } => CallMediaEvent::Signal { peer, kind, data },
                tree_call::MediaEvent::Connected { peer } => CallMediaEvent::Connected { peer },
                tree_call::MediaEvent::Disconnected { peer } => CallMediaEvent::Disconnected { peer },
                tree_call::MediaEvent::Failed { peer, reason } => CallMediaEvent::Failed { peer, reason },
            })
            .collect()
    }
    /// 960 samples (20 ms, 48 kHz mono, 16-bit).
    pub fn push_audio(&self, pcm: Vec<i16>) -> R<()> {
        self.m.push_audio(&pcm).map_err(engine_err)
    }
    pub fn pull_audio(&self) -> Vec<i16> {
        self.m.pull_audio()
    }
    pub fn push_video(&self, width: u32, height: u32, rgba: Vec<u8>) -> R<()> {
        self.m.push_video(&tree_call::VideoFrame { width, height, rgba }).map_err(engine_err)
    }
    pub fn picture(&self, sender_index: u32) -> Option<CallPicture> {
        self.m.picture(sender_index).map(|f| CallPicture { width: f.width, height: f.height, rgba: f.rgba })
    }
    pub fn set_mic(&self, on: bool) {
        self.m.set_mic(on)
    }
    /// Records the call into a WAV file on this device.
    pub fn start_recording(&self, path: String) -> R<()> {
        self.m.start_recording(&path).map_err(engine_err)
    }
    pub fn stop_recording(&self) -> R<u32> {
        self.m.stop_recording().map_err(engine_err)
    }
    /// (frames decrypted, frames refused).
    pub fn stats(&self) -> Vec<u64> {
        let (a, b) = self.m.stats();
        vec![a, b]
    }
}

/// The fake camera's test picture (headless tests, no camera).
#[uniffi::export]
pub fn call_test_pattern(width: u32, height: u32, t: u32) -> CallPicture {
    let f = tree_call::codec::test_pattern(width, height, t);
    CallPicture { width: f.width, height: f.height, rgba: f.rgba }
}
