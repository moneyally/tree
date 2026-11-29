//! The Devices screen (reference `SessionsActivity` + `SessionBottomSheet`):
//! what each of this account's devices is, when it was last active, and
//! the automatic sign-out of devices nobody used for a while.
//!
//! The server only knows device ids (`GET /v1/devices`). Each device
//! describes itself in app data `devinfo/<its device id>` (model, platform,
//! system, app and version, first and last activity) and that entry syncs
//! to the account's other devices through the self group
//! ([`crate::self_sync`]), end-to-end encrypted: the server learns nothing
//! new. A device only ever writes its own entry; "last active" is renewed
//! at most once an hour ([`ACTIVE_EVERY`]).
//!
//! "Automatically terminate old sessions … if inactive for" (reference
//! `SessionsActivity.java:265-318`, choices 7 / 90 / 183 / 365 days) is the
//! synced value `sessions/ttl`. The reference server applies it; here every
//! device that is in use applies it ([`Session::terminate_inactive_devices`]):
//! another device whose own entry says it was last active longer ago than
//! that is removed like "Terminate". A device that never described itself
//! (an older app) is never removed automatically.

use serde::{Deserialize, Serialize};

use crate::messages::now;
use crate::{Error, Session};

/// App-data prefix of the device descriptions (synced between own devices).
pub const DEVINFO: &str = "devinfo/";
/// App-data key of the inactivity period (synced between own devices).
pub const SESSION_TTL: &str = "sessions/ttl";
/// The periods the reference offers (`SessionsActivity.java:311-318`), days.
pub const TTL_CHOICES: [u32; 4] = [7, 90, 183, 365];
/// Before the person chooses: the reference reads the value from its
/// server (`account.getAuthorizations` → `authorization_ttl_days`); the
/// default there is not in the reference source. 183 days ("6 months") is
/// the reference's own middle choice.
pub const DEFAULT_TTL_DAYS: u32 = 183;
/// "Last active" is renewed at most this often (seconds).
pub const ACTIVE_EVERY: i64 = 3600;
const MAX_FIELD: usize = 64;

/// What one device says about itself.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct DeviceInfo {
    #[serde(default)]
    pub device_id: String,
    /// The device's model or computer name ("Pixel 8", "Linux PC").
    #[serde(default)]
    pub model: String,
    /// "Android", "Linux", "Windows", "macOS", "iOS".
    #[serde(default)]
    pub platform: String,
    /// The system version ("14", "6.8").
    #[serde(default)]
    pub system: String,
    /// The app's name and version ("Secretgram Desktop", "1.0.0").
    #[serde(default)]
    pub app: String,
    #[serde(default)]
    pub version: String,
    /// First described (unix seconds).
    #[serde(default)]
    pub created: i64,
    /// Last active (unix seconds; 0: unknown).
    #[serde(default)]
    pub active: i64,
}

fn clip(s: &str) -> String {
    s.chars().filter(|c| !c.is_control()).take(MAX_FIELD).collect()
}

impl DeviceInfo {
    fn cleaned(mut self) -> Self {
        self.model = clip(&self.model);
        self.platform = clip(&self.platform);
        self.system = clip(&self.system);
        self.app = clip(&self.app);
        self.version = clip(&self.version);
        self
    }
}

#[derive(Serialize, Deserialize)]
struct Ttl {
    days: u32,
}

impl Session {
    fn info_key(id: &str) -> String {
        format!("{DEVINFO}{id}")
    }

    fn read_info(&self, id: &str) -> Result<Option<DeviceInfo>, Error> {
        Ok(self
            .client
            .app_data(&Self::info_key(id))?
            .and_then(|v| serde_json::from_slice::<DeviceInfo>(&v).ok())
            .map(|mut d| {
                d.device_id = id.to_string();
                d.cleaned()
            }))
    }

    fn write_info(&self, d: &DeviceInfo) -> Result<(), Error> {
        let v = serde_json::to_vec(d).expect("JSON");
        Ok(self.client.set_app_data(&Self::info_key(&d.device_id), Some(&v))?)
    }

    /// This device describes itself (the app calls it once it is open);
    /// also marks it active now.
    pub fn set_device_info(&self, model: &str, platform: &str, system: &str, app: &str, version: &str) -> Result<(), Error> {
        let id = self.creds.device_id.clone();
        let old = self.read_info(&id)?;
        let t = now();
        let d = DeviceInfo {
            device_id: id,
            model: model.into(),
            platform: platform.into(),
            system: system.into(),
            app: app.into(),
            version: version.into(),
            created: old.as_ref().map(|o| o.created).filter(|c| *c > 0).unwrap_or(t),
            active: t,
        }
        .cleaned();
        if old.as_ref().is_some_and(|o| DeviceInfo { active: d.active, ..o.clone() } == d && t - o.active < ACTIVE_EVERY) {
            return Ok(());
        }
        self.write_info(&d)
    }

    /// Renews this device's "last active" if it is older than an hour;
    /// returns whether it changed (the next sync then tells the others).
    pub fn touch_device(&self) -> Result<bool, Error> {
        let Some(mut d) = self.read_info(&self.creds.device_id)? else { return Ok(false) };
        let t = now();
        if t - d.active < ACTIVE_EVERY {
            return Ok(false);
        }
        d.active = t;
        self.write_info(&d)?;
        Ok(true)
    }

    /// This account's devices as the server lists them, this device first,
    /// each with what it said about itself (empty fields: it never did).
    pub fn device_infos(&self) -> Result<Vec<DeviceInfo>, Error> {
        let me = self.creds.device_id.clone();
        let mut out = Vec::new();
        for id in self.devices()? {
            let d = self.read_info(&id)?.unwrap_or(DeviceInfo { device_id: id.clone(), ..Default::default() });
            out.push(d);
        }
        out.sort_by_key(|d| (d.device_id != me, -d.active));
        Ok(out)
    }

    /// "If inactive for" in days.
    pub fn session_ttl_days(&self) -> Result<u32, Error> {
        Ok(self
            .client
            .app_data(SESSION_TTL)?
            .and_then(|v| serde_json::from_slice::<Ttl>(&v).ok())
            .map(|t| t.days)
            .filter(|d| TTL_CHOICES.contains(d))
            .unwrap_or(DEFAULT_TTL_DAYS))
    }

    /// Sets "if inactive for" (one of [`TTL_CHOICES`]); syncs to the other devices.
    pub fn set_session_ttl_days(&self, days: u32) -> Result<(), Error> {
        if !TTL_CHOICES.contains(&days) {
            return Err(Error::Usage(format!("the period is one of {TTL_CHOICES:?} days")));
        }
        let v = serde_json::to_vec(&Ttl { days }).expect("JSON");
        Ok(self.client.set_app_data(SESSION_TTL, Some(&v))?)
    }

    /// Other devices of this account that said they were last active
    /// longer ago than "if inactive for" (devices that never said are left).
    pub fn inactive_devices(&self) -> Result<Vec<String>, Error> {
        self.inactive_devices_at(now())
    }

    /// [`Session::inactive_devices`] as of time `t` (unix seconds).
    pub fn inactive_devices_at(&self, t: i64) -> Result<Vec<String>, Error> {
        let limit = i64::from(self.session_ttl_days()?) * 86_400;
        Ok(self
            .device_infos()?
            .into_iter()
            .filter(|d| d.device_id != self.creds.device_id && d.active > 0 && t - d.active > limit)
            .map(|d| d.device_id)
            .collect())
    }

    /// Removes the [inactive devices](Session::inactive_devices); returns their ids.
    pub fn terminate_inactive_devices(&mut self) -> Result<Vec<String>, Error> {
        let gone = self.inactive_devices()?;
        for id in &gone {
            self.remove_device(id)?;
            self.client.set_app_data(&Self::info_key(id), None)?;
        }
        Ok(gone)
    }

    /// "Terminate All Other Sessions": removes every other device of this
    /// account; returns their ids.
    pub fn terminate_other_devices(&mut self) -> Result<Vec<String>, Error> {
        let me = self.creds.device_id.clone();
        let others: Vec<String> = self.devices()?.into_iter().filter(|d| *d != me).collect();
        for id in &others {
            self.remove_device(id)?;
            self.client.set_app_data(&Self::info_key(id), None)?;
        }
        Ok(others)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn fields_are_cut_and_cleaned() {
        let d = DeviceInfo { model: "a\u{0}b".repeat(100), ..Default::default() }.cleaned();
        assert_eq!(d.model.chars().count(), MAX_FIELD);
        assert!(!d.model.contains('\u{0}'));
    }

    #[test]
    fn choices_are_the_reference_ones() {
        assert_eq!(TTL_CHOICES, [7, 90, 183, 365]);
        assert!(TTL_CHOICES.contains(&DEFAULT_TTL_DAYS));
    }
}
