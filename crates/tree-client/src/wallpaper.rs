//! Chat wallpapers (docs/WALLPAPER_PREMIUM_SPEC.md A.7, A.8).
//!
//! The reference stores a chat's wallpaper on its server
//! (`messages.setChatWallPaper`, `for_both` = Premium "Wallpaper for Both
//! Sides"). Here a wallpaper for this device only is kept on the device;
//! one for both sides of a 1:1 chat is sent end-to-end encrypted to the
//! other person as [`Payload::Wallpaper`] and is shown there only while the
//! sender's premium checks out (the server's signature, `premium.rs`).
//!
//! `spec` is the apps' description of the wallpaper (colours, pattern,
//! intensity, motion, ...), opaque here apart from its size; a photo
//! wallpaper travels as an encrypted attachment.

use serde::{Deserialize, Serialize};
use tree_core::MemberId;

use crate::payload::{BlobRef, Payload};
use crate::{Error, Event, Session};

/// Longest wallpaper description.
pub const MAX_SPEC: usize = 256;
/// Largest wallpaper photo.
pub const MAX_PHOTO: u64 = 10 * 1024 * 1024;

/// A chat's wallpaper as this device keeps it.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ChatWallpaper {
    pub spec: String,
    /// The photo, for a photo wallpaper.
    #[serde(default)]
    pub photo: Option<BlobRef>,
    /// Set by the other person for both sides (else by this account).
    #[serde(default)]
    pub by_peer: Option<String>,
    /// Applied for both sides.
    #[serde(default)]
    pub for_both: bool,
}

fn key(gid: &[u8]) -> String {
    format!("wallpaper/{}", hex::encode(gid))
}

fn spec_ok(s: &str) -> bool {
    s.len() <= MAX_SPEC && !s.chars().any(char::is_control)
}

impl Session {
    /// The other account of a 1:1 chat, if `gid` is one.
    fn peer_account(&mut self, gid: &[u8]) -> Result<Option<String>, Error> {
        let me = self.account_id().to_string();
        let mut others: Vec<String> = self.members(gid)?.into_iter().filter_map(|m| m.account).filter(|a| *a != me).collect();
        others.sort();
        others.dedup();
        Ok(if others.len() == 1 { others.pop() } else { None })
    }

    /// Sets this chat's wallpaper (`spec` empty: back to the default).
    /// `photo`: the picture of a photo wallpaper. `for_both`: also for the
    /// other person of a 1:1 chat — premium only, as in the reference.
    pub fn set_chat_wallpaper(&mut self, gid: &[u8], spec: &str, photo: Option<&[u8]>, for_both: bool) -> Result<(), Error> {
        if !spec_ok(spec) {
            return Err(Error::Usage(format!("a wallpaper description has at most {MAX_SPEC} characters")));
        }
        if photo.is_some_and(|p| p.len() as u64 > MAX_PHOTO) {
            return Err(Error::Usage("a wallpaper photo is at most 10 MB".into()));
        }
        if for_both {
            if !self.premium()?.active() {
                return Err(Error::Feature("PREMIUM_REQUIRED".into()));
            }
            if self.peer_account(gid)?.is_none() {
                return Err(Error::Usage("a wallpaper for both sides is for 1:1 chats".into()));
            }
        }
        let blob = match photo {
            Some(p) => Some(self.upload_blob(p)?),
            None => None,
        };
        if spec.is_empty() {
            self.app_put::<ChatWallpaper>(&key(gid), None)?;
        } else {
            self.app_put(&key(gid), Some(&ChatWallpaper { spec: spec.to_string(), photo: blob.clone(), by_peer: None, for_both }))?;
        }
        if for_both || (spec.is_empty() && self.peer_account(gid)?.is_some()) {
            // Removing also clears it on the other side if it was set for both.
            self.send_payload(gid, &Payload::Wallpaper { spec: spec.to_string(), photo: blob, for_both })?;
        }
        Ok(())
    }

    /// This chat's wallpaper, if any. One the other person set for both
    /// sides counts only while their premium checks out.
    pub fn chat_wallpaper(&mut self, gid: &[u8]) -> Result<Option<ChatWallpaper>, Error> {
        let Some(w) = self.app_get::<ChatWallpaper>(&key(gid))? else { return Ok(None) };
        if let Some(member) = &w.by_peer {
            let m = MemberId::from_hex(member).ok_or_else(|| Error::Protocol("bad member".into()))?;
            if self.member_premium(gid, &m)?.is_none() {
                return Ok(None);
            }
        }
        Ok(Some(w))
    }

    /// The photo of a photo wallpaper.
    pub fn chat_wallpaper_photo(&mut self, gid: &[u8]) -> Result<Option<Vec<u8>>, Error> {
        let Some(w) = self.chat_wallpaper(gid)? else { return Ok(None) };
        let Some(b) = w.photo else { return Ok(None) };
        Ok(Some(self.download_blob(&b, MAX_PHOTO)?.to_vec()))
    }

    pub(crate) fn on_wallpaper(&mut self, gid: &[u8], from: MemberId, spec: String, photo: Option<BlobRef>, for_both: bool, events: &mut Vec<Event>) -> Result<(), Error> {
        if !spec_ok(&spec) || photo.as_ref().is_some_and(|p| p.size > MAX_PHOTO || p.id.is_empty() || p.id.len() > 64) {
            events.push(Event::Dropped { reason: "malformed wallpaper".into() });
            return Ok(());
        }
        if self.peer_account(gid)?.is_none() {
            events.push(Event::Dropped { reason: "a wallpaper for both sides outside a 1:1 chat".into() });
            return Ok(());
        }
        let current = self.app_get::<ChatWallpaper>(&key(gid))?;
        if spec.is_empty() || !for_both {
            // Removed: only what that person had set goes.
            if current.as_ref().is_some_and(|c| c.by_peer.as_deref() == Some(&from.to_hex())) {
                self.app_put::<ChatWallpaper>(&key(gid), None)?;
            }
        } else {
            self.app_put(&key(gid), Some(&ChatWallpaper { spec, photo, by_peer: Some(from.to_hex()), for_both: true }))?;
        }
        events.push(Event::ChatWallpaper { group: gid.to_vec(), by: from, removed: false });
        Ok(())
    }
}
