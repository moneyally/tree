//! The media of one call on one device: the microphone's frames are
//! encoded once (Opus / H.264), SFrame-encrypted once under this device's
//! key and sent over every participant's link; what arrives is decrypted
//! (the key id names the sender), decoded and mixed for the speaker.

use std::collections::{HashMap, VecDeque};
use std::sync::mpsc::{Receiver, Sender};
use std::sync::{Arc, Mutex};

use crate::codec::{open_h264, seal_h264, H264Decoder, H264Encoder, OpusDecoder, OpusEncoder, VideoFrame, FRAME};
use crate::keys::KeyRing;
use crate::link::{Link, LinkCmd, LinkConfig, LinkEvent};
use crate::Error;

/// Audio frames buffered per sender before old ones are dropped (200 ms).
const JITTER_MAX: usize = 10;

/// What the app learns from the media (signalling to send, state).
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum MediaEvent {
    /// Send `kind` ("offer", "answer", "ice") to participant `peer`.
    Signal { peer: String, kind: String, data: String },
    Connected { peer: String },
    Disconnected { peer: String },
    Failed { peer: String, reason: String },
}

struct Remote {
    link: Link,
    connected: bool,
}

struct Inner {
    keys: KeyRing,
    enc: OpusEncoder,
    venc: Option<H264Encoder>,
    /// Per sender leaf index: decoder and jitter buffer.
    dec: HashMap<u32, (OpusDecoder, VecDeque<Vec<i16>>)>,
    vdec: HashMap<u32, H264Decoder>,
    /// Newest decoded picture per sender leaf index.
    pictures: HashMap<u32, VideoFrame>,
    audio_ts: u64,
    video_ts: u64,
    frames_in: u64,
    rejected: u64,
    mic: bool,
    frames_out: u64,
    /// The newest microphone frame (for the recording).
    last_mic: Vec<i16>,
    /// A recording on this device: the file and the samples written.
    rec: Option<(std::fs::File, u32)>,
}

/// A call's media engine.
pub struct CallMedia {
    inner: Arc<Mutex<Inner>>,
    remotes: Mutex<HashMap<String, Remote>>,
    events_tx: Sender<(String, LinkEvent)>,
    events_rx: Mutex<Receiver<(String, LinkEvent)>>,
    out: Mutex<VecDeque<MediaEvent>>,
    base: LinkConfig,
}

impl CallMedia {
    /// `epoch`, `base_key`, `own_index`: from `Session::call_keys`.
    pub fn new(epoch: u64, base_key: &[u8], own_index: u32, base: LinkConfig) -> Result<Self, Error> {
        crate::init();
        let (events_tx, events_rx) = std::sync::mpsc::channel();
        Ok(CallMedia {
            inner: Arc::new(Mutex::new(Inner {
                keys: KeyRing::new(epoch, base_key, own_index)?,
                enc: OpusEncoder::new()?,
                venc: None,
                dec: HashMap::new(),
                vdec: HashMap::new(),
                pictures: HashMap::new(),
                audio_ts: 0,
                video_ts: 0,
                frames_in: 0,
                rejected: 0,
                mic: true,
                frames_out: 0,
                last_mic: Vec::new(),
                rec: None,
            })),
            remotes: Mutex::new(HashMap::new()),
            events_tx,
            events_rx: Mutex::new(events_rx),
            out: Mutex::new(VecDeque::new()),
            base,
        })
    }

    /// The chat moved to a new MLS epoch (someone joined or left).
    pub fn set_epoch(&self, epoch: u64, base_key: &[u8], own_index: u32) -> Result<(), Error> {
        self.inner.lock().unwrap().keys.set_epoch(epoch, base_key, own_index)
    }

    /// Opens a link to `peer` (`offerer`: this side sends the offer, which
    /// comes out of [`CallMedia::poll`] as a signal).
    pub fn add_peer(&self, peer: &str, offerer: bool) -> Result<(), Error> {
        let mut r = self.remotes.lock().unwrap();
        if r.contains_key(peer) {
            return Ok(());
        }
        let cfg = LinkConfig { offerer, ..self.base.clone() };
        let link = Link::start(peer.to_string(), cfg, self.events_tx.clone())?;
        r.insert(peer.to_string(), Remote { link, connected: false });
        Ok(())
    }

    pub fn remove_peer(&self, peer: &str) {
        self.remotes.lock().unwrap().remove(peer);
    }

    /// A signal from `peer` ("offer", "answer", "ice"). An offer from an
    /// unknown peer opens its link as the answering side.
    pub fn signal(&self, peer: &str, kind: &str, data: &str) -> Result<(), Error> {
        if kind == "offer" {
            self.add_peer(peer, false)?;
        }
        let r = self.remotes.lock().unwrap();
        let Some(remote) = r.get(peer) else { return Err(Error::Net("unknown participant".into())) };
        match kind {
            "offer" | "answer" => remote.link.send(LinkCmd::RemoteSdp(data.to_string())),
            "ice" => remote.link.send(LinkCmd::RemoteCandidate(data.to_string())),
            _ => return Err(Error::Sdp("unknown signal".into())),
        }
        Ok(())
    }

    /// Events for the app; also moves media from the links into the
    /// decoders. Call often (every 10-20 ms).
    pub fn poll(&self) -> Vec<MediaEvent> {
        let rx = self.events_rx.lock().unwrap();
        while let Ok((peer, e)) = rx.try_recv() {
            match e {
                LinkEvent::LocalSdp { kind, sdp } => self.out.lock().unwrap().push_back(MediaEvent::Signal { peer, kind, data: sdp }),
                LinkEvent::LocalCandidate(c) => self.out.lock().unwrap().push_back(MediaEvent::Signal { peer, kind: "ice".into(), data: c }),
                LinkEvent::Connected => {
                    if let Some(r) = self.remotes.lock().unwrap().get_mut(&peer) {
                        r.connected = true;
                    }
                    if let Some(v) = self.inner.lock().unwrap().venc.as_mut() {
                        v.force_keyframe();
                    }
                    self.out.lock().unwrap().push_back(MediaEvent::Connected { peer });
                }
                LinkEvent::Disconnected => {
                    if let Some(r) = self.remotes.lock().unwrap().get_mut(&peer) {
                        r.connected = false;
                    }
                    self.out.lock().unwrap().push_back(MediaEvent::Disconnected { peer });
                }
                LinkEvent::Failed(reason) => self.out.lock().unwrap().push_back(MediaEvent::Failed { peer, reason }),
                LinkEvent::Audio(wire) => self.on_audio(&wire),
                LinkEvent::Video(wire) => self.on_video(&peer, &wire),
                LinkEvent::KeyframeWanted => {
                    if let Some(v) = self.inner.lock().unwrap().venc.as_mut() {
                        v.force_keyframe();
                    }
                }
            }
        }
        self.out.lock().unwrap().drain(..).collect()
    }

    fn on_audio(&self, wire: &[u8]) {
        let mut g = self.inner.lock().unwrap();
        match g.keys.open(wire, b"") {
            Ok((sender, opus)) => {
                g.frames_in += 1;
                if !g.dec.contains_key(&sender) {
                    let Ok(d) = OpusDecoder::new() else { return };
                    g.dec.insert(sender, (d, VecDeque::new()));
                }
                let (d, q) = g.dec.get_mut(&sender).expect("inserted");
                if let Ok(pcm) = d.decode(Some(&opus)) {
                    q.push_back(pcm);
                    while q.len() > JITTER_MAX {
                        q.pop_front();
                    }
                }
            }
            Err(_) => g.rejected += 1,
        }
    }

    fn on_video(&self, peer: &str, wire: &[u8]) {
        let mut g = self.inner.lock().unwrap();
        let mut sender = None;
        let keys = &mut g.keys;
        let opened = open_h264(wire, |ct, hdr| {
            let (s, p) = keys.open(ct, hdr)?;
            sender = Some(s);
            Ok(p)
        });
        let (Ok(au), Some(s)) = (opened, sender) else {
            g.rejected += 1;
            if let Some(r) = self.remotes.lock().unwrap().get(peer) {
                r.link.send(LinkCmd::RequestKeyframe);
            }
            return;
        };
        if !g.vdec.contains_key(&s) {
            let Ok(d) = H264Decoder::new() else { return };
            g.vdec.insert(s, d);
        }
        if let Ok(Some(f)) = g.vdec.get_mut(&s).expect("inserted").decode(&au) {
            g.pictures.insert(s, f);
        }
    }

    /// 20 ms of microphone audio (960 samples, 48 kHz mono). Muted: nothing
    /// is sent.
    pub fn push_audio(&self, pcm: &[i16]) -> Result<(), Error> {
        let wire: Arc<[u8]> = {
            let mut g = self.inner.lock().unwrap();
            g.audio_ts += FRAME as u64;
            g.last_mic = if g.mic { pcm.to_vec() } else { Vec::new() };
            if !g.mic {
                return Ok(());
            }
            let opus = g.enc.encode(pcm)?;
            g.keys.seal(&opus, b"")?.into()
        };
        let ts = self.inner.lock().unwrap().audio_ts;
        for r in self.remotes.lock().unwrap().values().filter(|r| r.connected) {
            r.link.send(LinkCmd::Audio(wire.clone(), ts));
        }
        Ok(())
    }

    /// 20 ms of everyone's audio, mixed (silence when nobody speaks).
    pub fn pull_audio(&self) -> Vec<i16> {
        let mut g = self.inner.lock().unwrap();
        let mut mix = vec![0i32; FRAME];
        for (_, q) in g.dec.values_mut() {
            if let Some(f) = q.pop_front() {
                for (m, s) in mix.iter_mut().zip(f) {
                    *m += s as i32;
                }
            }
        }
        let out: Vec<i16> = mix.iter().map(|v| (*v).clamp(i16::MIN as i32, i16::MAX as i32) as i16).collect();
        if g.rec.is_some() {
            // The recording hears everyone, this device included.
            let own = std::mem::take(&mut g.last_mic);
            let frame: Vec<u8> = mix
                .iter()
                .enumerate()
                .flat_map(|(i, v)| ((*v + own.get(i).copied().unwrap_or(0) as i32).clamp(i16::MIN as i32, i16::MAX as i32) as i16).to_le_bytes())
                .collect();
            if let Some((f, n)) = g.rec.as_mut() {
                use std::io::Write;
                if f.write_all(&frame).is_ok() {
                    *n += FRAME as u32;
                }
            }
        }
        out
    }

    /// Starts recording the call into a WAV file on this device (48 kHz
    /// mono 16-bit). Nothing of it goes to any server.
    pub fn start_recording(&self, path: &str) -> Result<(), Error> {
        use std::io::Write;
        let mut f = std::fs::File::create(path).map_err(|e| Error::Net(e.to_string()))?;
        f.write_all(&wav_header(0)).map_err(|e| Error::Net(e.to_string()))?;
        self.inner.lock().unwrap().rec = Some((f, 0));
        Ok(())
    }

    /// Stops the recording and completes the file's header; returns its length in samples.
    pub fn stop_recording(&self) -> Result<u32, Error> {
        use std::io::{Seek, SeekFrom, Write};
        let Some((mut f, n)) = self.inner.lock().unwrap().rec.take() else { return Ok(0) };
        f.seek(SeekFrom::Start(0)).and_then(|_| f.write_all(&wav_header(n))).map_err(|e| Error::Net(e.to_string()))?;
        Ok(n)
    }

    /// One camera (or screen) frame; `ts90k` in 90 kHz ticks.
    pub fn push_video(&self, frame: &VideoFrame) -> Result<(), Error> {
        let wire: Arc<[u8]> = {
            let mut g = self.inner.lock().unwrap();
            if g.venc.is_none() {
                g.venc = Some(H264Encoder::new()?);
            }
            g.frames_out += 1;
            // Through the relay nobody can ask for a keyframe: one every 2 s
            // lets late joiners start decoding.
            if self.base.sfu && g.frames_out % 30 == 1 {
                g.venc.as_mut().expect("set").force_keyframe();
            }
            let au = g.venc.as_mut().expect("set").encode(frame)?;
            if au.is_empty() {
                return Ok(());
            }
            let keys = &mut g.keys;
            seal_h264(&au, |p, h| keys.seal(p, h))?.into()
        };
        let ts = {
            let mut g = self.inner.lock().unwrap();
            g.video_ts += 3000; // 30 fps
            g.video_ts
        };
        for r in self.remotes.lock().unwrap().values().filter(|r| r.connected) {
            r.link.send(LinkCmd::Video(wire.clone(), ts));
        }
        Ok(())
    }

    /// The newest picture from the participant with this leaf index.
    pub fn picture(&self, sender: u32) -> Option<VideoFrame> {
        self.inner.lock().unwrap().pictures.get(&sender).cloned()
    }

    pub fn set_mic(&self, on: bool) {
        self.inner.lock().unwrap().mic = on;
    }

    /// Frames decrypted and frames refused (wrong key, forged).
    pub fn stats(&self) -> (u64, u64) {
        let g = self.inner.lock().unwrap();
        (g.frames_in, g.rejected)
    }

    pub fn connected(&self, peer: &str) -> bool {
        self.remotes.lock().unwrap().get(peer).is_some_and(|r| r.connected)
    }
}

/// A RIFF/WAVE header for `samples` of 48 kHz mono 16-bit PCM.
fn wav_header(samples: u32) -> Vec<u8> {
    let data = samples * 2;
    let mut h = Vec::with_capacity(44);
    h.extend_from_slice(b"RIFF");
    h.extend_from_slice(&(36 + data).to_le_bytes());
    h.extend_from_slice(b"WAVEfmt ");
    h.extend_from_slice(&16u32.to_le_bytes());
    h.extend_from_slice(&1u16.to_le_bytes());
    h.extend_from_slice(&1u16.to_le_bytes());
    h.extend_from_slice(&48_000u32.to_le_bytes());
    h.extend_from_slice(&96_000u32.to_le_bytes());
    h.extend_from_slice(&2u16.to_le_bytes());
    h.extend_from_slice(&16u16.to_le_bytes());
    h.extend_from_slice(b"data");
    h.extend_from_slice(&data.to_le_bytes());
    h
}
