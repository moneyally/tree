//! SFrame (RFC 9605) keys of a call, from the chat's MLS exporter (§5.2).
//!
//! `tree-client` exports `MLS-Exporter("SFrame 1.0 Base Key", call id, 32)`
//! for the current epoch; here every member's key is derived from it with
//! the sframe crate (HKDF-SHA512 per §4.4.2, the MLS key id of §5.2 naming
//! the sender's leaf index and the epoch's low bits). This module only
//! glues the library together: no cryptography of its own.

use std::collections::{HashMap, VecDeque};

use sframe::frame::{EncryptedFrame, MediaFrameView, MonotonicCounter};
use sframe::header::KeyId;
use sframe::key::{DecryptionKey, EncryptionKey};
use sframe::mls::{MlsExporter, MlsKeyId, MlsKeyIdBitRange};
use sframe::CipherSuite;
use zeroize::Zeroizing;

use crate::Error;

/// AES_256_GCM_SHA512_128 (RFC 9605 §4.5, 0x0005).
pub const SUITE: CipherSuite = CipherSuite::AesGcm256Sha512;
/// Key id bits: 8 for the epoch, 8 for the member index (≤ 256 members).
pub fn bit_range() -> MlsKeyIdBitRange {
    MlsKeyIdBitRange::new(8, 8)
}
/// Epochs whose keys a receiver keeps (members move to a new epoch one by
/// one, RFC 9605 §5.2 "a short grace period").
pub const KEEP_EPOCHS: usize = 2;

/// The exporter output, handed to the sframe crate's MLS derivation.
struct Exported<'a>(&'a [u8]);

#[derive(Debug, thiserror::Error)]
#[error("exporter output has the wrong length")]
struct BadLength;

impl MlsExporter for Exported<'_> {
    type BaseKey = Vec<u8>;
    type Error = BadLength;
    fn export_secret(&self, label: &str, _context: &[u8], len: usize) -> Result<Vec<u8>, BadLength> {
        // The caller exported exactly this label (with the call id as
        // context, docs/PROTOCOL.md 8.18).
        debug_assert_eq!(label, "SFrame 1.0 Base Key");
        if self.0.len() != len {
            return Err(BadLength);
        }
        Ok(self.0.to_vec())
    }
}

/// One epoch's keys.
struct Epoch {
    epoch: u64,
    base: Zeroizing<Vec<u8>>,
    send: EncryptionKey,
}

/// The keys of one call on one device: its own sending key for the newest
/// epoch, and receiving keys of every sender for the last epochs.
pub struct KeyRing {
    own_index: u32,
    epochs: VecDeque<Epoch>,
    recv: HashMap<KeyId, DecryptionKey>,
    counter: MonotonicCounter,
}

impl KeyRing {
    pub fn new(epoch: u64, base_key: &[u8], own_index: u32) -> Result<Self, Error> {
        let mut k = KeyRing { own_index, epochs: VecDeque::new(), recv: HashMap::new(), counter: MonotonicCounter::default() };
        k.set_epoch(epoch, base_key, own_index)?;
        Ok(k)
    }

    /// The chat moved to a new MLS epoch: send under its key from now on.
    pub fn set_epoch(&mut self, epoch: u64, base_key: &[u8], own_index: u32) -> Result<(), Error> {
        if self.epochs.iter().any(|e| e.epoch == epoch) {
            return Ok(());
        }
        let kid = MlsKeyId::try_new(0u64, epoch, own_index, bit_range()).map_err(|e| Error::Crypto(e.to_string()))?;
        let send = EncryptionKey::derive_from_mls(SUITE, &Exported(base_key), kid).map_err(|e| Error::Crypto(e.to_string()))?;
        self.own_index = own_index;
        self.epochs.push_front(Epoch { epoch, base: Zeroizing::new(base_key.to_vec()), send });
        while self.epochs.len() > KEEP_EPOCHS {
            let old = self.epochs.pop_back().expect("non-empty");
            let lsb = old.epoch & 0xff;
            self.recv.retain(|kid, _| MlsKeyId::from_key_id(*kid, bit_range()).epoch_lsb() != lsb);
        }
        // A new epoch restarts the counter under a new key.
        self.counter = MonotonicCounter::default();
        Ok(())
    }

    pub fn epoch(&self) -> u64 {
        self.epochs.front().map(|e| e.epoch).unwrap_or(0)
    }

    /// Encrypts one media frame; `meta` (e.g. an H.264 NAL header) is
    /// authenticated, not encrypted, and not part of the output.
    pub fn seal(&mut self, frame: &[u8], meta: &[u8]) -> Result<Vec<u8>, Error> {
        let e = self.epochs.front().ok_or_else(|| Error::Crypto("no key".into()))?;
        let mf = MediaFrameView::try_with_meta_data(&mut self.counter, frame, meta).map_err(|e| Error::Crypto(e.to_string()))?;
        let enc = mf.encrypt(&e.send).map_err(|e| Error::Crypto(e.to_string()))?;
        Ok(enc.sframe_cipher_text().to_vec())
    }

    /// Decrypts a frame; returns the sender's leaf index and the plaintext.
    /// A frame of an unknown epoch or a forged one is refused.
    pub fn open(&mut self, wire: &[u8], meta: &[u8]) -> Result<(u32, Vec<u8>), Error> {
        let ef = EncryptedFrame::try_with_meta_data(wire, meta).map_err(|e| Error::Crypto(e.to_string()))?;
        let kid = ef.header().key_id();
        let mls = MlsKeyId::from_key_id(kid, bit_range());
        if !self.recv.contains_key(&kid) {
            let lsb = mls.epoch_lsb();
            let e = self.epochs.iter().find(|e| e.epoch & 0xff == lsb).ok_or_else(|| Error::Crypto("unknown epoch".into()))?;
            let k = MlsKeyId::try_new(0u64, e.epoch, mls.member_index(), bit_range()).map_err(|e| Error::Crypto(e.to_string()))?;
            if KeyId::from(k) != kid {
                return Err(Error::Crypto("unexpected key id".into()));
            }
            let dk = DecryptionKey::derive_from_mls(SUITE, &Exported(&e.base), k).map_err(|e| Error::Crypto(e.to_string()))?;
            self.recv.insert(kid, dk);
        }
        let mf = ef.decrypt(&self.recv).map_err(|e| Error::Crypto(e.to_string()))?;
        Ok((mls.member_index() as u32, mf.payload().to_vec()))
    }

    pub fn own_index(&self) -> u32 {
        self.own_index
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn members_read_each_other_and_outsiders_do_not() {
        let base = [7u8; 32];
        let mut a = KeyRing::new(5, &base, 0).unwrap();
        let mut b = KeyRing::new(5, &base, 1).unwrap();
        let wire = a.seal(b"opus frame", b"").unwrap();
        assert!(!wire.windows(10).any(|w| w == b"opus frame"));
        assert_eq!(b.open(&wire, b"").unwrap(), (0, b"opus frame".to_vec()));
        // Metadata is authenticated.
        let w2 = a.seal(b"nal", b"\x65").unwrap();
        assert!(b.open(&w2, b"\x41").is_err());
        assert_eq!(b.open(&w2, b"\x65").unwrap().1, b"nal");
        // Another call (another exporter output) cannot read it.
        let mut c = KeyRing::new(5, &[8u8; 32], 2).unwrap();
        assert!(c.open(&wire, b"").is_err());
        // A new epoch: old frames still open during the grace period.
        b.set_epoch(6, &[9u8; 32], 1).unwrap();
        assert!(b.open(&a.seal(b"x", b"").unwrap(), b"").is_ok());
        a.set_epoch(6, &[9u8; 32], 0).unwrap();
        assert_eq!(b.open(&a.seal(b"y", b"").unwrap(), b"").unwrap().1, b"y");
        b.set_epoch(7, &[10u8; 32], 1).unwrap();
        b.set_epoch(8, &[11u8; 32], 1).unwrap();
        assert!(b.open(&a.seal(b"z", b"").unwrap(), b"").is_err(), "epoch 6 dropped");
    }
}
