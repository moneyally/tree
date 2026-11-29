//! A device identity.
//!
//! Each device has its own signing key and its own leaf in every group, so a
//! stolen or lost device can be removed without touching the others.
//!
//! [`Client::new`] keeps everything in memory. [`Client::create`] and
//! [`Client::open`] keep the identity and all groups in an encrypted database
//! file (see [`crate::storage`]).

use std::path::Path;

use openmls::prelude::{tls_codec::{Deserialize, Serialize}, *};
use openmls_basic_credential::SignatureKeyPair;
use openmls_traits::{crypto::OpenMlsCrypto, storage::StorageProvider as _, OpenMlsProvider};

use crate::{
    error::TreeError,
    group::{Group, MemberId},
    group_settings::{GroupSettings, EXTENSION_TYPE},
    group_state::GroupState,
    provider::TreeProvider,
    storage::{KdfParams, KeySource, Passphrase, StoredProvider},
    DefaultProvider, TREE_CIPHERSUITE,
};

/// One device's identity and its local key store.
pub struct Client<P: OpenMlsProvider = DefaultProvider> {
    pub(crate) name: String,
    pub(crate) provider: P,
    pub(crate) signer: SignatureKeyPair,
    pub(crate) credential: CredentialWithKey,
    pub(crate) ciphersuite: Ciphersuite,
}

impl Client<DefaultProvider> {
    /// New in-memory device identity with the default provider and ciphersuite.
    pub fn new(name: &str) -> Result<Self, TreeError> {
        Self::with_provider(name, DefaultProvider::default(), TREE_CIPHERSUITE)
    }
}

// Keys of the identity record in `tree_meta`.
const META_NAME: &str = "name";
const META_CIPHERSUITE: &str = "ciphersuite";
const META_SIGNATURE_KEY: &str = "signature_public_key";
const META_CREDENTIAL: &str = "credential";

impl Client<StoredProvider> {
    /// Creates a new device identity in a new encrypted database at `path`
    /// (plus the key header `<path>.hdr`). Fails if `path` already exists.
    pub fn create(path: impl AsRef<Path>, passphrase: &str, name: &str) -> Result<Self, TreeError> {
        Self::create_with_key(path, &Passphrase::new(passphrase)?, name, KdfParams::RECOMMENDED)
    }

    /// Reopens the identity stored at `path`.
    /// A wrong passphrase returns [`TreeError::WrongKey`].
    pub fn open(path: impl AsRef<Path>, passphrase: &str) -> Result<Self, TreeError> {
        Self::open_with_key(path, &Passphrase::new(passphrase)?)
    }

    /// [`Client::create`] with any key source (e.g. a hardware-wrapped key)
    /// and explicit Argon2id parameters for the header.
    pub fn create_with_key(
        path: impl AsRef<Path>,
        source: &dyn KeySource,
        name: &str,
        params: KdfParams,
    ) -> Result<Self, TreeError> {
        let path = path.as_ref();
        let provider = StoredProvider::create(path, source, params)?;
        let result = Self::with_provider(name, provider, TREE_CIPHERSUITE).and_then(|client| {
            client.provider.atomically(|| {
                let p = &client.provider;
                p.put_meta(META_NAME, client.name.as_bytes())?;
                p.put_meta(META_CIPHERSUITE, &u16::from(client.ciphersuite).to_be_bytes())?;
                p.put_meta(META_SIGNATURE_KEY, client.signer.public())?;
                let cred = client
                    .credential
                    .credential
                    .tls_serialize_detached()
                    .map_err(|e| TreeError::Malformed(format!("{e:?}")))?;
                p.put_meta(META_CREDENTIAL, &cred)
            })?;
            Ok(client)
        });
        if result.is_err() {
            let _ = std::fs::remove_file(path);
            let _ = std::fs::remove_file(crate::storage::KeyHeader::path_for(path));
        }
        result
    }

    /// [`Client::open`] with any key source.
    pub fn open_with_key(path: impl AsRef<Path>, source: &dyn KeySource) -> Result<Self, TreeError> {
        let provider = StoredProvider::open(path.as_ref(), source)?;

        let name = String::from_utf8(provider.meta(META_NAME)?)
            .map_err(|_| TreeError::Storage("stored name is not UTF-8".into()))?;
        let cs: [u8; 2] = provider
            .meta(META_CIPHERSUITE)?
            .try_into()
            .map_err(|_| TreeError::Storage("stored ciphersuite is damaged".into()))?;
        let ciphersuite = Ciphersuite::try_from(u16::from_be_bytes(cs))
            .map_err(|_| TreeError::UnsupportedCiphersuite)?;
        if !provider.crypto().supported_ciphersuites().contains(&ciphersuite) {
            return Err(TreeError::UnsupportedCiphersuite);
        }
        let public = provider.meta(META_SIGNATURE_KEY)?;
        let signer = SignatureKeyPair::read(provider.storage(), &public, ciphersuite.signature_algorithm())
            .ok_or_else(|| TreeError::Storage("signing key missing".into()))?;
        let credential = Credential::tls_deserialize_exact(provider.meta(META_CREDENTIAL)?)
            .map_err(|e| TreeError::Storage(format!("stored credential is damaged: {e:?}")))?;

        let credential = CredentialWithKey { credential, signature_key: public.into() };
        Ok(Self { name, provider, signer, credential, ciphersuite })
    }

    /// Changes the display name kept on this device (the account's own
    /// profile screen). Like the first name, it never leaves the device by
    /// itself: apps share it inside groups.
    pub fn set_name(&mut self, name: &str) -> Result<(), TreeError> {
        self.provider.put_meta(META_NAME, name.as_bytes())?;
        self.name = name.to_string();
        Ok(())
    }

    /// Ids of all groups this device created or joined, oldest first
    /// (including groups it was later removed from).
    pub fn group_ids(&self) -> Result<Vec<Vec<u8>>, TreeError> {
        self.provider.group_ids()
    }

    /// App data kept in the same encrypted database (contacts, rosters,
    /// server credentials, ...). Keys are free-form text.
    pub fn app_data(&self, key: &str) -> Result<Option<Vec<u8>>, TreeError> {
        self.provider.app(key)
    }

    /// Stores (`Some`) or deletes (`None`) one app data value.
    pub fn set_app_data(&self, key: &str, value: Option<&[u8]>) -> Result<(), TreeError> {
        self.provider.atomically(|| self.provider.put_app(key, value))
    }

    /// Starts a unit of work spanning several calls (receive a message, then
    /// store it in the history): a crash before [`Client::end_batch`] loses
    /// all of it, never half. Always pair with `end_batch`.
    pub fn begin_batch(&self) -> Result<(), TreeError> {
        self.provider.begin_batch()
    }

    /// Ends the unit of work started by [`Client::begin_batch`].
    pub fn end_batch(&self) -> Result<(), TreeError> {
        self.provider.end_batch()
    }

    /// App data keys starting with `prefix`, sorted.
    pub fn app_data_keys(&self, prefix: &str) -> Result<Vec<String>, TreeError> {
        self.provider.app_keys(prefix)
    }

    /// Loads a stored group. Load each group once and keep the [`Group`]:
    /// two live copies of the same group would get out of step.
    pub fn load_group(&self, group_id: &[u8]) -> Result<Group, TreeError> {
        let mls = MlsGroup::load(self.provider.storage(), &GroupId::from_slice(group_id))
            .map_err(crate::storage::storage_err)?
            .ok_or(TreeError::NoSuchGroup)?;
        let state = match self.provider.load_group_state(group_id)? {
            Some(bytes) => GroupState::decode(&bytes)?,
            None => GroupState::default(),
        };
        Ok(Group::new(mls, state))
    }
}

impl<P: TreeProvider> Client<P> {
    /// New device identity with an explicit provider and ciphersuite.
    pub fn with_provider(name: &str, provider: P, ciphersuite: Ciphersuite) -> Result<Self, TreeError> {
        provider
            .crypto()
            .supports(ciphersuite)
            .map_err(|_| TreeError::UnsupportedCiphersuite)?;
        if !provider.crypto().supported_ciphersuites().contains(&ciphersuite) {
            return Err(TreeError::UnsupportedCiphersuite);
        }

        let signer = SignatureKeyPair::new(ciphersuite.signature_algorithm())
            .map_err(|e| TreeError::Identity(format!("{e:?}")))?;
        signer
            .store(provider.storage())
            .map_err(|e| TreeError::Identity(format!("{e:?}")))?;

        // The credential holds only the signature key. The display name stays
        // on the device: key packages are public, so anything in the
        // credential would be readable by the server (F-009).
        let credential = CredentialWithKey {
            credential: BasicCredential::new(signer.to_public_vec()).into(),
            signature_key: signer.to_public_vec().into(),
        };

        Ok(Self { name: name.to_string(), provider, signer, credential, ciphersuite })
    }

    /// The display name chosen at creation. Kept only on this device; apps
    /// share it with group members inside the group.
    pub fn name(&self) -> &str {
        &self.name
    }

    pub fn ciphersuite(&self) -> Ciphersuite {
        self.ciphersuite
    }

    /// Public signature key; shown to contacts as the safety number source.
    pub fn signature_public_key(&self) -> Vec<u8> {
        self.signer.to_public_vec()
    }

    /// This device's member id in every group it is in.
    pub fn member_id(&self) -> MemberId {
        MemberId::of(&self.signer.to_public_vec())
    }

    /// Leaf capabilities: Tree's group-settings extension (PROTOCOL.md 6.11).
    pub(crate) fn capabilities() -> Capabilities {
        Capabilities::builder()
            .extensions(vec![ExtensionType::Unknown(EXTENSION_TYPE), ExtensionType::LastResort])
            .build()
    }

    /// Publishes a fresh one-time key package (uploaded to the server so
    /// others can add this device to a group while it is offline). Its
    /// private part stays in this device's store until it is used.
    pub fn key_package(&self) -> Result<Vec<u8>, TreeError> {
        self.provider.atomically(|| {
            let bundle = KeyPackage::builder()
                .leaf_node_capabilities(Self::capabilities())
                .build(self.ciphersuite, &self.provider, &self.signer, self.credential.clone())
                .map_err(|e| TreeError::Identity(format!("{e:?}")))?;
            bundle
                .key_package()
                .tls_serialize_detached()
                .map_err(|e| TreeError::Malformed(format!("{e:?}")))
        })
    }

    /// Publishes a last-resort key package (RFC 9420 section 16.8): the
    /// server hands it out only when no one-time key package is left, and
    /// may hand it out many times, so filling the store cannot stop others
    /// from adding this device. Its private part is kept after a join; the
    /// caller replaces it from time to time and then calls
    /// [`Client::forget_key_package`] on the old one.
    pub fn last_resort_key_package(&self) -> Result<Vec<u8>, TreeError> {
        self.provider.atomically(|| {
            let bundle = KeyPackage::builder()
                .leaf_node_capabilities(Self::capabilities())
                .mark_as_last_resort()
                .build(self.ciphersuite, &self.provider, &self.signer, self.credential.clone())
                .map_err(|e| TreeError::Identity(format!("{e:?}")))?;
            bundle
                .key_package()
                .tls_serialize_detached()
                .map_err(|e| TreeError::Malformed(format!("{e:?}")))
        })
    }

    /// Checks someone else's key package as [`crate::Group::add`] would
    /// (signature, ciphersuite, basic credential equal to the signature
    /// key) and returns the member id it names and whether it is marked
    /// last-resort.
    pub fn check_key_package(&self, key_package: &[u8]) -> Result<(MemberId, bool), TreeError> {
        let kp = KeyPackageIn::tls_deserialize_exact(key_package)
            .map_err(|e| TreeError::Malformed(format!("{e:?}")))?
            .validate(self.provider.crypto(), ProtocolVersion::Mls10)
            .map_err(|e| TreeError::InvalidKeyPackage(format!("{e:?}")))?;
        if kp.ciphersuite() != self.ciphersuite {
            return Err(TreeError::InvalidKeyPackage("ciphersuite mismatch".into()));
        }
        if !crate::group::credential_is_key(kp.leaf_node()) {
            return Err(TreeError::InvalidKeyPackage("credential must be the signature key (F-009)".into()));
        }
        Ok((MemberId::of(kp.leaf_node().signature_key().as_slice()), kp.last_resort()))
    }

    /// Deletes the private part of one of this device's key packages (given
    /// as published), so a welcome made from it can no longer be opened.
    pub fn forget_key_package(&self, key_package: &[u8]) -> Result<(), TreeError> {
        let kp = KeyPackageIn::tls_deserialize_exact(key_package)
            .map_err(|e| TreeError::Malformed(format!("{e:?}")))?
            .validate(self.provider.crypto(), ProtocolVersion::Mls10)
            .map_err(|e| TreeError::Malformed(format!("{e:?}")))?;
        let r = kp.hash_ref(self.provider.crypto()).map_err(|e| TreeError::Malformed(format!("{e:?}")))?;
        self.provider.atomically(|| {
            self.provider
                .storage()
                .delete_key_package(&r)
                .map_err(|e| TreeError::Storage(format!("{e:?}")))
        })
    }

    /// Starts a new conversation with only this device in it, as its admin.
    pub fn create_group(&self) -> Result<Group, TreeError> {
        self.create_group_with(false)
    }

    /// Starts a private channel (PROTOCOL.md 6.11.2): an end-to-end group
    /// in which only admins post. The flag is fixed for the group's life.
    pub fn create_channel(&self) -> Result<Group, TreeError> {
        self.create_group_with(true)
    }

    fn create_group_with(&self, channel: bool) -> Result<Group, TreeError> {
        let settings = GroupSettings { admins: vec![self.member_id()], owner: Some(self.member_id()), channel, ..Default::default() };
        let config = MlsGroupCreateConfig::builder()
            .ciphersuite(self.ciphersuite)
            .capabilities(Self::capabilities())
            .with_group_context_extensions(Group::settings_extensions(&settings)?)
            .use_ratchet_tree_extension(true)
            .padding_size(Group::PADDING)
            .sender_ratchet_configuration(Group::sender_ratchet())
            .max_past_epochs(Group::PAST_EPOCHS as usize)
            .build();
        self.provider.atomically(|| {
            let mls = MlsGroup::new(&self.provider, &self.signer, &config, self.credential.clone())
                .map_err(crate::error::group_err)?;
            self.provider.remember_group(mls.group_id().as_slice())?;
            Ok(Group::new(mls, GroupState::default()))
        })
    }

    /// Joins a conversation from a welcome message produced by [`Group::add`].
    pub fn join(&self, welcome: &[u8]) -> Result<Group, TreeError> {
        self.join_from(welcome).map(|(g, _)| g)
    }

    /// [`Client::join`], also returning the member that added this device:
    /// the signer of the welcome's group info, as MLS verified it (the
    /// committer of the add). Apps use it where only the adder is trusted
    /// (history for new members).
    pub fn join_from(&self, welcome: &[u8]) -> Result<(Group, MemberId), TreeError> {
        let msg = MlsMessageIn::tls_deserialize_exact(welcome)
            .map_err(|e| TreeError::Malformed(format!("{e:?}")))?;
        let welcome = match msg.extract() {
            MlsMessageBodyIn::Welcome(w) => w,
            _ => return Err(TreeError::Malformed("not a welcome message".into())),
        };
        // The MLS library deletes the matching one-time key package as soon as
        // it finds its reference in the welcome, before anything is decrypted
        // or verified. Keep a copy and put it back if the join fails, so a
        // damaged or forged welcome cannot destroy it (F-006).
        let saved: Vec<(KeyPackageRef, KeyPackageBundle)> = welcome
            .secrets()
            .iter()
            .filter_map(|s| {
                let r = s.new_member();
                let kp = self.provider.storage().key_package(&r).ok().flatten()?;
                Some((r, kp))
            })
            .collect();
        let config = MlsGroupJoinConfig::builder()
            .use_ratchet_tree_extension(true)
            .padding_size(Group::PADDING)
            .sender_ratchet_configuration(Group::sender_ratchet())
            .max_past_epochs(Group::PAST_EPOCHS as usize)
            .build();
        self.provider.atomically(|| {
            let result = (|| {
                let builder = StagedWelcome::build_from_welcome(&self.provider, &config, welcome)
                    .map_err(crate::error::group_err)?;
                let group_id = builder.processed_welcome().unverified_group_info().group_id().clone();
                // A welcome never replaces a group we are still in. A stored copy
                // of a group we were removed from is replaced (we are being added
                // back), but only after the welcome has been fully verified.
                let old = MlsGroup::load(self.provider.storage(), &group_id)
                    .map_err(crate::storage::storage_err)?;
                let builder = match &old {
                    Some(g) if g.is_active() => {
                        return Err(TreeError::Group("already a member of this group".into()))
                    }
                    Some(_) => builder.replace_old_group(),
                    None => builder,
                };
                let staged = builder.build().map_err(crate::error::group_err)?;
                let adder = MemberId::of(
                    staged.welcome_sender().map_err(|e| TreeError::Group(format!("{e:?}")))?.signature_key().as_slice(),
                );
                if let Some(mut old) = old {
                    old.delete(self.provider.storage()).map_err(crate::storage::storage_err)?;
                }
                let mls = staged.into_group(&self.provider).map_err(crate::error::group_err)?;
                self.provider.remember_group(mls.group_id().as_slice())?;
                // Replace the key from the one-time key package soon.
                let state = GroupState { should_refresh: true, ..GroupState::default() };
                self.provider.save_group_state(mls.group_id().as_slice(), &state.encode())?;
                Ok((Group::new(mls, state), adder))
            })();
            if result.is_err() {
                // F-006: put back the one-time key package a failed join consumed.
                for (r, kp) in &saved {
                    let _ = self.provider.storage().write_key_package(r, kp);
                }
            }
            result
        })
    }
}
