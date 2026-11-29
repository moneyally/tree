//! The emoji/sticker/GIF panel's lists (wave B3) for the apps: favourite
//! and recent stickers, pack order and archive, saved GIFs. Only type
//! conversions; the behaviour is in `tree_client::sticker_lists`.

use tree_client::sticker_lists::{SavedGif, StickerItemRef};

use crate::rich_media::StickerRefInfo;
use crate::{unhex, Attachment, TreeSession, R};

/// A saved GIF (its bytes stay on this device: `saved_gif_bytes`).
#[derive(Debug, Clone, uniffi::Record)]
pub struct SavedGifInfo {
    pub id: String,
    pub title: String,
    pub mime: String,
    pub width: Option<u32>,
    pub height: Option<u32>,
    pub has_preview: bool,
}

impl From<SavedGif> for SavedGifInfo {
    fn from(g: SavedGif) -> Self {
        SavedGifInfo { id: g.id, title: g.title, mime: g.mime, width: g.width, height: g.height, has_preview: g.has_preview }
    }
}

fn refs(l: Vec<StickerItemRef>) -> Vec<StickerRefInfo> {
    l.into_iter().map(|i| StickerRefInfo { pack: i.pack, index: i.index }).collect()
}

#[uniffi::export]
impl TreeSession {
    /// Favourite stickers, newest first.
    pub fn fave_stickers(&self) -> R<Vec<StickerRefInfo>> {
        Ok(refs(self.s().fave_stickers()?))
    }

    /// Adds (or with `remove` takes out) a favourite; true when the list was
    /// full and its oldest sticker was replaced.
    pub fn fave_sticker(&self, pack: String, index: u32, remove: bool) -> R<bool> {
        Ok(self.s().fave_sticker(&pack, index, remove)?)
    }

    pub fn fave_sticker_limit(&self) -> u32 {
        self.s().fave_sticker_limit() as u32
    }

    /// Recently sent stickers, newest first.
    pub fn recent_stickers(&self) -> R<Vec<StickerRefInfo>> {
        Ok(refs(self.s().recent_stickers()?))
    }

    pub fn remove_recent_sticker(&self, pack: String, index: u32) -> R<()> {
        Ok(self.s().remove_recent_sticker(&pack, index)?)
    }

    pub fn clear_recent_stickers(&self) -> R<()> {
        Ok(self.s().clear_recent_stickers()?)
    }

    pub fn reorder_sticker_packs(&self, ids: Vec<String>) -> R<()> {
        Ok(self.s().reorder_sticker_packs(&ids)?)
    }

    pub fn move_sticker_pack_to_front(&self, id: String) -> R<()> {
        Ok(self.s().move_sticker_pack_to_front(&id)?)
    }

    pub fn archive_sticker_pack(&self, id: String, archived: bool) -> R<()> {
        Ok(self.s().archive_sticker_pack(&id, archived)?)
    }

    /// Saved GIFs, newest first.
    pub fn saved_gifs(&self) -> R<Vec<SavedGifInfo>> {
        Ok(self.s().saved_gifs()?.into_iter().map(Into::into).collect())
    }

    pub fn saved_gif_bytes(&self, id: String, preview: bool) -> R<Vec<u8>> {
        Ok(self.s().saved_gif_bytes(&id, preview)?)
    }

    /// "Save to GIFs"; true when the oldest saved GIF was replaced.
    pub fn save_gif(&self, bytes: Vec<u8>, mime: String, title: String, width: Option<u32>, height: Option<u32>) -> R<bool> {
        Ok(self.s().save_gif(&bytes, &mime, &title, width, height, None)?.1)
    }

    pub fn remove_saved_gif(&self, id: String) -> R<()> {
        Ok(self.s().remove_saved_gif(&id)?)
    }

    pub fn send_saved_gif(&self, group: String, id: String) -> R<Attachment> {
        Ok(self.s().send_saved_gif(&unhex(&group, "group")?, &id)?.into())
    }
}
