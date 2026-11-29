//! The Storage Usage screen (reference `CacheControlActivity`): what the
//! downloaded media on this device are, and removing some of them.
//!
//! [`crate::storage_clean`] keeps one record per downloaded file (path,
//! size, when). Here each record is joined with the received file's
//! reference (`file/<attachment id>`: the chat it came from, its name and
//! type), so the app can sum the sizes by kind (photos, videos, files,
//! music, voice messages) and apply "Keep media" per kind of chat
//! (private chats, groups, channels) and "Maximum cache size". Removing a
//! file deletes the decrypted copy and its record only; the message and
//! the file reference stay, and the file can be downloaded again while
//! the server keeps the encrypted blob.

use serde::Deserialize;

use crate::payload::FileInfo;
use crate::storage_clean::CleanReport;
use crate::{Error, Session};

/// One downloaded file with where it came from.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct CachedMediaInfo {
    pub path: String,
    pub size: u64,
    /// When it was downloaded (unix seconds).
    pub at: i64,
    /// The chat it was received in (unknown for a file this device sent).
    pub group: Option<Vec<u8>>,
    pub name: String,
    pub mime: String,
    pub voice: bool,
    pub gif: bool,
    pub video_note: bool,
}

/// `file/<id>` as `media.rs` writes it.
#[derive(Deserialize)]
struct Stored {
    group: String,
    info: FileInfo,
}

impl Session {
    /// Downloaded files on this device with their chat and type, oldest first.
    pub fn cached_media_info(&self) -> Result<Vec<CachedMediaInfo>, Error> {
        let mut out = Vec::new();
        for c in self.cached_media()? {
            let stored = self
                .client
                .app_data(&format!("file/{}", c.attachment_id))?
                .and_then(|v| serde_json::from_slice::<Stored>(&v).ok());
            let (group, info) = match stored {
                Some(s) => (hex::decode(&s.group).ok(), Some(s.info)),
                None => (None, None),
            };
            out.push(CachedMediaInfo {
                path: c.path,
                size: c.size,
                at: c.at,
                group,
                name: info.as_ref().map(|i| i.name.clone()).unwrap_or_default(),
                mime: info.as_ref().map(|i| i.mime.clone()).unwrap_or_default(),
                voice: info.as_ref().is_some_and(|i| i.voice),
                gif: info.as_ref().is_some_and(|i| i.gif),
                video_note: info.as_ref().is_some_and(|i| i.video_note),
            });
        }
        Ok(out)
    }

    /// Deletes these downloaded files (by path) and their records; other
    /// paths are ignored (only files this device downloaded are touched).
    pub fn remove_cached_media(&self, paths: &[String]) -> Result<CleanReport, Error> {
        let mut r = CleanReport::default();
        for c in self.cached_media()?.into_iter().filter(|c| paths.contains(&c.path)) {
            match std::fs::remove_file(&c.path) {
                Ok(()) => {
                    r.files += 1;
                    r.bytes += c.size;
                }
                Err(e) if e.kind() == std::io::ErrorKind::NotFound => {}
                Err(e) => return Err(Error::Usage(format!("{}: {e}", c.path))),
            }
            self.client.set_app_data(&format!("media/{}/{}", c.attachment_id, c.pt_sha256), None)?;
            self.client.set_app_data(&format!("media/{}", c.attachment_id), None)?;
        }
        Ok(r)
    }
}
