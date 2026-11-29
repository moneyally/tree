//! Settings wave B5: the Devices screen (`tree_client::sessions`) and the
//! Storage Usage screen (`tree_client::storage_usage`). Only type conversions.

use super::*;

/// One of this account's devices as it described itself.
#[derive(Debug, Clone, uniffi::Record)]
pub struct DeviceInfo {
    pub device_id: String,
    pub model: String,
    pub platform: String,
    pub system: String,
    pub app: String,
    pub version: String,
    /// First described / last active (unix seconds; 0: never said).
    pub created: i64,
    pub active: i64,
    /// This device.
    pub current: bool,
}

/// One downloaded file kept on this device.
#[derive(Debug, Clone, uniffi::Record)]
pub struct CachedMediaInfo {
    pub path: String,
    pub size: u64,
    pub at: i64,
    /// The chat it came from (hex), if known.
    pub group: Option<String>,
    pub name: String,
    pub mime: String,
    pub voice: bool,
    pub gif: bool,
    pub video_note: bool,
}

/// "If inactive for" choices in days (reference `SessionsActivity.java:311-318`).
#[uniffi::export]
pub fn session_ttl_choices() -> Vec<u32> {
    tree_client::sessions::TTL_CHOICES.to_vec()
}

#[uniffi::export]
impl TreeSession {
    /// This device describes itself to the account's other devices.
    pub fn set_device_info(&self, model: String, platform: String, system: String, app: String, version: String) -> R<()> {
        Ok(self.s().set_device_info(&model, &platform, &system, &app, &version)?)
    }

    /// Renews this device's "last active" (at most hourly); true if it changed.
    pub fn touch_device(&self) -> R<bool> {
        Ok(self.s().touch_device()?)
    }

    /// This account's devices, this one first.
    pub fn device_infos(&self) -> R<Vec<DeviceInfo>> {
        let s = self.s();
        let me = s.device_id().to_string();
        Ok(s.device_infos()?
            .into_iter()
            .map(|d| DeviceInfo {
                current: d.device_id == me,
                device_id: d.device_id,
                model: d.model,
                platform: d.platform,
                system: d.system,
                app: d.app,
                version: d.version,
                created: d.created,
                active: d.active,
            })
            .collect())
    }

    pub fn session_ttl_days(&self) -> R<u32> {
        Ok(self.s().session_ttl_days()?)
    }

    pub fn set_session_ttl_days(&self, days: u32) -> R<()> {
        Ok(self.s().set_session_ttl_days(days)?)
    }

    /// Removes other devices inactive longer than "if inactive for"; their ids.
    pub fn terminate_inactive_devices(&self) -> R<Vec<String>> {
        Ok(self.s().terminate_inactive_devices()?)
    }

    /// "Terminate All Other Sessions"; the removed ids.
    pub fn terminate_other_devices(&self) -> R<Vec<String>> {
        Ok(self.s().terminate_other_devices()?)
    }

    /// Downloaded files with their chat and type, oldest first.
    pub fn cached_media_info(&self) -> R<Vec<CachedMediaInfo>> {
        Ok(self
            .s()
            .cached_media_info()?
            .into_iter()
            .map(|c| CachedMediaInfo {
                path: c.path,
                size: c.size,
                at: c.at,
                group: c.group.map(hex::encode),
                name: c.name,
                mime: c.mime,
                voice: c.voice,
                gif: c.gif,
                video_note: c.video_note,
            })
            .collect())
    }

    /// Deletes these downloaded files (paths from [`Self::cached_media_info`]).
    pub fn remove_cached_media(&self, paths: Vec<String>) -> R<crate::rich::StorageCleanReport> {
        let r = self.s().remove_cached_media(&paths)?;
        Ok(crate::rich::StorageCleanReport { files: r.files, bytes: r.bytes })
    }
}
