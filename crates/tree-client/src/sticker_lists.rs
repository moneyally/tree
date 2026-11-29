//! The lists behind the emoji/sticker/GIF panel (wave B3): favourite and
//! recent stickers, the order and archive of installed packs, and saved
//! GIFs.
//!
//! Behaviour follows the reference app (Telegram Android
//! `MediaDataController.addRecentSticker`, `MessagesController` limits):
//! - a sticker sent goes to the front of Recent (once; at most
//!   [`MAX_RECENT_STICKERS`], the oldest drops out);
//! - Favourites hold at most [`MAX_FAVE_STICKERS`] ([`MAX_FAVE_STICKERS_PREMIUM`]
//!   with Secretgram Premium); adding one more replaces the oldest, and the
//!   caller is told so (the reference's "Limit of %d Stickers Reached" note);
//! - a GIF sent is saved to the front of the saved GIFs (at most
//!   [`MAX_SAVED_GIFS`] / [`MAX_SAVED_GIFS_PREMIUM`], the oldest drops out);
//! - packs keep the order the user gave them; with Dynamic Pack Order on
//!   (an app setting) a pack used moves to the front; an archived pack stays
//!   on the device but leaves the panel.
//!
//! The reference keeps these lists on its servers. Here they live on this
//! device only (app data, never sent anywhere): `stickerfave`,
//! `stickerrecent`, `stickerorder`, `stickerarchived`, `gifsaved` (the list)
//! and `gifimg/<id>` / `gifprev/<id>` (the bytes of each saved GIF, so it can
//! be sent again after the relay's one-hour media id has expired).

use serde::{Deserialize, Serialize};

use crate::media::{SendOptions, Source};
use crate::payload::FileInfo;
use crate::relay::{Gif, MAX_GIF_BYTES};
use crate::{Error, Session};

/// MessagesController.java:1587 `maxFaveStickersCount` default 5
/// (`stickersFavedLimitDefault`, :1646).
pub const MAX_FAVE_STICKERS: usize = 5;
/// MessagesController.java:1647 `stickersFavedLimitPremium` 200.
pub const MAX_FAVE_STICKERS_PREMIUM: usize = 200;
/// MessagesController.java:1586 `maxRecentStickersCount` default 30.
pub const MAX_RECENT_STICKERS: usize = 30;
/// MessagesController.java:1644 `savedGifsLimitDefault` 200.
pub const MAX_SAVED_GIFS: usize = 200;
/// MessagesController.java:1645 `savedGifsLimitPremium` 400.
pub const MAX_SAVED_GIFS_PREMIUM: usize = 400;

const FAVE: &str = "stickerfave";
const RECENT: &str = "stickerrecent";
const ORDER: &str = "stickerorder";
const ARCHIVED: &str = "stickerarchived";
const GIFS: &str = "gifsaved";

/// One sticker: item `index` of pack `pack`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct StickerItemRef {
    pub pack: String,
    pub index: u32,
}

/// A saved GIF (its bytes are on this device under its id).
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SavedGif {
    /// The SHA-256 of the GIF's bytes (hex): one entry per animation.
    pub id: String,
    pub title: String,
    pub mime: String,
    pub width: Option<u32>,
    pub height: Option<u32>,
    /// A smaller preview is kept too.
    #[serde(default)]
    pub has_preview: bool,
}

/// Puts `item` first (once) and keeps at most `max`; returns what dropped
/// out at the end (the reference's `recentStickers[type].remove(size - 1)`).
pub fn push_front<T: PartialEq>(list: &mut Vec<T>, item: T, max: usize) -> Vec<T> {
    list.retain(|x| *x != item);
    list.insert(0, item);
    if list.len() > max {
        list.split_off(max)
    } else {
        Vec::new()
    }
}

fn valid_id(id: &str) -> bool {
    !id.is_empty() && id.len() <= 64 && id.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
}

impl Session {
    fn list<T: serde::de::DeserializeOwned>(&self, key: &str) -> Result<Vec<T>, Error> {
        Ok(self.app_get::<Vec<T>>(key)?.unwrap_or_default())
    }

    fn premium_now(&self) -> bool {
        self.premium().map(|p| p.active()).unwrap_or(false)
    }

    /// How many favourite stickers this account may keep.
    pub fn fave_sticker_limit(&self) -> usize {
        if self.premium_now() {
            MAX_FAVE_STICKERS_PREMIUM
        } else {
            MAX_FAVE_STICKERS
        }
    }

    /// How many GIFs this account may keep saved.
    pub fn saved_gif_limit(&self) -> usize {
        if self.premium_now() {
            MAX_SAVED_GIFS_PREMIUM
        } else {
            MAX_SAVED_GIFS
        }
    }

    // --- favourite and recent stickers ---

    /// Favourite stickers, newest first.
    pub fn fave_stickers(&self) -> Result<Vec<StickerItemRef>, Error> {
        self.list(FAVE)
    }

    /// Adds a sticker this device knows (installed or seen in a message) to
    /// the favourites, or with `remove` takes it out. Returns true when the
    /// list was full and its oldest sticker was replaced.
    pub fn fave_sticker(&self, pack: &str, index: u32, remove: bool) -> Result<bool, Error> {
        let mut l: Vec<StickerItemRef> = self.list(FAVE)?;
        let item = StickerItemRef { pack: pack.to_string(), index };
        if remove {
            l.retain(|x| *x != item);
            self.app_put(FAVE, Some(&l))?;
            return Ok(false);
        }
        if !valid_id(pack) {
            return Err(Error::Usage("unknown sticker pack".into()));
        }
        // Only a sticker whose picture this device can open.
        self.sticker_image(pack, index)?;
        let dropped = push_front(&mut l, item, self.fave_sticker_limit());
        self.app_put(FAVE, Some(&l))?;
        Ok(!dropped.is_empty())
    }

    /// Recently sent stickers, newest first.
    pub fn recent_stickers(&self) -> Result<Vec<StickerItemRef>, Error> {
        self.list(RECENT)
    }

    /// Takes one sticker out of Recent ("Delete from Recent").
    pub fn remove_recent_sticker(&self, pack: &str, index: u32) -> Result<(), Error> {
        let mut l: Vec<StickerItemRef> = self.list(RECENT)?;
        l.retain(|x| !(x.pack == pack && x.index == index));
        self.app_put(RECENT, Some(&l))
    }

    /// Empties Recent ("Clear recent stickers").
    pub fn clear_recent_stickers(&self) -> Result<(), Error> {
        self.app_put::<Vec<StickerItemRef>>(RECENT, None)
    }

    /// Called when a sticker was sent.
    pub(crate) fn note_sticker_sent(&self, pack: &str, index: u32) -> Result<(), Error> {
        let mut l: Vec<StickerItemRef> = self.list(RECENT)?;
        push_front(&mut l, StickerItemRef { pack: pack.to_string(), index }, MAX_RECENT_STICKERS);
        self.app_put(RECENT, Some(&l))
    }

    // --- pack order and archive ---

    /// The installed packs' ids in the user's order (packs installed later
    /// and not yet placed come first, like a newly added set in the
    /// reference).
    pub(crate) fn pack_order(&self) -> Result<Vec<String>, Error> {
        self.list(ORDER)
    }

    /// Sets the order of installed packs ("Reorder"); ids not given keep
    /// their relative order after the given ones.
    pub fn reorder_sticker_packs(&self, ids: &[String]) -> Result<(), Error> {
        let mut l: Vec<String> = ids.iter().filter(|i| valid_id(i)).cloned().collect();
        l.dedup();
        for old in self.shown_order()? {
            if !l.contains(&old) {
                l.push(old);
            }
        }
        self.app_put(ORDER, Some(&l))
    }

    /// Every installed pack in the order the panel shows them now (packs
    /// not placed yet included), so a move places all of them.
    fn shown_order(&self) -> Result<Vec<String>, Error> {
        let mut l: Vec<String> = self.sticker_packs()?.into_iter().map(|p| p.id).collect();
        for old in self.pack_order()? {
            if !l.contains(&old) {
                l.push(old);
            }
        }
        Ok(l)
    }

    /// Moves a pack to the front (Dynamic Pack Order, after using it).
    pub fn move_sticker_pack_to_front(&self, id: &str) -> Result<(), Error> {
        if !valid_id(id) {
            return Err(Error::Usage("unknown sticker pack".into()));
        }
        let mut l = self.shown_order()?;
        push_front(&mut l, id.to_string(), usize::MAX);
        self.app_put(ORDER, Some(&l))
    }

    /// Archives an installed pack ("Archive": off the panel, kept on the
    /// device) or brings it back.
    pub fn archive_sticker_pack(&self, id: &str, archived: bool) -> Result<(), Error> {
        if self.client.app_data(&format!("stickerpack/{id}"))?.is_none() {
            return Err(Error::Usage("install the pack first".into()));
        }
        let mut l: Vec<String> = self.list(ARCHIVED)?;
        l.retain(|x| x != id);
        if archived {
            l.insert(0, id.to_string());
        } else {
            // Unarchived: it comes back at the front, like re-adding a set.
            self.move_sticker_pack_to_front(id)?;
        }
        self.app_put(ARCHIVED, Some(&l))
    }

    /// The archived packs' ids, last archived first.
    pub fn archived_sticker_packs(&self) -> Result<Vec<String>, Error> {
        self.list(ARCHIVED)
    }

    /// Forgets a removed pack in the lists.
    pub(crate) fn forget_pack(&self, id: &str) -> Result<(), Error> {
        let mut o = self.pack_order()?;
        o.retain(|x| x != id);
        self.app_put(ORDER, Some(&o))?;
        let mut a: Vec<String> = self.list(ARCHIVED)?;
        a.retain(|x| x != id);
        self.app_put(ARCHIVED, Some(&a))
    }

    // --- saved GIFs ---

    /// Saved GIFs, newest first.
    pub fn saved_gifs(&self) -> Result<Vec<SavedGif>, Error> {
        self.list(GIFS)
    }

    /// The bytes of a saved GIF (`preview`: its smaller picture when kept,
    /// else the GIF).
    pub fn saved_gif_bytes(&self, id: &str, preview: bool) -> Result<Vec<u8>, Error> {
        if !valid_id(id) {
            return Err(Error::Usage("unknown GIF".into()));
        }
        if preview {
            if let Some(b) = self.client.app_data(&format!("gifprev/{id}"))? {
                return Ok(b.to_vec());
            }
        }
        let b = self.client.app_data(&format!("gifimg/{id}"))?.ok_or_else(|| Error::Usage("unknown GIF".into()))?;
        if crate::payload::sha256_hex(&b) != id {
            return Err(Error::Protocol("damaged saved GIF".into()));
        }
        Ok(b.to_vec())
    }

    /// Keeps a GIF at the front of the saved GIFs ("Save to GIFs"); returns
    /// its entry and whether the oldest was replaced.
    pub fn save_gif(&self, bytes: &[u8], mime: &str, title: &str, width: Option<u32>, height: Option<u32>, preview: Option<&[u8]>) -> Result<(SavedGif, bool), Error> {
        if bytes.is_empty() || bytes.len() > MAX_GIF_BYTES || !(mime.starts_with("image/") || mime.starts_with("video/")) || mime.len() > 100 {
            return Err(Error::Usage("not a GIF".into()));
        }
        let id = crate::payload::sha256_hex(bytes);
        let prev = preview.filter(|p| !p.is_empty() && p.len() <= MAX_GIF_BYTES);
        let g = SavedGif { id: id.clone(), title: title.chars().take(100).collect(), mime: mime.to_string(), width, height, has_preview: prev.is_some() };
        self.client.set_app_data(&format!("gifimg/{id}"), Some(bytes))?;
        if let Some(p) = prev {
            self.client.set_app_data(&format!("gifprev/{id}"), Some(p))?;
        }
        let mut l: Vec<SavedGif> = self.list(GIFS)?;
        l.retain(|x| x.id != id);
        let dropped = push_front(&mut l, g.clone(), self.saved_gif_limit());
        for d in &dropped {
            self.drop_gif_bytes(&d.id)?;
        }
        self.app_put(GIFS, Some(&l))?;
        Ok((g, !dropped.is_empty()))
    }

    fn drop_gif_bytes(&self, id: &str) -> Result<(), Error> {
        self.client.set_app_data(&format!("gifimg/{id}"), None)?;
        self.client.set_app_data(&format!("gifprev/{id}"), None)?;
        Ok(())
    }

    /// Takes a GIF out of the saved GIFs ("Delete").
    pub fn remove_saved_gif(&self, id: &str) -> Result<(), Error> {
        let mut l: Vec<SavedGif> = self.list(GIFS)?;
        l.retain(|x| x.id != id);
        self.app_put(GIFS, Some(&l))?;
        if valid_id(id) {
            self.drop_gif_bytes(id)?;
        }
        Ok(())
    }

    /// Sends a saved GIF (`chat.gifs` and `chat.media`) from this device's
    /// copy, and moves it to the front.
    pub fn send_saved_gif(&mut self, gid: &[u8], id: &str) -> Result<FileInfo, Error> {
        if !self.chat_feature(gid, "chat.gifs")?.0 || !self.chat_feature(gid, "chat.media")?.0 {
            return Err(Error::Feature("LOCKED_BY_CHAT".into()));
        }
        let g = self.saved_gifs()?.into_iter().find(|x| x.id == id).ok_or_else(|| Error::Usage("unknown GIF".into()))?;
        let bytes = self.saved_gif_bytes(id, false)?;
        let name = if g.title.is_empty() { "GIF".to_string() } else { g.title.clone() };
        let o = SendOptions { gif: true, ..Default::default() };
        let f = self.send_media(gid, Source::Bytes(&bytes), &name, &g.mime, &o)?;
        let mut l: Vec<SavedGif> = self.list(GIFS)?;
        push_front(&mut l, g, usize::MAX);
        self.app_put(GIFS, Some(&l))?;
        Ok(f)
    }

    /// Called after a GIF from a search was sent: saved like the
    /// reference's `addRecentGif`. Only the GIF already fetched is kept (no
    /// second request to the relay for its preview).
    pub(crate) fn note_gif_sent(&self, gif: &Gif, bytes: &[u8], mime: &str) -> Result<(), Error> {
        self.save_gif(bytes, mime, &gif.title, gif.width, gif.height, None).map(|_| ())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn push_front_keeps_one_and_drops_the_oldest() {
        let mut l = vec![1, 2, 3];
        assert!(push_front(&mut l, 2, 3).is_empty());
        assert_eq!(l, vec![2, 1, 3]);
        assert_eq!(push_front(&mut l, 9, 3), vec![3]);
        assert_eq!(l, vec![9, 2, 1]);
        let mut big: Vec<u32> = (0..MAX_RECENT_STICKERS as u32).collect();
        assert_eq!(push_front(&mut big, 99, MAX_RECENT_STICKERS), vec![MAX_RECENT_STICKERS as u32 - 1]);
        assert_eq!(big.len(), MAX_RECENT_STICKERS);
    }

    #[test]
    fn ids_are_checked() {
        assert!(valid_id("abc_-9"));
        assert!(!valid_id(""));
        assert!(!valid_id("../x"));
        assert!(!valid_id(&"a".repeat(65)));
    }
}
