//! Codecs: Opus (libopus) for voice, H.264 (Cisco OpenH264) for video, and
//! how an SFrame-encrypted H.264 frame stays packetizable.
//!
//! Audio: 48 kHz mono, 20 ms frames (960 samples), as WebRTC sends Opus.
//!
//! Video: SFrame encrypts each NAL unit's payload; the one-byte NAL header
//! stays readable (authenticated as SFrame metadata) so the RTP packetizer
//! (RFC 6184) can still split and mark frames, and the ciphertext gets
//! emulation-prevention bytes (H.264 §7.4.1) so it never looks like a start
//! code. The receiver removes them and decrypts. This is the usual way of
//! carrying end-to-end encrypted H.264 over standard RTP.

use std::ptr::NonNull;

use audiopus_sys as opus;
use openh264::decoder::Decoder;
use openh264::encoder::{Encoder, EncoderConfig};
use openh264::formats::{RgbaSliceU8, YUVBuffer, YUVSource};
use openh264::OpenH264API;

use crate::Error;

pub const SAMPLE_RATE: i32 = 48_000;
pub const FRAME: usize = 960;

pub struct OpusEncoder(NonNull<opus::OpusEncoder>);
pub struct OpusDecoder(NonNull<opus::OpusDecoder>);
// libopus states are plain memory used by one thread at a time.
unsafe impl Send for OpusEncoder {}
unsafe impl Send for OpusDecoder {}

impl OpusEncoder {
    pub fn new() -> Result<Self, Error> {
        let mut err = 0;
        let p = unsafe { opus::opus_encoder_create(SAMPLE_RATE, 1, opus::OPUS_APPLICATION_VOIP as i32, &mut err) };
        NonNull::new(p).filter(|_| err == opus::OPUS_OK as i32).map(OpusEncoder).ok_or(Error::Codec("opus encoder"))
    }
    /// Encodes 20 ms of 16-bit PCM.
    pub fn encode(&mut self, pcm: &[i16]) -> Result<Vec<u8>, Error> {
        if pcm.len() != FRAME {
            return Err(Error::Codec("20 ms frames only"));
        }
        let mut out = vec![0u8; 1500];
        let n = unsafe { opus::opus_encode(self.0.as_ptr(), pcm.as_ptr(), FRAME as i32, out.as_mut_ptr(), out.len() as i32) };
        if n < 0 {
            return Err(Error::Codec("opus encode"));
        }
        out.truncate(n as usize);
        Ok(out)
    }
}

impl Drop for OpusEncoder {
    fn drop(&mut self) {
        unsafe { opus::opus_encoder_destroy(self.0.as_ptr()) }
    }
}

impl OpusDecoder {
    pub fn new() -> Result<Self, Error> {
        let mut err = 0;
        let p = unsafe { opus::opus_decoder_create(SAMPLE_RATE, 1, &mut err) };
        NonNull::new(p).filter(|_| err == opus::OPUS_OK as i32).map(OpusDecoder).ok_or(Error::Codec("opus decoder"))
    }
    /// Decodes one packet (`None`: a lost one, concealed).
    pub fn decode(&mut self, packet: Option<&[u8]>) -> Result<Vec<i16>, Error> {
        let mut out = vec![0i16; FRAME * 6];
        // A lost packet is concealed for exactly one frame.
        let (ptr, len, max) = match packet {
            Some(p) => (p.as_ptr(), p.len() as i32, out.len() as i32),
            None => (std::ptr::null(), 0, FRAME as i32),
        };
        let n = unsafe { opus::opus_decode(self.0.as_ptr(), ptr, len, out.as_mut_ptr(), max, 0) };
        if n < 0 {
            return Err(Error::Codec("opus decode"));
        }
        out.truncate(n as usize);
        Ok(out)
    }
}

impl Drop for OpusDecoder {
    fn drop(&mut self) {
        unsafe { opus::opus_decoder_destroy(self.0.as_ptr()) }
    }
}

/// A video frame in RGBA.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct VideoFrame {
    pub width: u32,
    pub height: u32,
    pub rgba: Vec<u8>,
}

pub struct H264Encoder(Encoder);
pub struct H264Decoder(Decoder);

impl H264Encoder {
    pub fn new() -> Result<Self, Error> {
        let cfg = EncoderConfig::new();
        Encoder::with_api_config(OpenH264API::from_source(), cfg).map(H264Encoder).map_err(|_| Error::Codec("h264 encoder"))
    }
    /// Encodes one RGBA frame into an Annex-B access unit.
    pub fn encode(&mut self, f: &VideoFrame) -> Result<Vec<u8>, Error> {
        if f.width % 2 != 0 || f.height % 2 != 0 || f.rgba.len() != (f.width * f.height * 4) as usize {
            return Err(Error::Codec("bad frame size"));
        }
        let yuv = YUVBuffer::from_rgb_source(RgbaSliceU8::new(&f.rgba, (f.width as usize, f.height as usize)));
        let bs = self.0.encode(&yuv).map_err(|_| Error::Codec("h264 encode"))?;
        Ok(bs.to_vec())
    }
    pub fn force_keyframe(&mut self) {
        self.0.force_intra_frame();
    }
}

impl H264Decoder {
    pub fn new() -> Result<Self, Error> {
        Decoder::new().map(H264Decoder).map_err(|_| Error::Codec("h264 decoder"))
    }
    pub fn decode(&mut self, au: &[u8]) -> Result<Option<VideoFrame>, Error> {
        let Some(yuv) = self.0.decode(au).map_err(|_| Error::Codec("h264 decode"))? else { return Ok(None) };
        let (w, h) = yuv.dimensions();
        let mut rgba = vec![0u8; w * h * 4];
        yuv.write_rgba8(&mut rgba);
        Ok(Some(VideoFrame { width: w as u32, height: h as u32, rgba }))
    }
}

/// The NAL units of an Annex-B stream (without start codes).
pub fn nal_units(au: &[u8]) -> Vec<&[u8]> {
    let mut out = Vec::new();
    let mut i = 0;
    let mut start = None;
    while i + 2 < au.len() {
        if au[i] == 0 && au[i + 1] == 0 && au[i + 2] == 1 {
            if let Some(s) = start {
                let mut end = i;
                if end > s && au[end - 1] == 0 {
                    end -= 1; // 4-byte start code
                }
                out.push(&au[s..end]);
            }
            i += 3;
            start = Some(i);
        } else {
            i += 1;
        }
    }
    if let Some(s) = start {
        if s < au.len() {
            out.push(&au[s..]);
        }
    }
    out.retain(|n| !n.is_empty());
    out
}

/// Inserts emulation-prevention bytes: `00 00 0x` (x ≤ 3) becomes `00 00 03 0x`.
pub fn escape(data: &[u8]) -> Vec<u8> {
    let mut out = Vec::with_capacity(data.len() + data.len() / 64 + 2);
    let mut zeros = 0;
    for &b in data {
        if zeros >= 2 && b <= 3 {
            out.push(3);
            zeros = 0;
        }
        out.push(b);
        zeros = if b == 0 { zeros + 1 } else { 0 };
    }
    if zeros >= 2 {
        // A trailing 00 00 would run into the next start code.
        out.push(3);
    }
    out
}

/// Removes emulation-prevention bytes.
pub fn unescape(data: &[u8]) -> Vec<u8> {
    let mut out = Vec::with_capacity(data.len());
    let mut zeros = 0;
    for &b in data {
        if zeros >= 2 && b == 3 {
            zeros = 0;
            continue;
        }
        out.push(b);
        zeros = if b == 0 { zeros + 1 } else { 0 };
    }
    out
}

/// Encrypts each NAL unit of an access unit with `seal(payload, header)`.
pub fn seal_h264(au: &[u8], mut seal: impl FnMut(&[u8], &[u8]) -> Result<Vec<u8>, Error>) -> Result<Vec<u8>, Error> {
    let mut out = Vec::with_capacity(au.len() + 64);
    for nal in nal_units(au) {
        let ct = seal(&nal[1..], &nal[..1])?;
        out.extend_from_slice(&[0, 0, 0, 1, nal[0]]);
        out.extend_from_slice(&escape(&ct));
    }
    Ok(out)
}

/// Decrypts what [`seal_h264`] made.
pub fn open_h264(au: &[u8], mut open: impl FnMut(&[u8], &[u8]) -> Result<Vec<u8>, Error>) -> Result<Vec<u8>, Error> {
    let mut out = Vec::with_capacity(au.len());
    for nal in nal_units(au) {
        let pt = open(&unescape(&nal[1..]), &nal[..1])?;
        out.extend_from_slice(&[0, 0, 0, 1, nal[0]]);
        out.extend_from_slice(&pt);
    }
    Ok(out)
}

/// A test picture for a camera that is not there (headless tests, the
/// desktop's fake camera): moving colour bars, `t` in frames.
pub fn test_pattern(width: u32, height: u32, t: u32) -> VideoFrame {
    let bars: [[u8; 3]; 7] = [[235, 235, 235], [235, 235, 16], [16, 235, 235], [16, 235, 16], [235, 16, 235], [235, 16, 16], [16, 16, 235]];
    let mut rgba = Vec::with_capacity((width * height * 4) as usize);
    for y in 0..height {
        for x in 0..width {
            let i = (((x + t * 4) * 7 / width.max(1)) % 7) as usize;
            let c = bars[i];
            let shade = if y > height * 3 / 4 { 2 } else { 1 };
            rgba.extend_from_slice(&[c[0] / shade, c[1] / shade, c[2] / shade, 255]);
        }
    }
    VideoFrame { width, height, rgba }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn escaping_round_trips() {
        for v in [vec![0, 0, 0], vec![0, 0, 1, 0, 0, 2, 0, 0, 3, 5], vec![0, 0], vec![1, 2, 3], (0..=255u8).cycle().take(5000).collect::<Vec<_>>()] {
            let e = escape(&v);
            assert!(!e.windows(3).any(|w| w[0] == 0 && w[1] == 0 && w[2] <= 2), "{e:?}");
            assert_eq!(unescape(&e), v);
        }
    }

    #[test]
    fn opus_round_trip() {
        let mut enc = OpusEncoder::new().unwrap();
        let mut dec = OpusDecoder::new().unwrap();
        let pcm: Vec<i16> = (0..FRAME).map(|i| ((i as f32 * 440.0 * 2.0 * std::f32::consts::PI / 48000.0).sin() * 8000.0) as i16).collect();
        let p = enc.encode(&pcm).unwrap();
        assert!(!p.is_empty() && p.len() < 400);
        assert_eq!(dec.decode(Some(&p)).unwrap().len(), FRAME);
        assert_eq!(dec.decode(None).unwrap().len(), FRAME);
    }

    #[test]
    fn h264_with_sframe_style_nal_encryption() {
        let mut enc = H264Encoder::new().unwrap();
        let mut dec = H264Decoder::new().unwrap();
        let f = test_pattern(160, 120, 0);
        let au = enc.encode(&f).unwrap();
        assert!(nal_units(&au).len() >= 2, "SPS, PPS, IDR");
        // A reversible stand-in for SFrame (the real one is in keys.rs).
        let sealed = seal_h264(&au, |p, h| Ok(p.iter().map(|b| b ^ h[0] ^ 0x5a).chain([0, 0, 0]).collect())).unwrap();
        let opened = open_h264(&sealed, |p, h| Ok(p[..p.len() - 3].iter().map(|b| b ^ h[0] ^ 0x5a).collect())).unwrap();
        let got = dec.decode(&opened).unwrap().expect("a picture");
        assert_eq!((got.width, got.height), (160, 120));
    }
}
