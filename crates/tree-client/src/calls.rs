//! Voice and video calls: signalling, the call state machine, media keys,
//! the emoji fingerprint, the call log and the "Calls" privacy rules
//! (docs/PROTOCOL.md 8.18).
//!
//! Signalling travels as [`Payload::Call`] inside MLS application messages
//! of the chat, through the server's mailboxes like any other message: the
//! server never sees an offer, an answer, a candidate or a key. Media goes
//! peer to peer or through a TURN relay (`tree-call`), never through the API
//! server, and is end-to-end encrypted with SFrame (RFC 9605) under keys from
//! the chat's MLS exporter ([`Session::call_keys`]).
//!
//! The behaviour follows the reference app's `VoIPService` (states, the
//! 90 / 20 / 30 s timeouts, "busy" while in another call, the discard
//! reasons that make the call messages "Missed", "Cancelled", "Declined")
//! and `CallLogActivity` (rows grouped by person and kind).

use serde::{Deserialize, Serialize};
use tree_core::MemberId;

use crate::account::PrivacyKind;
use crate::messages::{new_id, now};
use crate::payload::Payload;
use crate::{Error, Event, Session};

/// The callee rings this long (`callRingTimeout`, MessagesController.java:1592).
pub const RING_TIMEOUT: i64 = 90;
/// The callee's device should say it rings within this
/// (`callReceiveTimeout`, MessagesController.java:1591); the caller's screen
/// then says "Waiting" instead of "Ringing".
pub const RECEIVE_TIMEOUT: i64 = 20;
/// From "accepted" to connected media (`callConnectTimeout`, :1593).
pub const CONNECT_TIMEOUT: i64 = 30;
/// Participants of one group call. Media goes from every participant to
/// every other (a mesh, no media server), so the number is kept small; the
/// reference allows 100 through its own media servers
/// (`conferenceCallSizeLimit`, MessagesController.java:1736).
pub const MAX_PARTICIPANTS: usize = 8;
/// Participants of a group call through the relay (`tree-sfu`).
pub const MAX_PARTICIPANTS_SFU: usize = 1000;
/// A call link (an invite link of the chat that also opens its group call).
pub const CALL_LINK_PREFIX: &str = "tree://call/";
/// A call link works this long, for this many people (server limits).
pub const CALL_LINK_LIFETIME: i64 = 30 * 86400;
pub const CALL_LINK_USES: u32 = 10_000;
/// Largest SDP and ICE candidate accepted in signalling.
pub const MAX_SDP: usize = 16 * 1024;
pub const MAX_CANDIDATE: usize = 512;
/// Exporter label of the SFrame base key (RFC 9605 §5.2).
pub const SFRAME_LABEL: &str = "SFrame 1.0 Base Key";
/// Exporter label of the emoji fingerprint.
pub const EMOJI_LABEL: &str = "tree/call/emoji/v1";
/// SFrame cipher suite: AES_256_GCM_SHA512_128 (RFC 9605 §4.5, 0x0005);
/// its key length Nk.
pub const SFRAME_KEY_LEN: usize = 32;
/// Bits of the SFrame MLS key id (RFC 9605 §5.2): E epoch bits, S index bits.
pub const KID_EPOCH_BITS: u8 = 8;
pub const KID_INDEX_BITS: u8 = 8;

const ACTIVE: &str = "call/active";
fn conf_key(gid: &[u8]) -> String {
    format!("call/conf/{}", hex::encode(gid))
}
fn line_id(call: &str) -> String {
    format!("call-{call}")
}

/// One signalling step (the `op` of [`Payload::Call`]).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "k", rename_all = "snake_case")]
pub enum CallOp {
    /// The caller rings the chat (1:1), or starts a group call (`conf`).
    /// `p2p`: the sender's "Peer-to-Peer" rule allows a direct connection
    /// with the other side (only both together give one).
    /// `sfu`: a group call through the relay (else every participant
    /// connects to every other). `muted`: new participants join muted
    /// (`VoipGroupOnlyAdminsCanSpeak`; a channel's live stream).
    Ring {
        video: bool,
        #[serde(default)]
        conf: bool,
        #[serde(default)]
        p2p: bool,
        #[serde(default, skip_serializing_if = "std::ops::Not::not")]
        sfu: bool,
        #[serde(default, skip_serializing_if = "std::ops::Not::not")]
        muted: bool,
    },
    /// A callee device rings.
    Ringing,
    /// A callee device answered.
    Accept { #[serde(default)] p2p: bool },
    /// A callee device declined; `busy`: it is in another call. `why`:
    /// "privacy" (the callee's rule refuses this caller), "disabled" (calls
    /// are released in this chat).
    Decline { #[serde(default)] busy: bool, #[serde(default, skip_serializing_if = "Option::is_none")] why: Option<String> },
    /// Ended by the sender: `reason` "missed" (cancelled before an answer),
    /// "hangup" or "disconnect"; `dur` in seconds.
    Hangup { reason: String, #[serde(default)] dur: u32 },
    /// An SDP offer or answer (`kind`) for member `to`.
    Sdp { to: String, kind: String, sdp: String },
    /// A trickled ICE candidate for member `to` (empty: end of candidates).
    Ice { to: String, cand: String },
    /// The sender's media: microphone, camera, screen sharing, raised hand.
    /// `rec`: the sender records the call on its device (others see "being recorded").
    State {
        mic: bool,
        cam: bool,
        #[serde(default)]
        screen: bool,
        #[serde(default)]
        hand: bool,
        #[serde(default, skip_serializing_if = "std::ops::Not::not")]
        rec: bool,
    },
    /// An admin changes whether new participants join muted.
    Settings { muted: bool },
    /// Joins the group call (`video`: with camera).
    Join { video: bool, mic: bool },
    /// Leaves the group call.
    Leave,
    /// An admin ends the group call for everyone.
    End { dur: u32 },
    /// An admin mutes `member` for everyone (`on` false: allows it to speak).
    Mute { member: String, on: bool },
    /// Removes these call lines (ids) from the other side's history too
    /// ("Delete for everyone" in the call log).
    Forget { ids: Vec<String> },
}

/// Where a call stands (the reference's `VoIPService.STATE_*`).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum CallState {
    /// Ringing is being sent (STATE_REQUESTING).
    Requesting,
    /// Sent; no callee device rings yet (STATE_WAITING).
    Waiting,
    /// A callee device rings (STATE_RINGING).
    Ringing,
    /// This device rings (STATE_WAITING_INCOMING).
    Incoming,
    /// Accepted; offer, answer and keys are being exchanged (STATE_EXCHANGING_KEYS).
    ExchangingKeys,
    /// Media connecting (STATE_WAIT_INIT).
    Connecting,
    /// Media flows (STATE_ESTABLISHED).
    Established,
    /// Media was lost and is reconnecting (STATE_RECONNECTING).
    Reconnecting,
    /// Over (STATE_ENDED); `ActiveCall::reason` says how.
    Ended,
    /// The callee is in another call (STATE_BUSY).
    Busy,
    /// Could not connect, or the callee does not accept calls (STATE_FAILED).
    Failed,
}

impl CallState {
    pub fn ongoing(self) -> bool {
        !matches!(self, CallState::Ended | CallState::Busy | CallState::Failed)
    }
    pub fn as_str(self) -> &'static str {
        match self {
            CallState::Requesting => "requesting",
            CallState::Waiting => "waiting",
            CallState::Ringing => "ringing",
            CallState::Incoming => "incoming",
            CallState::ExchangingKeys => "exchanging_keys",
            CallState::Connecting => "connecting",
            CallState::Established => "established",
            CallState::Reconnecting => "reconnecting",
            CallState::Ended => "ended",
            CallState::Busy => "busy",
            CallState::Failed => "failed",
        }
    }
}

/// A participant of a group call, or the other side of a 1:1 call.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Participant {
    pub member: String,
    #[serde(default)]
    pub mic: bool,
    #[serde(default)]
    pub cam: bool,
    #[serde(default)]
    pub screen: bool,
    #[serde(default)]
    pub hand: bool,
    /// Muted for everyone by an admin (may raise a hand to ask to speak).
    #[serde(default)]
    pub muted_by_admin: bool,
    #[serde(default)]
    pub joined_at: i64,
    /// It records the call on its device.
    #[serde(default)]
    pub rec: bool,
}

/// The call this device is in (or last was in, until dismissed).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ActiveCall {
    pub id: String,
    #[serde(with = "hex_bytes")]
    pub group: Vec<u8>,
    pub outgoing: bool,
    pub video: bool,
    /// A group call.
    #[serde(default)]
    pub conf: bool,
    pub state: CallState,
    /// The member (device) that rang.
    pub caller: String,
    /// The other account of a 1:1 call.
    #[serde(default)]
    pub peer_account: Option<String>,
    /// The callee device that answered (1:1).
    #[serde(default)]
    pub peer_member: Option<String>,
    pub started_at: i64,
    #[serde(default)]
    pub connected_at: Option<i64>,
    #[serde(default)]
    pub ended_at: Option<i64>,
    /// How it ended: "missed", "busy", "declined", "hangup", "disconnect",
    /// "privacy", "disabled", "elsewhere" (another own device answered).
    #[serde(default)]
    pub reason: Option<String>,
    #[serde(default)]
    pub duration: u32,
    /// This device's microphone, camera, screen sharing, raised hand.
    pub mic: bool,
    pub cam: bool,
    #[serde(default)]
    pub screen: bool,
    #[serde(default)]
    pub hand: bool,
    #[serde(default)]
    pub muted_by_admin: bool,
    /// The other side(s).
    #[serde(default)]
    pub participants: Vec<Participant>,
    /// This side's and the other side's Peer-to-Peer rule.
    #[serde(default)]
    pub p2p_mine: bool,
    #[serde(default)]
    pub p2p_theirs: bool,
    /// Another own device answered: this one only writes the call line
    /// when the call ends.
    #[serde(default)]
    pub passive: bool,
    /// A group call through the relay.
    #[serde(default)]
    pub sfu: bool,
    /// New participants join muted (only admins speak until allowed).
    #[serde(default)]
    pub muted_new: bool,
    /// This device records the call.
    #[serde(default)]
    pub rec: bool,
}

impl ActiveCall {
    /// A direct connection is allowed: both sides' Peer-to-Peer rules say
    /// so (otherwise only relay candidates are used).
    pub fn p2p(&self) -> bool {
        self.p2p_mine && self.p2p_theirs
    }
}

mod hex_bytes {
    use serde::{Deserialize, Deserializer, Serializer};
    pub fn serialize<S: Serializer>(b: &[u8], s: S) -> Result<S::Ok, S::Error> {
        s.serialize_str(&hex::encode(b))
    }
    pub fn deserialize<'de, D: Deserializer<'de>>(d: D) -> Result<Vec<u8>, D::Error> {
        let s = String::deserialize(d)?;
        hex::decode(s).map_err(serde::de::Error::custom)
    }
}

/// A group call running in a chat, as a member who has not joined sees it
/// (the reference's group call bar).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct GroupCallInfo {
    pub id: String,
    pub by: String,
    pub started_at: i64,
    pub video: bool,
    pub participants: Vec<Participant>,
    #[serde(default)]
    pub sfu: bool,
    #[serde(default)]
    pub muted_new: bool,
}

/// A call line in the history (`kind = "call"`), as stored.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct CallLine {
    pub c: String,
    #[serde(default)]
    pub v: bool,
    #[serde(default)]
    pub conf: bool,
    /// "missed", "busy", "hangup", "disconnect" (1:1); "start", "end" (group).
    pub r: String,
    #[serde(default)]
    pub d: u32,
}

/// One call in the log.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct CallLogItem {
    pub group: Vec<u8>,
    /// The history message id (for deleting).
    pub msg: String,
    pub call: String,
    pub at: i64,
    pub duration: u32,
    pub reason: String,
}

/// A row of the call log: consecutive calls with the same person and of
/// the same kind (CallLogActivity.java:272-276).
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct CallLogRow {
    pub group: Vec<u8>,
    pub account: Option<String>,
    pub outgoing: bool,
    /// Missed or declined (the reference's TYPE_MISSED_IN / TYPE_MISSED_OUT).
    pub missed: bool,
    pub video: bool,
    /// Newest first.
    pub calls: Vec<CallLogItem>,
}

/// What the media engine needs for SFrame (RFC 9605 §5.2) in the current
/// MLS epoch.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct CallKeys {
    pub epoch: u64,
    /// `MLS-Exporter("SFrame 1.0 Base Key", call id, Nk)`.
    pub base_key: zeroize::Zeroizing<Vec<u8>>,
    pub own_index: u32,
    /// Leaf index -> member, for every member of the epoch.
    pub members: Vec<(u32, MemberId)>,
}

/// The reference's emoji list for call keys (EncryptionKeyEmojifier.java:9-39).
pub const EMOJI: [&str; 333] = include!("calls_emoji.in");

/// Four emoji of a 32-byte value, as the reference's `emojifyForCall`
/// (EncryptionKeyEmojifier.java:66-72): each of the first four 8-byte
/// big-endian words with its top bit cleared, modulo the list length.
pub fn emojify(v: &[u8; 32]) -> [&'static str; 4] {
    let mut out = [""; 4];
    for (i, o) in out.iter_mut().enumerate() {
        let mut w = [0u8; 8];
        w.copy_from_slice(&v[8 * i..8 * i + 8]);
        w[0] &= 0x7f;
        *o = EMOJI[(u64::from_be_bytes(w) % EMOJI.len() as u64) as usize];
    }
    out
}

/// What a call line says, as the reference's `MessageObject` words it
/// (MessageObject.java:5785-5823): `outgoing` from this account.
pub fn line_kind(line: &CallLine, outgoing: bool) -> &'static str {
    match (outgoing, line.r.as_str(), line.v) {
        (true, "missed", false) => "CallMessageOutgoingMissed",
        (true, "missed", true) => "CallMessageVideoOutgoingMissed",
        (true, _, false) => "CallMessageOutgoing",
        (true, _, true) => "CallMessageVideoOutgoing",
        (false, "missed", false) => "CallMessageIncomingMissed",
        (false, "missed", true) => "CallMessageVideoIncomingMissed",
        (false, "busy", false) => "CallMessageIncomingDeclined",
        (false, "busy", true) => "CallMessageVideoIncomingDeclined",
        (false, _, false) => "CallMessageIncoming",
        (false, _, true) => "CallMessageVideoIncoming",
    }
}

/// A STUN or TURN server for the media engine (`GET /v1/calls/ice`).
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct IceServer {
    pub urls: Vec<String>,
    pub username: Option<String>,
    pub credential: Option<String>,
}

fn valid_id(s: &str) -> bool {
    s.len() == 32 && s.bytes().all(|b| b.is_ascii_hexdigit())
}

impl Session {
    // ----- state -----

    /// The call this device is in, or last was in until dismissed.
    pub fn active_call(&self) -> Result<Option<ActiveCall>, Error> {
        self.app_get(ACTIVE)
    }

    fn save_call(&self, c: &ActiveCall) -> Result<(), Error> {
        self.app_put(ACTIVE, Some(c))
    }

    /// Forgets an ended call (the call screen closed).
    pub fn dismiss_call(&self) -> Result<(), Error> {
        if self.active_call()?.is_some_and(|c| c.state.ongoing()) {
            return Err(Error::Usage("the call is still going on".into()));
        }
        self.app_put::<ActiveCall>(ACTIVE, None)
    }

    fn ongoing(&self) -> Result<Option<ActiveCall>, Error> {
        Ok(self.active_call()?.filter(|c| c.state.ongoing() && !c.passive))
    }

    fn current(&self, call: &str) -> Result<ActiveCall, Error> {
        self.active_call()?.filter(|c| c.id == call).ok_or_else(|| Error::Usage("no such call".into()))
    }

    /// The other account of a 1:1 chat.
    pub(crate) fn call_peer(&mut self, gid: &[u8]) -> Result<Option<String>, Error> {
        let me = self.account_id().to_string();
        let mut others: Vec<String> = self.members(gid)?.into_iter().filter_map(|m| m.account).filter(|a| *a != me).collect();
        others.sort();
        others.dedup();
        // As the apps tell a 1:1 chat (AppModel.refresh): one other
        // account and no group name.
        let named = self.group_settings(gid).map(|s| s.name.is_some()).unwrap_or(false);
        Ok(if others.len() == 1 && !named && !self.is_channel(gid)? { others.pop() } else { None })
    }

    /// A running group call in this chat that this device has not joined.
    pub fn group_call(&self, gid: &[u8]) -> Result<Option<GroupCallInfo>, Error> {
        self.app_get(&conf_key(gid))
    }

    fn send_call(&mut self, gid: &[u8], call: &str, op: CallOp) -> Result<usize, Error> {
        self.send_payload(gid, &Payload::Call { c: call.to_string(), op })
    }

    // ----- starting, answering, ending -----

    /// Calls the other person of a 1:1 chat, or starts a group call in a
    /// group (the starter is its first participant). Refused while another
    /// call goes on ("CALL_IN_PROGRESS": the app asks to hang up first,
    /// `VoipOngoingAlert`).
    pub fn start_call(&mut self, gid: &[u8], video: bool) -> Result<ActiveCall, Error> {
        if !self.chat_feature(gid, "chat.calls")?.0 {
            return Err(Error::Feature("RELEASED".into()));
        }
        if self.ongoing()?.is_some() {
            return Err(Error::Usage("CALL_IN_PROGRESS".into()));
        }
        if self.is_self_group(gid)? {
            return Err(Error::Usage("there is nobody to call in Saved Messages".into()));
        }
        let peer = self.call_peer(gid)?;
        let conf = peer.is_none();
        if conf {
            if let Some(g) = self.group_call(gid)? {
                // One group call per chat: join the running one.
                let _ = g;
                return self.join_group_call(gid, video);
            }
        }
        let p2p_mine = match &peer {
            Some(a) => self.privacy_allows(PrivacyKind::P2p, a)?,
            None => self.group_allows(PrivacyKind::P2p, gid)?,
        };
        let me = self.member_id().to_hex();
        let id = new_id();
        let mut c = ActiveCall {
            id: id.clone(),
            group: gid.to_vec(),
            outgoing: true,
            video,
            conf,
            state: CallState::Requesting,
            caller: me.clone(),
            peer_account: peer,
            peer_member: None,
            started_at: now(),
            connected_at: None,
            ended_at: None,
            reason: None,
            duration: 0,
            mic: true,
            cam: video,
            screen: false,
            hand: false,
            muted_by_admin: false,
            participants: Vec::new(),
            p2p_mine,
            p2p_theirs: false,
            passive: false,
            sfu: false,
            muted_new: false,
            rec: false,
        };
        self.save_call(&c)?;
        // Group calls go through the relay when the server has one (any
        // size); otherwise everyone connects to everyone (at most 8). A
        // channel's call is a live stream: only admins speak at first.
        c.sfu = conf && self.call_relay_available();
        c.muted_new = conf && self.is_channel(gid)?;
        self.save_call(&c)?;
        self.send_call(gid, &id, CallOp::Ring { video, conf, p2p: p2p_mine, sfu: c.sfu, muted: c.muted_new })?;
        if conf {
            c.state = CallState::Established;
            c.connected_at = Some(now());
            self.store_line(gid, &format!("{id}-s"), &self.member_id(), &CallLine { c: id.clone(), v: video, conf: true, r: "start".into(), d: 0 })?;
        } else {
            c.state = CallState::Waiting;
        }
        self.save_call(&c)?;
        Ok(c)
    }

    /// Answers the ringing call on this device.
    pub fn accept_call(&mut self, call: &str) -> Result<ActiveCall, Error> {
        let mut c = self.current(call)?;
        if c.state != CallState::Incoming {
            return Err(Error::Usage("the call is not ringing".into()));
        }
        let peer = c.peer_account.clone();
        c.p2p_mine = match &peer {
            Some(a) => self.privacy_allows(PrivacyKind::P2p, a)?,
            None => false,
        };
        c.state = CallState::ExchangingKeys;
        c.peer_member = Some(c.caller.clone());
        c.connected_at = None;
        self.save_call(&c)?;
        let gid = c.group.clone();
        self.send_call(&gid, call, CallOp::Accept { p2p: c.p2p_mine })?;
        Ok(c)
    }

    /// Declines the ringing call (the reference sends discard reason
    /// "busy": the call line says "Declined Call").
    pub fn decline_call(&mut self, call: &str) -> Result<(), Error> {
        let mut c = self.current(call)?;
        if c.state != CallState::Incoming {
            return Err(Error::Usage("the call is not ringing".into()));
        }
        let gid = c.group.clone();
        self.send_call(&gid, call, CallOp::Decline { busy: false, why: None })?;
        self.end(&mut c, "busy", 0)
    }

    /// Hangs up: cancels a call not answered yet ("missed" for the other
    /// side), declines a ringing one, ends a running one, or leaves a group
    /// call (`end_for_all`: an admin ends it for everyone).
    pub fn hangup_call(&mut self, call: &str, end_for_all: bool) -> Result<(), Error> {
        let mut c = self.current(call)?;
        if !c.state.ongoing() {
            return Ok(());
        }
        if c.state == CallState::Incoming {
            return self.decline_call(call);
        }
        let gid = c.group.clone();
        if c.conf {
            return self.leave_group_call(&mut c, end_for_all);
        }
        let (reason, dur) = match c.connected_at {
            Some(at) => ("hangup", (now() - at).max(0) as u32),
            None if c.outgoing => ("missed", 0),
            None => ("hangup", 0),
        };
        self.send_call(&gid, call, CallOp::Hangup { reason: reason.into(), dur })?;
        self.end(&mut c, reason, dur)
    }

    /// Ends the call on this device and writes its line into the chat.
    fn end(&mut self, c: &mut ActiveCall, reason: &str, dur: u32) -> Result<(), Error> {
        c.state = match reason {
            "busy" if c.outgoing => CallState::Busy,
            "privacy" | "disabled" | "disconnect" if c.connected_at.is_none() => CallState::Failed,
            _ => CallState::Ended,
        };
        c.reason = Some(reason.into());
        c.duration = dur;
        c.ended_at = Some(now());
        self.save_call(c)?;
        if !c.conf && !matches!(reason, "privacy" | "disabled" | "elsewhere") {
            let caller = MemberId::from_hex(&c.caller).ok_or_else(|| Error::Protocol("bad caller".into()))?;
            let r = if reason == "declined" { "busy" } else { reason };
            let gid = c.group.clone();
            self.store_line(&gid, &line_id(&c.id), &caller, &CallLine { c: c.id.clone(), v: c.video, conf: false, r: r.into(), d: dur })?;
        }
        Ok(())
    }

    fn store_line(&mut self, gid: &[u8], msg: &str, sender: &MemberId, line: &CallLine) -> Result<(), Error> {
        self.store(gid, msg, sender, "call", None, Some(serde_json::to_vec(line).expect("JSON")), None)?;
        Ok(())
    }

    /// The media engine connected (or reconnected) the call.
    pub fn call_connected(&mut self, call: &str) -> Result<ActiveCall, Error> {
        let mut c = self.current(call)?;
        if c.state.ongoing() && c.state != CallState::Incoming {
            c.state = CallState::Established;
            if c.connected_at.is_none() {
                c.connected_at = Some(now());
            }
            self.save_call(&c)?;
        }
        Ok(c)
    }

    /// The media engine started connecting (`reconnecting`: it lost media).
    pub fn call_connecting(&mut self, call: &str, reconnecting: bool) -> Result<ActiveCall, Error> {
        let mut c = self.current(call)?;
        if c.state.ongoing() && c.state != CallState::Incoming {
            c.state = if reconnecting && c.connected_at.is_some() { CallState::Reconnecting } else { CallState::Connecting };
            self.save_call(&c)?;
        }
        Ok(c)
    }

    /// The media engine gave up: the call fails ("disconnect").
    pub fn call_failed(&mut self, call: &str) -> Result<(), Error> {
        let mut c = self.current(call)?;
        if !c.state.ongoing() {
            return Ok(());
        }
        let gid = c.group.clone();
        let dur = c.connected_at.map(|a| (now() - a).max(0) as u32).unwrap_or(0);
        if c.conf {
            return self.leave_group_call(&mut c, false);
        }
        self.send_call(&gid, call, CallOp::Hangup { reason: "disconnect".into(), dur })?;
        self.end(&mut c, "disconnect", dur)
    }

    /// Timeouts (the app calls this about once a second while a call is
    /// on): an unanswered call ends as missed after [`RING_TIMEOUT`], an
    /// answered one that never connects fails after [`CONNECT_TIMEOUT`].
    pub fn call_tick(&mut self) -> Result<Option<ActiveCall>, Error> {
        let Some(mut c) = self.ongoing()? else { return Ok(self.active_call()?) };
        let t = now();
        let gid = c.group.clone();
        let id = c.id.clone();
        match c.state {
            CallState::Requesting | CallState::Waiting | CallState::Ringing if t - c.started_at >= RING_TIMEOUT => {
                self.send_call(&gid, &id, CallOp::Hangup { reason: "missed".into(), dur: 0 })?;
                self.end(&mut c, "missed", 0)?;
            }
            CallState::Incoming if t - c.started_at >= RING_TIMEOUT => {
                self.end(&mut c, "missed", 0)?;
            }
            CallState::ExchangingKeys | CallState::Connecting if !c.conf && c.connected_at.is_none() && t - c.started_at >= RING_TIMEOUT + CONNECT_TIMEOUT => {
                self.send_call(&gid, &id, CallOp::Hangup { reason: "disconnect".into(), dur: 0 })?;
                self.end(&mut c, "disconnect", 0)?;
            }
            _ => {}
        }
        self.active_call()
    }

    // ----- media state and signalling -----

    /// This device's microphone, camera and screen sharing; the other
    /// side shows "X's microphone is off" (`VoipUserMicrophoneIsOff`).
    pub fn set_call_media(&mut self, call: &str, mic: bool, cam: bool, screen: bool) -> Result<ActiveCall, Error> {
        let mut c = self.current(call)?;
        if c.muted_by_admin && mic {
            return Err(Error::Feature("MUTED_BY_ADMIN".into()));
        }
        c.mic = mic;
        c.cam = cam;
        c.screen = screen;
        if mic {
            c.hand = false;
        }
        self.save_call(&c)?;
        let gid = c.group.clone();
        self.send_call(&gid, call, CallOp::State { mic, cam, screen, hand: c.hand, rec: c.rec })?;
        Ok(c)
    }

    /// Raises (or lowers) the hand in a group call (`VoipGroupCancelRaiseHand`).
    pub fn raise_hand(&mut self, call: &str, up: bool) -> Result<ActiveCall, Error> {
        let mut c = self.current(call)?;
        if !c.conf {
            return Err(Error::Usage("hands are raised in group calls".into()));
        }
        c.hand = up;
        self.save_call(&c)?;
        let gid = c.group.clone();
        self.send_call(&gid, call, CallOp::State { mic: c.mic, cam: c.cam, screen: c.screen, hand: up, rec: c.rec })?;
        Ok(c)
    }

    /// Sends an SDP offer / answer (`kind`) or, with `kind` "ice", a
    /// candidate to the participant `to`, end-to-end encrypted in the chat.
    pub fn call_signal(&mut self, call: &str, to: &MemberId, kind: &str, data: &str) -> Result<(), Error> {
        let c = self.current(call)?;
        if !c.state.ongoing() {
            return Err(Error::Usage("the call is over".into()));
        }
        let op = match kind {
            "offer" | "answer" if data.len() <= MAX_SDP => CallOp::Sdp { to: to.to_hex(), kind: kind.into(), sdp: data.into() },
            "ice" if data.len() <= MAX_CANDIDATE => CallOp::Ice { to: to.to_hex(), cand: data.into() },
            _ => return Err(Error::Usage("bad call signal".into())),
        };
        let gid = c.group.clone();
        if kind != "ice" && c.state == CallState::ExchangingKeys {
            let mut c = c;
            c.state = CallState::Connecting;
            self.save_call(&c)?;
        }
        self.send_call(&gid, call, op)?;
        Ok(())
    }

    // ----- group calls -----

    /// Joins the group call running in this chat.
    pub fn join_group_call(&mut self, gid: &[u8], video: bool) -> Result<ActiveCall, Error> {
        if self.ongoing()?.is_some() {
            return Err(Error::Usage("CALL_IN_PROGRESS".into()));
        }
        let g = self.group_call(gid)?.ok_or_else(|| Error::Usage("no group call in this chat".into()))?;
        if g.participants.len() >= if g.sfu { MAX_PARTICIPANTS_SFU } else { MAX_PARTICIPANTS } {
            return Err(Error::Usage("CALL_FULL".into()));
        }
        let mut c = ActiveCall {
            id: g.id.clone(),
            group: gid.to_vec(),
            outgoing: false,
            video,
            conf: true,
            state: CallState::Connecting,
            caller: g.by.clone(),
            peer_account: None,
            peer_member: None,
            started_at: g.started_at,
            connected_at: Some(now()),
            ended_at: None,
            reason: None,
            duration: 0,
            mic: false,
            cam: video,
            screen: false,
            hand: false,
            muted_by_admin: false,
            participants: g.participants.clone(),
            p2p_mine: self.group_allows(PrivacyKind::P2p, gid)?,
            p2p_theirs: false,
            passive: false,
            sfu: false,
            muted_new: false,
            rec: false,
        };
        c.sfu = g.sfu;
        c.muted_new = g.muted_new;
        // "New participants are muted": only admins may speak at once.
        let me = self.member_id();
        c.muted_by_admin = g.muted_new && !self.group(gid)?.is_admin(&me);
        self.save_call(&c)?;
        self.send_call(gid, &g.id, CallOp::Join { video, mic: false })?;
        Ok(c)
    }

    fn leave_group_call(&mut self, c: &mut ActiveCall, end_for_all: bool) -> Result<(), Error> {
        let gid = c.group.clone();
        let me = self.member_id();
        let admin = self.group(&gid)?.is_admin(&me) || c.caller == me.to_hex();
        let dur = (now() - c.started_at).max(0) as u32;
        let last = c.participants.is_empty();
        if (end_for_all && admin) || last {
            self.send_call(&gid, &c.id.clone(), CallOp::End { dur })?;
            self.store_line(&gid, &format!("{}-e", c.id), &me, &CallLine { c: c.id.clone(), v: c.video, conf: true, r: "end".into(), d: dur })?;
            self.app_put::<GroupCallInfo>(&conf_key(&gid), None)?;
        } else {
            if end_for_all {
                return Err(Error::Feature("NOT_ADMIN".into()));
            }
            self.send_call(&gid, &c.id.clone(), CallOp::Leave)?;
            self.app_put(&conf_key(&gid), Some(&GroupCallInfo { id: c.id.clone(), by: c.caller.clone(), started_at: c.started_at, video: c.video, participants: c.participants.clone(), sfu: c.sfu, muted_new: c.muted_new }))?;
        }
        c.state = CallState::Ended;
        c.reason = Some("hangup".into());
        c.ended_at = Some(now());
        self.save_call(c)
    }

    /// An admin mutes a participant for everyone (or lets it speak again).
    pub fn mute_participant(&mut self, call: &str, member: &MemberId, on: bool) -> Result<(), Error> {
        let c = self.current(call)?;
        if !c.conf {
            return Err(Error::Usage("not a group call".into()));
        }
        let me = self.member_id();
        if !self.group(&c.group)?.is_admin(&me) {
            return Err(Error::Feature("NOT_ADMIN".into()));
        }
        let gid = c.group.clone();
        let mut c = c;
        if let Some(p) = c.participants.iter_mut().find(|p| p.member == member.to_hex()) {
            p.muted_by_admin = on;
            if on {
                p.mic = false;
            }
        }
        self.save_call(&c)?;
        self.send_call(&gid, call, CallOp::Mute { member: member.to_hex(), on })?;
        Ok(())
    }

    /// The STUN / TURN servers the server names, with relay credentials
    /// that work for the TTL it gives (docs/PROTOCOL.md 8.18).
    pub fn call_ice_servers(&self) -> Result<(Vec<IceServer>, u64), Error> {
        let r = self.api.request(&self.creds.key, &self.creds.device_id, reqwest::Method::GET, "/v1/calls/ice", None)?;
        if !r.status.is_success() {
            return Err(Error::Server { status: r.status.as_u16(), code: r.code().to_string() });
        }
        let list = r.body["servers"].as_array().cloned().unwrap_or_default();
        let servers = list
            .iter()
            .map(|v| IceServer {
                urls: v["urls"].as_array().map(|a| a.iter().filter_map(|u| u.as_str().map(String::from)).collect()).unwrap_or_default(),
                username: v["username"].as_str().map(String::from),
                credential: v["credential"].as_str().map(String::from),
            })
            .filter(|s| !s.urls.is_empty())
            .collect();
        Ok((servers, r.body["ttl"].as_u64().unwrap_or(0)))
    }

    /// Whether the server names a group call relay (`tree-sfu`).
    pub fn call_relay_available(&self) -> bool {
        self.api
            .request(&self.creds.key, &self.creds.device_id, reqwest::Method::GET, "/v1/calls/ice", None)
            .ok()
            .filter(|r| r.status.is_success())
            .is_some_and(|r| r.body["sfu"].as_bool() == Some(true))
    }

    /// The relay room of a call: a hash of its id (the relay never learns
    /// the chat or the id itself).
    pub fn call_room(call: &str) -> String {
        use sha2::Digest;
        hex::encode(&sha2::Sha256::new().chain_update(b"tree/sfu-room/v1").chain_update(call.as_bytes()).finalize()[..16])
    }

    /// Joins the relay for a group call: a token from the server, then the
    /// SDP offer to the relay itself; returns the relay's answer.
    pub fn call_sfu_join(&self, call: &str, offer: &str) -> Result<String, Error> {
        let c = self.current(call)?;
        if !c.sfu {
            return Err(Error::Usage("this call does not use the relay".into()));
        }
        let room = Self::call_room(call);
        let r = self.api.request(&self.creds.key, &self.creds.device_id, reqwest::Method::POST, "/v1/calls/sfu", Some(&serde_json::json!({ "room": room })))?;
        if !r.status.is_success() {
            return Err(Error::Server { status: r.status.as_u16(), code: r.code().to_string() });
        }
        let url = r.body["url"].as_str().ok_or_else(|| Error::Protocol("no relay url".into()))?.trim_end_matches('/').to_string();
        let token = r.body["token"].as_str().ok_or_else(|| Error::Protocol("no relay token".into()))?;
        let resp = reqwest::blocking::Client::builder()
            .timeout(std::time::Duration::from_secs(15))
            .build()
            .map_err(|e| Error::Network(e.to_string()))?
            .post(format!("{url}/join"))
            .json(&serde_json::json!({ "room": room, "token": token, "offer": offer }))
            .send()
            .map_err(|e| Error::Network(e.to_string()))?;
        if !resp.status().is_success() {
            return Err(Error::Server { status: resp.status().as_u16(), code: resp.text().unwrap_or_default() });
        }
        let v: serde_json::Value = resp.json().map_err(|e| Error::Network(e.to_string()))?;
        v["answer"].as_str().map(String::from).ok_or_else(|| Error::Protocol("no answer from the relay".into()))
    }

    /// Records the call on this device (`VoipGroupRecordCall`); the others
    /// see "being recorded" (`VoipGroupRecording`). The recording itself is
    /// the app's (a file on this device); the server never has it.
    pub fn set_call_recording(&mut self, call: &str, on: bool) -> Result<ActiveCall, Error> {
        let mut c = self.current(call)?;
        c.rec = on;
        self.save_call(&c)?;
        let gid = c.group.clone();
        self.send_call(&gid, call, CallOp::State { mic: c.mic, cam: c.cam, screen: c.screen, hand: c.hand, rec: on })?;
        Ok(c)
    }

    /// An admin: new participants join muted (`VoipGroupOnlyAdminsCanSpeak`)
    /// or may speak (`VoipGroupAllCanSpeak`).
    pub fn set_call_muted_new(&mut self, call: &str, muted: bool) -> Result<ActiveCall, Error> {
        let mut c = self.current(call)?;
        let me = self.member_id();
        if !c.conf || !self.group(&c.group)?.is_admin(&me) {
            return Err(Error::Feature("NOT_ADMIN".into()));
        }
        c.muted_new = muted;
        self.save_call(&c)?;
        let gid = c.group.clone();
        self.send_call(&gid, call, CallOp::Settings { muted })?;
        Ok(c)
    }

    /// A call link: an invite link of the group (`invites.rs`) that also
    /// opens its group call (`GroupCallCreatedLinkTitle`). Joining the call
    /// means joining the chat's MLS group, so the call stays end-to-end.
    pub fn create_call_link(&mut self, gid: &[u8]) -> Result<String, Error> {
        let link = self.create_named_invite_link(gid, CALL_LINK_LIFETIME, CALL_LINK_USES, Some("call"))?;
        Ok(link.replacen("tree://join/", CALL_LINK_PREFIX, 1))
    }

    /// Uses a call link: asks to join the chat (its admin's device adds
    /// this one); the app then joins the running call when the chat arrives.
    pub fn join_call_link(&mut self, link: &str) -> Result<String, Error> {
        let t = link.trim().strip_prefix(CALL_LINK_PREFIX).ok_or_else(|| Error::Usage("not a call link".into()))?;
        self.join_invite_link(&format!("tree://join/{t}"))
    }

    /// The call rating (`VoIPFeedbackActivity`, 1-5 stars). The reference
    /// sends it to its servers; here it stays on this device.
    pub fn rate_call(&self, call: &str, stars: u8) -> Result<(), Error> {
        if !(1..=5).contains(&stars) {
            return Err(Error::Usage("1 to 5 stars".into()));
        }
        self.app_put(&format!("call/rating/{call}"), Some(&stars))
    }

    pub fn call_rating(&self, call: &str) -> Result<Option<u8>, Error> {
        self.app_get(&format!("call/rating/{call}"))
    }

    /// A small setting of the call screens (the Calls tab shown, the hint
    /// seen), kept on this device.
    pub fn call_ui_setting(&self, key: &str) -> Result<Option<String>, Error> {
        self.app_get(&format!("call/ui/{key}"))
    }

    pub fn set_call_ui_setting(&self, key: &str, value: Option<&str>) -> Result<(), Error> {
        self.app_put(&format!("call/ui/{key}"), value.map(|v| v.to_string()).as_ref())
    }

    // ----- keys -----

    /// SFrame keys of the call in the current epoch (RFC 9605 §5.2):
    /// `MLS-Exporter("SFrame 1.0 Base Key", call id, 32)`, this device's
    /// leaf index (its sender id in the key id) and every member's. The
    /// call id as exporter context keeps two calls of one epoch apart (each
    /// restarts its frame counters).
    pub fn call_keys(&mut self, call: &str) -> Result<CallKeys, Error> {
        let c = self.current(call)?;
        let ctx = hex::decode(&c.id).map_err(|_| Error::Protocol("bad call id".into()))?;
        let gid = c.group.clone();
        let base_key = self.with(&gid, |g, me| g.export_secret(me, SFRAME_LABEL, &ctx, SFRAME_KEY_LEN))?;
        let g = self.group(&gid)?;
        Ok(CallKeys { epoch: g.epoch(), base_key, own_index: g.own_leaf_index(), members: g.leaf_indices() })
    }

    /// The four emoji of the call's key (VoIPFragment "Encryption key of
    /// this call"): the same on every participant's screen in one epoch;
    /// they change when someone joins or leaves the chat
    /// (`ConferenceEncryptedInfo`).
    pub fn call_emoji(&mut self, call: &str) -> Result<Vec<String>, Error> {
        let c = self.current(call)?;
        let ctx = hex::decode(&c.id).map_err(|_| Error::Protocol("bad call id".into()))?;
        let gid = c.group.clone();
        let v = self.with(&gid, |g, me| g.export_secret(me, EMOJI_LABEL, &ctx, 32))?;
        let mut a = [0u8; 32];
        a.copy_from_slice(&v);
        Ok(emojify(&a).iter().map(|s| s.to_string()).collect())
    }

    // ----- call log -----

    /// The call log (`CallLogActivity`): 1:1 call lines of every chat,
    /// newest first, consecutive calls with the same person and of the same
    /// kind in one row.
    pub fn call_log(&mut self) -> Result<Vec<CallLogRow>, Error> {
        let lines = self.client.messages_of_kind("call", 1000)?;
        let mut rows: Vec<CallLogRow> = Vec::new();
        for m in lines {
            let Some(line) = m.data.as_deref().and_then(|d| serde_json::from_slice::<CallLine>(d).ok()) else { continue };
            if line.conf {
                continue;
            }
            let Some(sender) = MemberId::from_hex(&m.sender) else { continue };
            let outgoing = self.is_own_device(&sender)?;
            let missed = matches!(line.r.as_str(), "missed" | "busy");
            let account = self.call_peer(&m.group_id).ok().flatten();
            let item = CallLogItem { group: m.group_id.clone(), msg: m.id.clone(), call: line.c.clone(), at: m.received_at, duration: line.d, reason: line.r.clone() };
            if let Some(last) = rows.last_mut() {
                if last.group == m.group_id && last.outgoing == outgoing && last.missed == missed {
                    last.calls.push(item);
                    continue;
                }
            }
            rows.push(CallLogRow { group: m.group_id.clone(), account, outgoing, missed, video: line.v, calls: vec![item] });
        }
        Ok(rows)
    }

    /// Deletes call lines (`Delete`, `DeleteAllCalls`); `for_everyone`:
    /// also from the other side's history (`DeleteCallsForEveryone`).
    pub fn delete_calls(&mut self, items: &[(Vec<u8>, String)], for_everyone: bool) -> Result<(), Error> {
        let mut by_group: std::collections::BTreeMap<Vec<u8>, Vec<String>> = Default::default();
        for (g, id) in items {
            let _ = self.client.remove_message(g, id)?;
            by_group.entry(g.clone()).or_default().push(id.clone());
        }
        if for_everyone {
            for (g, ids) in by_group {
                self.send_call(&g, &"0".repeat(32), CallOp::Forget { ids })?;
            }
        }
        Ok(())
    }

    // ----- receiving -----

    pub(crate) fn on_call(&mut self, gid: &[u8], from: MemberId, call: String, op: CallOp, events: &mut Vec<Event>) -> Result<(), Error> {
        if !valid_id(&call) {
            events.push(Event::Dropped { reason: "malformed call id".into() });
            return Ok(());
        }
        let own = self.is_own_device(&from)?;
        let active = self.active_call()?;
        let mine = active.clone().filter(|c| c.id == call && c.group == gid);
        let changed = |events: &mut Vec<Event>| events.push(Event::CallChanged { group: gid.to_vec(), call: call.clone() });
        match op {
            CallOp::Ring { video, conf, p2p, sfu, muted } => {
                if conf {
                    return self.on_group_ring(gid, from, call, video, sfu, muted, events);
                }
                if own {
                    return Ok(());
                }
                let peer = self.vouched_account(gid, &from)?;
                if self.blocked_sender(gid, &from)? || !self.privacy_allows_member(PrivacyKind::Calls, gid, &from)? {
                    self.send_call(gid, &call, CallOp::Decline { busy: false, why: Some("privacy".into()) })?;
                    return Ok(());
                }
                if !self.chat_feature(gid, "chat.calls")?.0 {
                    self.send_call(gid, &call, CallOp::Decline { busy: false, why: Some("disabled".into()) })?;
                    return Ok(());
                }
                if self.ongoing()?.is_some_and(|c| c.id != call) {
                    // Busy: the call line says "Declined Call" here (reason busy).
                    self.send_call(gid, &call, CallOp::Decline { busy: true, why: None })?;
                    self.store_line(gid, &line_id(&call), &from, &CallLine { c: call.clone(), v: video, conf: false, r: "busy".into(), d: 0 })?;
                    return Ok(());
                }
                if mine.is_some() {
                    return Ok(());
                }
                let c = ActiveCall {
                    id: call.clone(),
                    group: gid.to_vec(),
                    outgoing: false,
                    video,
                    conf: false,
                    state: CallState::Incoming,
                    caller: from.to_hex(),
                    peer_account: peer.or(self.call_peer(gid)?),
                    peer_member: Some(from.to_hex()),
                    started_at: now(),
                    connected_at: None,
                    ended_at: None,
                    reason: None,
                    duration: 0,
                    mic: true,
                    cam: video,
                    screen: false,
                    hand: false,
                    muted_by_admin: false,
                    participants: vec![Participant { member: from.to_hex(), mic: true, cam: video, screen: false, hand: false, muted_by_admin: false, joined_at: now(), rec: false }],
                    p2p_mine: false,
                    p2p_theirs: p2p,
                    passive: false,
            sfu: false,
            muted_new: false,
            rec: false,
                };
                self.save_call(&c)?;
                self.send_call(gid, &call, CallOp::Ringing)?;
                events.push(Event::CallIncoming { group: gid.to_vec(), call, from, video });
            }
            CallOp::Ringing => {
                if let Some(mut c) = mine.filter(|c| c.outgoing && matches!(c.state, CallState::Requesting | CallState::Waiting)) {
                    c.state = CallState::Ringing;
                    self.save_call(&c)?;
                    changed(events);
                }
            }
            CallOp::Accept { p2p } => {
                let Some(mut c) = mine else { return Ok(()) };
                if own && !c.outgoing && c.state == CallState::Incoming {
                    // Answered on another device of this account.
                    c.passive = true;
                    c.state = CallState::Ended;
                    c.reason = Some("elsewhere".into());
                    self.save_call(&c)?;
                    changed(events);
                } else if c.outgoing && matches!(c.state, CallState::Requesting | CallState::Waiting | CallState::Ringing) && !own {
                    c.state = CallState::ExchangingKeys;
                    c.peer_member = Some(from.to_hex());
                    c.p2p_theirs = p2p;
                    c.participants = vec![Participant { member: from.to_hex(), mic: true, cam: c.video, screen: false, hand: false, muted_by_admin: false, joined_at: now(), rec: false }];
                    self.save_call(&c)?;
                    events.push(Event::CallAccepted { group: gid.to_vec(), call, by: from });
                } else if c.outgoing && !own {
                    // A second callee device answered too late: tell it.
                    self.send_call(gid, &call, CallOp::Hangup { reason: "elsewhere".into(), dur: 0 })?;
                }
            }
            CallOp::Decline { busy, why } => {
                let Some(mut c) = mine else { return Ok(()) };
                if own && !c.outgoing && c.state == CallState::Incoming {
                    // Declined on another device of this account.
                    c.passive = true;
                    let caller = MemberId::from_hex(&c.caller).ok_or_else(|| Error::Protocol("bad caller".into()))?;
                    self.store_line(gid, &line_id(&call), &caller, &CallLine { c: call.clone(), v: c.video, conf: false, r: "busy".into(), d: 0 })?;
                    c.state = CallState::Ended;
                    c.reason = Some("elsewhere".into());
                    self.save_call(&c)?;
                    changed(events);
                } else if c.outgoing && c.state.ongoing() && c.connected_at.is_none() && !own {
                    let reason = match why.as_deref() {
                        Some("privacy") => "privacy",
                        Some("disabled") => "disabled",
                        _ => "busy",
                    };
                    let _ = busy;
                    self.end(&mut c, reason, 0)?;
                    changed(events);
                }
            }
            CallOp::Hangup { reason, dur } => {
                let Some(mut c) = mine else { return Ok(()) };
                let from_peer = c.peer_member.as_deref() == Some(&from.to_hex()) || c.caller == from.to_hex();
                if c.passive {
                    // Another own device had the call: write its line now.
                    if !own && reason != "elsewhere" {
                        let caller = MemberId::from_hex(&c.caller).ok_or_else(|| Error::Protocol("bad caller".into()))?;
                        let r = if reason == "missed" { "missed" } else { "hangup" };
                        self.store_line(gid, &line_id(&call), &caller, &CallLine { c: call.clone(), v: c.video, conf: false, r: r.into(), d: dur.min(86400) })?;
                        c.passive = false;
                        self.save_call(&c)?;
                    }
                    return Ok(());
                }
                if !c.state.ongoing() || !from_peer || own {
                    return Ok(());
                }
                if reason == "elsewhere" {
                    c.state = CallState::Ended;
                    c.reason = Some("elsewhere".into());
                    self.save_call(&c)?;
                } else {
                    let r = match reason.as_str() {
                        "missed" => "missed",
                        "disconnect" => "disconnect",
                        _ => "hangup",
                    };
                    let d = c.connected_at.map(|a| (now() - a).max(0) as u32).unwrap_or(0).max(dur.min(86400));
                    let d = if c.connected_at.is_some() { d } else { 0 };
                    self.end(&mut c, r, d)?;
                }
                changed(events);
            }
            CallOp::Sdp { to, kind, sdp } => {
                let Some(c) = mine else { return Ok(()) };
                if to != self.member_id().to_hex() || !c.state.ongoing() || sdp.len() > MAX_SDP || !matches!(kind.as_str(), "offer" | "answer") {
                    return Ok(());
                }
                if !c.conf && c.peer_member.as_deref() != Some(&from.to_hex()) {
                    return Ok(());
                }
                if c.state == CallState::ExchangingKeys {
                    let mut c = c;
                    c.state = CallState::Connecting;
                    self.save_call(&c)?;
                }
                events.push(Event::CallSignal { group: gid.to_vec(), call, from, kind, data: sdp });
            }
            CallOp::Ice { to, cand } => {
                let Some(c) = mine else { return Ok(()) };
                if to != self.member_id().to_hex() || !c.state.ongoing() || cand.len() > MAX_CANDIDATE {
                    return Ok(());
                }
                events.push(Event::CallSignal { group: gid.to_vec(), call, from, kind: "ice".into(), data: cand });
            }
            CallOp::State { mic, cam, screen, hand, rec } => {
                let m = from.to_hex();
                let upd = |ps: &mut Vec<Participant>| {
                    match ps.iter_mut().find(|p| p.member == m) {
                        Some(p) => {
                            p.mic = mic && !p.muted_by_admin;
                            p.cam = cam;
                            p.screen = screen;
                            p.hand = hand;
                            p.rec = rec;
                        }
                        None => ps.push(Participant { member: m.clone(), mic, cam, screen, hand, muted_by_admin: false, joined_at: now(), rec }),
                    }
                };
                if let Some(mut c) = mine {
                    if own && !c.conf {
                        return Ok(());
                    }
                    let known = c.participants.iter().any(|p| p.member == m);
                    upd(&mut c.participants);
                    self.save_call(&c)?;
                    if c.conf && !known {
                        // A participant this device had not heard of: connect to it.
                        events.push(Event::CallParticipant { group: gid.to_vec(), call: call.clone(), member: from, joined: true });
                    }
                    changed(events);
                } else if let Some(mut g) = self.group_call(gid)?.filter(|g| g.id == call) {
                    upd(&mut g.participants);
                    self.app_put(&conf_key(gid), Some(&g))?;
                    changed(events);
                }
            }
            CallOp::Join { video, mic } => {
                let p = Participant { member: from.to_hex(), mic, cam: video, screen: false, hand: false, muted_by_admin: false, joined_at: now(), rec: false };
                if let Some(mut c) = mine.filter(|c| c.conf && c.state.ongoing()) {
                    if !c.participants.iter().any(|x| x.member == p.member) {
                        c.participants.push(p.clone());
                    }
                    self.save_call(&c)?;
                    // Tell the newcomer about this device; it sends the offer.
                    self.send_call(gid, &call, CallOp::State { mic: c.mic, cam: c.cam, screen: c.screen, hand: c.hand, rec: c.rec })?;
                    events.push(Event::CallParticipant { group: gid.to_vec(), call: call.clone(), member: from, joined: true });
                } else {
                    let mut g = self.group_call(gid)?.filter(|g| g.id == call).unwrap_or(GroupCallInfo { id: call.clone(), by: from.to_hex(), started_at: now(), video, participants: Vec::new(), sfu: false, muted_new: false });
                    if !g.participants.iter().any(|x| x.member == p.member) {
                        g.participants.push(p);
                    }
                    self.app_put(&conf_key(gid), Some(&g))?;
                }
                changed(events);
            }
            CallOp::Leave => {
                let m = from.to_hex();
                if let Some(mut c) = mine {
                    c.participants.retain(|p| p.member != m);
                    self.save_call(&c)?;
                    events.push(Event::CallParticipant { group: gid.to_vec(), call: call.clone(), member: from, joined: false });
                }
                if let Some(mut g) = self.group_call(gid)?.filter(|g| g.id == call) {
                    g.participants.retain(|p| p.member != m);
                    self.app_put(&conf_key(gid), Some(&g))?;
                }
                changed(events);
            }
            CallOp::End { dur } => {
                let allowed = self.group(gid)?.is_admin(&from) || active.as_ref().is_some_and(|c| c.caller == from.to_hex()) || self.group_call(gid)?.is_some_and(|g| g.by == from.to_hex());
                let running = mine.is_some() || self.group_call(gid)?.is_some_and(|g| g.id == call);
                if !running {
                    return Ok(());
                }
                let last = mine.as_ref().is_some_and(|c| c.participants.iter().all(|p| p.member == from.to_hex()));
                if !allowed && !last {
                    events.push(Event::Dropped { reason: "a group call ended by a non-admin".into() });
                    return Ok(());
                }
                self.app_put::<GroupCallInfo>(&conf_key(gid), None)?;
                self.store_line(gid, &format!("{call}-e"), &from, &CallLine { c: call.clone(), v: false, conf: true, r: "end".into(), d: dur.min(7 * 86400) })?;
                if let Some(mut c) = mine.filter(|c| c.state.ongoing()) {
                    c.state = CallState::Ended;
                    c.reason = Some("hangup".into());
                    c.ended_at = Some(now());
                    self.save_call(&c)?;
                }
                changed(events);
            }
            CallOp::Settings { muted } => {
                if !self.group(gid)?.is_admin(&from) {
                    events.push(Event::Dropped { reason: "call settings from a non-admin".into() });
                    return Ok(());
                }
                if let Some(mut c) = mine {
                    c.muted_new = muted;
                    self.save_call(&c)?;
                }
                if let Some(mut g) = self.group_call(gid)?.filter(|g| g.id == call) {
                    g.muted_new = muted;
                    self.app_put(&conf_key(gid), Some(&g))?;
                }
                changed(events);
            }
            CallOp::Mute { member, on } => {
                if !self.group(gid)?.is_admin(&from) {
                    events.push(Event::Dropped { reason: "mute from a non-admin".into() });
                    return Ok(());
                }
                if let Some(mut c) = mine {
                    if member == self.member_id().to_hex() {
                        c.muted_by_admin = on;
                        if on {
                            c.mic = false;
                        }
                    }
                    if let Some(p) = c.participants.iter_mut().find(|p| p.member == member) {
                        p.muted_by_admin = on;
                        if on {
                            p.mic = false;
                        }
                    }
                    self.save_call(&c)?;
                    changed(events);
                }
            }
            CallOp::Forget { ids } => {
                // Only call lines of this chat, at most a page of them.
                for id in ids.iter().take(500) {
                    let ours = self.client.messages(gid, 1000, None)?.into_iter().any(|m| &m.id == id && m.kind == "call");
                    if ours {
                        let _ = self.client.remove_message(gid, id)?;
                    }
                }
                events.push(Event::CallLogChanged);
            }
        }
        Ok(())
    }

    #[allow(clippy::too_many_arguments)]
    fn on_group_ring(&mut self, gid: &[u8], from: MemberId, call: String, video: bool, sfu: bool, muted: bool, events: &mut Vec<Event>) -> Result<(), Error> {
        if self.group_call(gid)?.is_some_and(|g| g.id != call) {
            // One group call per chat; a second start is ignored.
            return Ok(());
        }
        let g = GroupCallInfo {
            id: call.clone(),
            by: from.to_hex(),
            started_at: now(),
            video,
            sfu,
            muted_new: muted,
            participants: vec![Participant { member: from.to_hex(), mic: true, cam: video, screen: false, hand: false, muted_by_admin: false, joined_at: now(), rec: false }],
        };
        self.app_put(&conf_key(gid), Some(&g))?;
        self.store_line(gid, &format!("{call}-s"), &from, &CallLine { c: call.clone(), v: video, conf: true, r: "start".into(), d: 0 })?;
        events.push(Event::GroupCallStarted { group: gid.to_vec(), call, by: from });
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn emoji_follow_the_reference_mapping() {
        // emojifyForCall: word & 0x7fff.. % 333.
        let mut v = [0u8; 32];
        v[7] = 1; // word 0 = 1
        v[15] = 3; // word 1 = 3
        v[16] = 0xff; // word 2: top bit cleared
        v[23] = 5;
        let e = emojify(&v);
        assert_eq!(e[0], EMOJI[1]);
        assert_eq!(e[1], EMOJI[3]);
        let w2 = (0x7fu64 << 56 | 5) % 333;
        assert_eq!(e[2], EMOJI[w2 as usize]);
        assert_eq!(e[3], EMOJI[0]);
        assert_eq!(EMOJI.len(), 333);
        assert_eq!(EMOJI[0], "\u{1f609}");
        assert_eq!(EMOJI[332], "\u{1f537}");
        // Literal (unescaped) entries of the reference list survive too.
        assert_eq!(EMOJI[43], "\u{270c}");
        assert!(EMOJI.iter().all(|e| !e.chars().any(|c| (c as u32) < 0x80 && !c.is_ascii_digit())));
    }

    #[test]
    fn line_words_match_the_reference() {
        let l = |r: &str, v| CallLine { c: String::new(), v, conf: false, r: r.into(), d: 0 };
        assert_eq!(line_kind(&l("missed", false), true), "CallMessageOutgoingMissed");
        assert_eq!(line_kind(&l("busy", false), true), "CallMessageOutgoing");
        assert_eq!(line_kind(&l("missed", false), false), "CallMessageIncomingMissed");
        assert_eq!(line_kind(&l("busy", true), false), "CallMessageVideoIncomingDeclined");
        assert_eq!(line_kind(&l("hangup", false), false), "CallMessageIncoming");
    }

    #[test]
    fn signalling_round_trips() {
        let p = Payload::Call { c: "ab".repeat(16), op: CallOp::Sdp { to: "00".into(), kind: "offer".into(), sdp: "v=0".into() } };
        assert_eq!(Payload::decode(&p.encode()), Some(p));
        let p = Payload::Call { c: "ab".repeat(16), op: CallOp::Ring { video: true, conf: false, p2p: true, sfu: false, muted: false } };
        assert_eq!(Payload::decode(&p.encode()), Some(p));
    }
}
