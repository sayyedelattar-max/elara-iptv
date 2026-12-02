//! Where playlist passwords are kept.
//!
//! * Windows: the Credential Manager, one entry per playlist.
//! * Everything else (Android TV, Linux, macOS): one small file per playlist inside the app's own
//!   data directory. On Android that directory is private to the app (other apps cannot read it),
//!   and the manifest turns cloud backup off so the files never leave the device.

use tally_core::library::Secrets;
use tally_core::{Error, Result};

#[cfg(windows)]
pub struct Keychain;

#[cfg(windows)]
impl Keychain {
    pub fn new(_dir: std::path::PathBuf) -> Self {
        Keychain
    }
    fn entry(id: &str) -> std::result::Result<keyring::Entry, keyring::Error> {
        keyring::Entry::new("app.tally.player", id)
    }
}

#[cfg(windows)]
impl Secrets for Keychain {
    fn get(&self, id: &str) -> Option<String> {
        Self::entry(id).ok()?.get_password().ok()
    }
    fn set(&self, id: &str, secret: &str) -> Result<()> {
        Self::entry(id)
            .and_then(|e| e.set_password(secret))
            .map_err(|e| Error::Account(format!("could not store the password in the system credential store: {e}")))
    }
    fn delete(&self, id: &str) {
        if let Ok(e) = Self::entry(id) {
            let _ = e.delete_credential();
        }
    }
}

#[cfg(not(windows))]
pub struct Keychain {
    dir: std::path::PathBuf,
}

#[cfg(not(windows))]
impl Keychain {
    pub fn new(dir: std::path::PathBuf) -> Self {
        Keychain { dir: dir.join("secrets") }
    }

    /// The id is hex-encoded so it can never escape the folder (no `..`, no separators).
    fn path(&self, id: &str) -> std::path::PathBuf {
        let name: String = id.bytes().map(|b| format!("{b:02x}")).collect();
        self.dir.join(name)
    }
}

#[cfg(not(windows))]
impl Secrets for Keychain {
    fn get(&self, id: &str) -> Option<String> {
        std::fs::read_to_string(self.path(id)).ok()
    }

    fn set(&self, id: &str, secret: &str) -> Result<()> {
        let fail = |e: std::io::Error| Error::Account(format!("could not store the password in the app's private storage: {e}"));
        std::fs::create_dir_all(&self.dir).map_err(fail)?;
        let target = self.path(id);
        let tmp = target.with_extension("tmp");
        std::fs::write(&tmp, secret).map_err(fail)?;
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            let _ = std::fs::set_permissions(&tmp, std::fs::Permissions::from_mode(0o600));
        }
        std::fs::rename(&tmp, &target).map_err(fail)
    }

    fn delete(&self, id: &str) {
        let _ = std::fs::remove_file(self.path(id));
    }
}

#[cfg(all(test, not(windows)))]
mod tests {
    use super::*;

    fn scratch(name: &str) -> std::path::PathBuf {
        let d = std::env::temp_dir().join(format!("tally-secrets-{name}-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&d);
        d
    }

    #[test]
    fn round_trip_overwrite_and_delete() {
        let dir = scratch("rt");
        let k = Keychain::new(dir.clone());
        assert_eq!(k.get("pl1"), None);
        k.set("pl1", "hunter2").unwrap();
        assert_eq!(k.get("pl1").as_deref(), Some("hunter2"));
        k.set("pl1", "changed").unwrap();
        assert_eq!(k.get("pl1").as_deref(), Some("changed"));
        k.delete("pl1");
        assert_eq!(k.get("pl1"), None);
        let _ = std::fs::remove_dir_all(dir);
    }

    #[test]
    fn hostile_ids_stay_inside_the_folder() {
        let dir = scratch("evil");
        let k = Keychain::new(dir.clone());
        k.set("../../escape", "x").unwrap();
        assert_eq!(k.get("../../escape").as_deref(), Some("x"));
        assert!(!dir.join("escape").exists() && !dir.parent().unwrap().join("escape").exists());
        let _ = std::fs::remove_dir_all(dir);
    }

    #[cfg(unix)]
    #[test]
    fn files_are_owner_only() {
        use std::os::unix::fs::PermissionsExt;
        let dir = scratch("perm");
        let k = Keychain::new(dir.clone());
        k.set("a", "b").unwrap();
        let mode = std::fs::metadata(k.path("a")).unwrap().permissions().mode() & 0o777;
        assert_eq!(mode, 0o600);
        let _ = std::fs::remove_dir_all(dir);
    }
}
