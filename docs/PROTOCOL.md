# Tree Protocol v1

Status: draft for stage 1, 2026-10-01. Not audited.

This document specifies what a Tree client and a Tree server must do so that
two independent implementations interoperate and are equally secure. It also
states, as numbered claims, what security Tree v1 is meant to provide, under
which assumptions, and what it does not provide.

Conventions:

- MUST, MUST NOT, SHOULD, SHOULD NOT and MAY are used as in RFC 2119 / RFC 8174.
- "RFC 9420 §x" refers to sections of the MLS protocol specification.
- **(in progress)** marks behaviour that this specification requires but that
  the code on `main` does not implement yet. The text next to the marker says
  what `main` does today. Everything not marked is implemented on `main`.
- Byte strings are written in hex (`0x01`); `||` is concatenation; integers
  are big-endian unless stated otherwise; `"text"` means the UTF-8 bytes of
  the text without a terminating zero.

Related documents: [THREAT_MODEL.md](THREAT_MODEL.md) (adversaries and local
storage), [RECOVERY_THREAT_MODEL.md](RECOVERY_THREAT_MODEL.md) (account
recovery), [SERVER_API.md](SERVER_API.md) (HTTP API),
[SECURITY_FINDINGS.md](SECURITY_FINDINGS.md) (known issues),
[`formal/`](../formal/README.md) (machine-checked models).

---

## 1. Layering decision

**Tree v1 is MLS (RFC 9420) with one fixed post-quantum hybrid ciphersuite.
MLS's key schedule, TreeKEM and secret tree are Tree's ratchet. Tree defines
no ratchet, no key exchange and no key-derivation chain of its own.**

```
 application content (text, media keys, receipts, ...)
 ─────────────────────────────────────────────────────
 MLS PrivateMessage (RFC 9420 §6.3)        ← confidentiality, sender
   key schedule (§8), secret tree (§9),       authentication, forward
   TreeKEM (§7), hybrid KEM via HPKE          secrecy, post-compromise
 ─────────────────────────────────────────────────────  security
 Tree outer envelope (section 4)           ← drops non-member input before
                                             MLS touches any key
 ─────────────────────────────────────────────────────
 Tree server API: request signatures,      ← availability, abuse limits,
   commit ordering, mailboxes (sections 5-8)  ordering; never confidentiality
 ─────────────────────────────────────────────────────
 TLS 1.3
```

What Tree adds on top of MLS is limited to the following, each built from a
standard primitive used in its standard way:

| Addition | Construction | Purpose |
| --- | --- | --- |
| Outer envelope seal | HMAC-SHA-256 keyed by an MLS exporter secret (RFC 9420 §8.5) | reject non-member input before MLS consumes keys (finding F-001) |
| Commit ordering | server accepts the first commit per (group, epoch) | one linear epoch history (RFC 9420 §14) |
| Server request authentication | Ed25519 signature over a fixed signing string | protect server resources and mailboxes |
| Signup proof of work | SHA-256 with leading zero bits | make mass signup expensive |
| Local storage key | Argon2id (RFC 9106) + SQLCipher | protect the device database at rest |

None of these provides message confidentiality. If every Tree addition were
removed, message confidentiality and authenticity would still rest entirely
on MLS.

Earlier internal drafts described a separate "triple hybrid" key exchange
(ML-KEM + HQC + X25519, prototyped only in a Python model) alongside MLS, with
its own root/epoch/chain keys. **That layer is not part of Tree v1** and
there is no second key hierarchy next to MLS. Section 3 explains the decision
on HQC.

---

## 2. Ciphersuite

### 2.1 Mandatory ciphersuite

| Item | Value |
| --- | --- |
| Name | `MLS_128_MLKEM768X25519_AES256GCM_SHA384_Ed25519` |
| Code point | `0x004E` (provisional, IETF draft `draft-ietf-mls-pq-ciphersuites`) |
| KEM (HPKE) | ML-KEM-768 + X25519 hybrid, X-Wing construction (`draft-connolly-cfrg-xwing-kem`, HPKE KEM id `0x004D`, draft-06 as implemented by the library) |
| AEAD | AES-256-GCM |
| Hash / KDF | SHA-384 / HKDF-SHA384 |
| Signature | Ed25519 |
| Library | OpenMLS 0.9 with the `draft-ietf-mls-pq-ciphersuites` feature; crypto provider `openmls_rust_crypto` 0.6 (RustCrypto `x-wing` / `ml-kem` crates) |

Rules:

- A client MUST create every group with this ciphersuite.
- A client MUST refuse a key package whose ciphersuite differs from the
  group's (checked in `Group::add`; test `ciphersuite_downgrade_rejected`).
- A client MUST refuse to open stored state whose recorded ciphersuite its
  provider does not support (`Client::open_with_key`).
- The ciphersuite of a group never changes. Changing it requires a new group
  (ReInit commits are rejected, section 6.4).
- Because the code point is provisional, a future final RFC may assign a
  different number. Tree will then define Tree v2 with the final code point;
  v1 and v2 groups do not mix. A client MUST NOT reinterpret `0x004E` if its
  meaning changes in a later draft.

### 2.2 Tested alternative

`MLS_256_XWING_CHACHA20POLY1305_SHA256_Ed25519` (`0x004D`) on the libcrux
provider (`openmls_libcrux_crypto` 0.4) uses the **same X-Wing KEM** with
ChaCha20-Poly1305 and SHA-256. It is exercised by the test
`xwing_suite_on_libcrux_works`. It is not used by Tree v1. The libcrux
provider does not offer `0x004E` in the version used. Which provider ships at
stage 1 is open question Q1 (section 12).

### 2.3 Classical fallback

Building `tree-core` without the `pq` feature selects
`MLS_128_DHKEMX25519_CHACHA20POLY1305_SHA256_Ed25519`. Such a build is **not
Tree v1** and cannot join v1 groups (key packages are refused for ciphersuite
mismatch). Release builds MUST enable `pq`.

### 2.4 Signatures are classical

All MLS signatures (leaf nodes, key packages, message framing) use Ed25519.
Tree v1 authentication is therefore **not** post-quantum: a future quantum
adversary could forge signatures. This does not let it decrypt recorded
traffic (confidentiality rests on the hybrid KEM), but it would allow active
impersonation once such an adversary exists. See claim C8 and section 3.2.

---

## 3. What is deliberately not in v1

### 3.1 Third KEM (HQC): not in v1

Decision: Tree v1 uses ML-KEM-768 + X25519 only. HQC is not used anywhere.

Reasons:

1. **No standard way to combine it with MLS.** No MLS ciphersuite, final or
   draft, includes HQC. Adding it would require Tree to define its own
   three-way KEM combiner and its own ciphersuite, i.e. a home-made protocol
   construction (hard rule 1). The security of the X-Wing combiner rests on a
   published analysis; a Tree-defined three-way combiner would have none.
2. **No audited implementation in the stack.** HQC was selected by NIST in
   2025 for standardisation; there is no final FIPS standard yet, and neither
   MLS provider used by Tree implements it.
3. **More attack surface.** Timing side channels have been published against
   HQC implementations (for example key recovery through rejection-sampling
   timing). Every extra primitive is extra code that must be constant-time,
   verified and audited. Three-way hybrids are not automatically stronger
   than two-way ones in a real implementation.
4. **Size.** HQC-192 ciphertexts are about 9 KB (8,978 bytes measured in the
   earlier Python prototype; a triple ciphertext was 10,110 bytes, against
   1,088 bytes for ML-KEM-768 alone). In MLS every commit carries one HPKE
   ciphertext per node in the copath resolution (about log2(n) for a group
   of n members) and every tree node carries a public key, so commits would
   grow roughly tenfold and key packages several-fold.
5. **Limited benefit.** HQC would only help if both ML-KEM-768 and X25519
   were broken at the same time. Against a quantum adversary X25519 is
   already assumed broken, so the third KEM only hedges against a break of
   module lattices (ML-KEM). That is a real but speculative risk, and it is
   better addressed by switching ciphersuite when needed (MLS supports this
   through new groups) than by carrying the cost in every commit.

HQC (or another non-lattice KEM) will be reconsidered when **all** of the
following hold, or when the last one holds alone:

- HQC is published as a final NIST standard;
- an IETF document (CFRG or MLS working group) defines an HPKE KEM or MLS
  ciphersuite that includes it, with a published security analysis of the
  combiner;
- an implementation with independent review of constant-time behaviour is
  available in the Rust stack and supported by the MLS library;
- or: significant published cryptanalytic progress against ML-KEM.

If adopted, it will be a new MLS ciphersuite (Tree v2 groups), never a
separate layer next to MLS.

### 3.2 SLH-DSA root identity: not in v1

Status: **not implemented and not part of v1 MLS credentials.** v1 uses
`BasicCredential` with the device's Ed25519 key; there is no account-level
root key.

Possible later design (stage 4 or later, needs its own specification and
review): a long-term SLH-DSA (FIPS 205) identity key per account that signs
("certifies") each device's MLS signature key, with the certificate carried
in an MLS credential type other than `BasicCredential`. That would give a
post-quantum, hash-based anchor for "these devices belong to the same
person", which v1 does not have. Open points: credential format, revocation,
SLH-DSA signing cost (about 1.6 s per signature in the earlier prototype, so
only on device addition), and how it interacts with key transparency.
Separately, the MLS library already offers ciphersuites with ML-DSA
signatures (for example `0x0052`, ML-KEM-768+X25519 with ML-DSA-44); moving
to such a suite is the simpler path to post-quantum authentication and would
be a Tree v2 decision.

### 3.3 Deniability

Not provided. MLS messages carry the sender's signature, so a member who
leaks a message can prove it is genuine.

---

## 4. Outer envelope seal

### 4.1 Format

Every MLS message that Tree sends to existing group members (application
messages and commits) is wrapped as:

```
envelope = 0x01 || tag || mls_bytes
  0x01      1 byte, envelope version 1
  tag       32 bytes
  mls_bytes the complete TLS-serialised MLSMessage (RFC 9420 §6),
            wire_format = mls_private_message (0x0002)
```

Welcome messages are **not** sealed (the new member has no exporter secret
yet). They are sent as the bare TLS-serialised `MLSMessage` with
`wire_format = mls_welcome (0x0003)`. Because an `MLSMessage` starts with the
protocol version `0x0001`, its first byte is `0x00`, so a receiver and the
server can tell a welcome (`0x00…`) from an envelope (`0x01…`) by the first
byte.

### 4.2 Key and tag

For the epoch `e` in which the message was created:

```
K_e = MLS-Exporter("tree/envelope/v1", group_id, 32)          (RFC 9420 §8.5)
    = ExpandWithLabel(DeriveSecret(exporter_secret_e, "tree/envelope/v1"),
                      "exported", Hash(group_id), 32)
tag = HMAC-SHA-256(K_e, mls_bytes)                            (full 32 bytes)
```

- `Hash` is the ciphersuite hash (SHA-384); `ExpandWithLabel` and
  `DeriveSecret` are as in RFC 9420 §8 (label prefix `"MLS 1.0 "`).
- `group_id` is the raw MLS group id (16 random bytes for groups created by
  Tree).
- The HMAC input is the **entire** `mls_bytes`, including the cleartext
  header (group id, epoch, content type, authenticated data).
- A commit is sealed with the key of the epoch it was **created** in (the
  epoch every receiver still holds), not the epoch it creates.

### 4.3 Check-before-MLS rule

A receiver MUST verify the seal before passing `mls_bytes` to MLS, and MUST
NOT write any state if the check fails:

1. If `len(envelope) < 33` or `envelope[0] != 0x01`: reject (malformed).
2. Compute the expected tag under each envelope key the receiver holds for
   this group: current epoch `N`, then `N-1`, `N-2` (section 6.2). Compare in
   constant time over all 32 bytes.
3. If no key matches: reject, or hold the envelope for a later retry
   (section 6.7). Nothing has been consumed.
4. If key `K_e` matches: parse `mls_bytes` exactly (no trailing bytes). The
   `PrivateMessage.group_id` MUST equal this group's id and
   `PrivateMessage.epoch` MUST equal `e`; otherwise reject.
5. Only then hand the message to MLS.

On `main`: all steps are implemented; in step 3 the envelope is rejected
(holding it for a retry is **(in progress)**, section 6.7). Step 4 also
requires `wire_format = mls_private_message`.

### 4.4 Why

OpenMLS deletes a message's generation key when it looks it up, before the
AEAD tag has been verified. A modified copy that arrived before the genuine
message therefore made the genuine one undecryptable (finding F-001). The
seal ensures that only someone who knows the epoch's exporter secret, i.e. a
member of that epoch, can make MLS consume a key. It also keeps arbitrary
bytes away from the MLS parser.

The seal authenticates **group membership in an epoch**, not the sender: any
member of epoch `e` can seal anything for epoch `e`. Sender authentication is
MLS's job (claim C3). A member, or a removed member during the past-epoch
window, can still burn keys (claim C11).

Machine-checked: `formal/envelope_seal.pv` (claim C1).

---

## 5. Identities, members and key packages

### 5.1 Device identity

Each device has:

- an **MLS signature key** (Ed25519), stored in the encrypted database; it
  signs the device's key packages, leaf nodes and MLS messages;
- a separate **server authentication key** (Ed25519) used only for HTTP
  request signatures (section 8). The server does not know the MLS key and
  the MLS layer does not know the server key.

The MLS credential is a `BasicCredential` whose identity bytes are exactly
the device's MLS signature public key. It carries **no display name**: key
packages are public and stored on the server, so anything in the credential
is readable by the server (finding F-009). A client MUST refuse a key package
whose credential is anything else (`Group::add`), and MUST reject a commit
that adds one (section 6.4). Display names travel only inside the group,
end-to-end encrypted, as application payloads ([APP_PROTOCOL.md](APP_PROTOCOL.md)).
They are not authenticated beyond "this member says so" and MUST NOT be used
for any security decision (F-008).

### 5.2 Member id

Members are identified by a value derived from their MLS signature key:

```
member_id = SHA-256("tree/member-id/v1" || signature_key)
```

where `signature_key` is the raw `LeafNode.signature_key` bytes (32 bytes for
Ed25519). RFC 9420 §7.3 requires signature keys to be unique among the
leaves of a group, so member ids are unique in a group.

Rules: `Incoming::Message` reports the sender's `member_id`; `Group::remove`
takes member ids, several in one commit (all devices of a person);
`Group::members` returns member ids; the app shows names (learned inside the
group) only next to a member id and flags two members using the same name. The safety number
a user compares out of band is derived from the member ids of a person's
devices (section 5.4).

For an application message of a past epoch (section 6.2) the sender's
member id is taken from the members of **that** epoch, which the receiver
keeps together with the epoch's envelope key: a leaf index may belong to a
different member in the current epoch.

### 5.3 Key packages

- Format: the TLS-serialised `KeyPackage` struct (RFC 9420 §10), **not**
  wrapped in an `MLSMessage`.
- Content: ciphersuite `0x004E`, `BasicCredential` holding the signature
  key (no name), the device's MLS signature key, a fresh HPKE init key, lifetime `not_before = now - 1 h`,
  `not_after = now + 84 days` (library default).
- One-time use: each key package is used for at most one add.
- Upload: at most 100 per request, 16 KiB each, 200 stored per device
  (server limits, [SERVER_API.md](SERVER_API.md)). The client keeps 20 on
  the server and uploads 20 more when `GET /v1/keypackages/count` is below
  10: at sign-up, after joining a group, and during sync at most once an
  hour (others may have claimed some meanwhile).
- Last resort (RFC 9420 §16.8): each device also keeps one key package with
  the `last_resort` extension on the server (`PUT
  /v1/keypackages/last-resort`). The server hands it out only when the
  device has no one-time key package left, and keeps it, so claiming all
  one-time key packages (claims cost 5 rate tokens) cannot stop others from
  adding the device. Its private part is not deleted on join, so welcomes to
  it lose some forward secrecy until it is replaced: the client replaces it
  every 7 days and then deletes the private part of the one before the
  previous one (the previous one stays for welcomes still on their way).
- Claim: `POST /v1/keypackages/claim` returns one key package per device of
  an account and deletes it in the same statement, oldest first; for a
  device without one, its last-resort key package (`last_resort: true`).
- Validation by the adder (RFC 9420 §10.1, done by `KeyPackageIn::validate`):
  signatures, lifetime, protocol version, `init_key != encryption_key`,
  extension support; plus Tree's ciphersuite check. The adder SHOULD also
  check that the key package's signature key is the one it expects for that
  contact (pinned or verified) and warn on change (`user.key_change_warning`
  is always on): the client pins each contact's device keys at the first
  add and reports a change as `KeyChanged`.
- Joining: the library deletes the private part of a key package as soon as
  it finds its reference in a welcome, before verifying the welcome. Tree
  keeps a copy and writes it back if the join fails (finding F-006, fixed).
- Expiry: a device MUST NOT use expired key packages and SHOULD delete the
  private parts of its own expired key packages **(in progress)**.
- After a suspected compromise a device MUST treat all of its unused key
  packages as exposed: their private init keys let an attacker read welcomes
  sent to them. There is no API yet to delete one's own key packages on the
  server short of removing the device (open question Q6).

The server cannot check key packages (it does not parse them) and does not
bind them to the uploading device's identity beyond the upload request
signature. A malicious server can hand out key packages it generated. This is
only detected by comparing safety numbers or, later, by key transparency
(stage 4). See claim C3.

### 5.4 Safety numbers

What two people compare out of band. A person is the set of their devices'
member ids. Per side:

```
fingerprint = SHA-256("tree/safety-number/v1" || uint32 n || member_id_1 || ... || member_id_n)
              (member ids sorted, duplicates removed)
digits      = for each of the first 6 five-byte chunks of fingerprint:
              (chunk as a 40-bit big-endian integer) mod 100000, as 5 digits
```

The safety number is the two 30-digit strings, the smaller first, as 12
groups of 5 digits; both people see the same 60 digits. The QR code is
`0x01 || fingerprint(shower) || fingerprint(scanner)`; the scanner checks that
the second half is its own fingerprint and the first the one it holds for the
contact (`crates/tree-core/src/safety.rs`). About 100 bits per side: a
substituted key would have to match 30 decimal digits.

Pinning (`tree-client`): a device is *pinned* for an account only when
(a) the server named it in a key-package claim this device made (inviting
the account, or `confirm_contact`), (b) it came with the account data of a
confirmed device link (8.11), or (c) the user verified a safety number that
covers it. The first set the server names is pinned as it is (trust on first
use of the server's answer); any later member id not seen before for that
account raises a key-change warning (`user.key_change_warning`, permanently
on) and clears "verified". A member id that only a group roster claimed is
recorded but stays *unconfirmed*, whether or not the account had pinned
devices before: it is part of the safety number (so comparing it confirms
or exposes it), is warned about for a known account, and never counts as
the contact (requests, `user.group_add`, auto-download, photo visibility:
APP_PROTOCOL.md 5, F-018, F-021). A contact with no pinned device (added by
hand or by username link) vouches for nobody. Roster account labels never
make a device one of this account's own (only `own/members` from a device
link does), never relabel a member, and do not escape a block (F-022).
Key transparency (stage 4) removes the first-use gap of (a). Today a person's side contains only the devices the other side has
seen; with several devices per person (stage 3) the safety number changes
whenever a device is added, which is the intended warning.

---

## 6. Groups

### 6.1 Group creation

`MlsGroupCreateConfig`:

| Setting | Value |
| --- | --- |
| ciphersuite | `0x004E` |
| wire format policy | pure ciphertext (library default): all application messages, proposals and commits are `PrivateMessage` |
| ratchet tree extension | on: the welcome carries the ratchet tree (RFC 9420 §12.4.3.3) |
| padding size | 256 (section 6.8) |
| sender ratchet | out-of-order tolerance 32, maximum forward distance 1000 |
| past epochs | 2 |
| resumption PSKs kept | 0 (library default) |
| group id | 16 random bytes (library default) |

A one-to-one chat is a two-member group; there is no separate 1:1 protocol.

### 6.2 Parameters

| Parameter | Value | Meaning |
| --- | --- | --- |
| Out-of-order window | 32 | keys up to 32 generations behind a sender's ratchet head are kept; in practice the 31 messages before the newest one received from that sender can still arrive late |
| Maximum forward distance | 1000 | a receiver derives keys at most 1000 generations ahead of the head; a message further ahead is rejected |
| Past-epoch window | 2 | application messages of epochs `N-1` and `N-2` are still decrypted after the receiver moved to `N`; commits never (section 6.6) |
| Padding | 256 bytes | see section 6.8 |
| Key refresh cadence | at least every 24 h of activity, and on suspicion | see section 6.9 |
| Envelope keys kept | `N`, `N-1`, `N-2` | see section 4.3 |

Cost of the past-epoch window: the secrets that decrypt epoch `N` stay on the
device until it reaches `N+3` instead of being deleted at `N+1`, so a device
compromise exposes not-yet-read messages of up to three epochs (claim C4).
Two epochs cover a message in flight while one or two commits pass, which is
the normal case with server ordering; a longer window would only widen that
exposure.

### 6.3 Key derivation and deletion (by reference)

Tree uses MLS's derivations unchanged:

- epoch secrets: RFC 9420 §8 (`init_secret`, `commit_secret` from the
  UpdatePath, `joiner_secret`, `epoch_secret`, and the secrets derived from
  it: `sender_data_secret`, `encryption_secret`, `exporter_secret`,
  `external_secret`, `confirmation_key`, `membership_key`,
  `resumption_psk`, `epoch_authenticator`, next `init_secret`);
- per-sender message keys: secret tree, RFC 9420 §9 and §9.1 (separate
  application and handshake ratchets per leaf);
- exporter: RFC 9420 §8.5 (used only for the envelope key);
- epoch authenticator: RFC 9420 §8.7 (shown as the group verification code).

Deletion schedule (RFC 9420 §9.2 plus Tree parameters):

1. A message key and nonce are deleted as soon as the message has been
   encrypted or decrypted. A secret-tree node is deleted once both children
   are derived; a ratchet secret is deleted once the next one is derived.
2. Keys for skipped generations are kept only inside the out-of-order
   window (32) and only for the current and retained past epochs.
3. When a commit moves the device from epoch `N` to `N+1`, the epoch secrets
   of `N` are deleted, except: the secret tree state needed to decrypt
   application messages of `N` is kept while `N` is inside the past-epoch
   window, and Tree keeps the 32-byte envelope key `K_N` for the same time
   (not the exporter secret). When `N` leaves the window (the device reaches
   `N+3`), both are deleted.
4. Tree's own records of sent envelopes (for echo recognition, section 6.6)
   are hashes only and are deleted with the epoch.
5. Deleted rows are overwritten inside the database file (`secure_delete`).
   Copies that flash storage keeps outside the file are encrypted with the
   database key (see [THREAT_MODEL.md](THREAT_MODEL.md)).
6. Message plaintext history kept by the app is **not** covered by this
   schedule: whatever the app stores is exposed if the database is opened.
   Forward secrecy protects messages in transit and key material, not the
   app's own history (disappearing messages are a separate feature).

### 6.4 Allowed commits

Every Tree commit is created by the committer for itself, with its proposals
inline. Allowed commit contents in v1:

| Content | Allowed |
| --- | --- |
| inline Add proposals | yes, if the added credential is the signature key (section 5.1) |
| inline Remove proposals (not of the committer itself) | yes, by an admin (section 6.11) |
| GroupContextExtensions with exactly Tree's settings (section 6.11) | yes, by an admin |
| UpdatePath | required, except in a commit that contains only Add proposals (RFC 9420 §12.4 allows that). Tree's own adds carry **no** UpdatePath (`add_members_without_update`: 3 KB instead of 30 KB to 2.3 MB at 2,000 leaves, [BENCHMARKS.md](BENCHMARKS.md)); its removes and key refreshes always carry one |
| proposals by reference | no |
| Update proposals | no (key refresh is a commit with an UpdatePath and no proposals) |
| PreSharedKey, ReInit, ExternalInit, other GroupContextExtensions, custom proposals | no |
| external commits / external senders | no |

A receiver MUST reject a commit that violates this table, after MLS has
staged it and before merging it (`check_commit` in `group.rs`). A commit
whose committer is not a member (external commit) is rejected as well.

Because an add carries no UpdatePath, it does not refresh the adder's own
keys; its next key refresh does (section 6.9).

Any member may add members while `chat.member_adds` is applied (the
default); released, only admins and members whose role has `add` may
(section 6.11.1). Only admins may remove others or change the group
settings (section 6.11).

### 6.5 Proposals from others

A receiver MUST reject standalone proposal messages (`content_type =
proposal`) and external join proposals, and MUST NOT store them. The server
MUST refuse them as well (section 7.4). Reason: finding F-007 (a member could
get changes committed in an honest member's name, and a commit arriving
before the proposal it references was lost).

Consequence: a member cannot leave by proposing its own removal. In v1 a
leaving device sends an application-level leave request and deletes its
group state; any remaining member then commits the Remove. Until then the
leaving device's leaf stays in the tree (it no longer holds any group
secrets, so this does not affect confidentiality unless an attacker had
copied its state earlier).

A leaving device: Tree v1 has no leave call in the core. The app sends an
ordinary application message that its peers' apps understand as a leave
request, then stops using the group; a remaining member's app calls
`Group::remove` with the leaving device's member id. A self-remove without
proposals is open question Q9.

### 6.6 Receiving

For each envelope taken from the mailbox, in mailbox order (all steps are
implemented on `main` except the "already processed" set in step 2):

1. If the first byte is `0x00`: welcome path (`Client::join`).
2. Duplicate check: if `SHA-256(envelope)` equals the hash of this device's
   pending commit, the server accepted it: merge it and return
   `OwnCommitMerged` (section 7.1 step 6). If it is in the set of commit
   envelopes this device has itself merged and still retains (epochs `N`,
   `N-1`, `N-2`), return `OwnEcho` without processing. Own application
   messages are recognised by MLS (sender = own leaf) and also give
   `OwnEcho`. If it is in the set of envelopes already processed,
   acknowledge and ignore **(in progress: no such set; a replayed
   application message is rejected by MLS, a replayed commit by the epoch
   rule in step 4)**.
3. Seal check, section 4.3. The matching key identifies the epoch `e`.
4. By `content_type`:
   - application: decrypt with MLS if `e ∈ {N, N-1, N-2}`;
   - commit: only if `e == N`; MLS stages and verifies it; Tree checks
     section 6.4; then merge. If this device has a pending commit of its own
     for epoch `N` and the incoming commit differs, discard the pending commit
     first (section 7.1, step 6);
   - proposal: reject (section 6.5).
5. Persist the new state in one transaction, then acknowledge the mailbox
   message. A failed message is acknowledged too, unless it is held for retry
   (section 6.7).

A message from a member removed in epoch `N+1`, sent while it was still a
member of `N`, is a valid epoch-`N` message and is accepted inside the
past-epoch window.

### 6.7 Messages from a future epoch

An envelope sealed with `K_{N+1}` that arrives before the commit creating
`N+1` fails the seal check and has consumed nothing. With an honest server
this does not normally happen: an accepted commit (and its welcome) is
inserted into every recipient's mailbox before any message of the new epoch
can be sent, and mailboxes are delivered in insertion order. As a safety net
the client holds such envelopes (and envelopes for an unknown group id, for
a device waiting for its welcome) and retries them after each merged commit
or join: at most 32 per group id and 256 in all. Anyone who knows the
device id can send envelopes for made-up group ids, so a full store never
evicts an older held envelope for a newer one (F-035): when full, envelopes
held longer than a day go first, and otherwise the new one is dropped.
Residual: a sender that keeps the store full delays new genuine envelopes
for unknown groups (they are dropped, not held), never ones already held.

### 6.8 Padding

MLS pads the `PrivateMessageContent` with zero bytes (RFC 9420 §6.3.1,
§15.1) so that

```
(len(content and signature encoding) + len(padding) + 16) mod 256 == 0
```

where 16 is the AES-GCM tag length; that is, the AEAD ciphertext length is a
multiple of 256 bytes (OpenMLS `padding_size(256)`). The cleartext
`PrivateMessage` header and the encrypted sender data are not padded.

`authenticated_data` (sent in clear) MUST be empty in v1. Receivers SHOULD
reject a non-empty value; `main` rejects it on application messages.

### 6.9 Key refresh

`Group::refresh_keys` commits an UpdatePath with no proposals: the device
gets a fresh leaf HPKE key and fresh path secrets. It keeps its signature key
and credential.

- A device SHOULD refresh its keys in a group at least once every 24 hours
  in which the group had traffic, and MUST refresh in every group after a
  suspected compromise, after restoring from backup or recovery, and after
  re-installation. Implemented in `crates/tree-client/src/refresh.rs`: a
  device refreshes during `sync` once 24 hours passed since its last
  refresh and the group had traffic since; `refresh_all` refreshes every
  group at once; removes and settings changes count as refreshes.
- A device that has just joined SHOULD refresh its keys soon: its leaf key
  came from a one-time key package that waited on the server. The core sets
  `Group::should_refresh_keys` on join and clears it with the device's first
  merged commit that carries an UpdatePath. The client refreshes after a
  random delay of 1 to 10 minutes, so the first refreshes of a freshly
  built large group are staggered ([BENCHMARKS.md](BENCHMARKS.md)).
- A refresh does **not** replace the signature key. Recovering from a
  compromised signature key requires removing the device and adding a new
  device identity (claim C5).
- A remove by a device also refreshes that device's own path (it carries an
  UpdatePath); an add does not.

### 6.10 Verification code

`Group::verification_code` returns the epoch authenticator (RFC 9420 §8.7).
Two members who see the same value are in the same epoch with the same group
state. It changes every epoch and is not an identity check. The identity
check is the safety number (section 5.4).

### 6.11 Admins and group settings

The group settings are one MLS group-context extension, so every member
holds the same value, every commit's transcript covers it, and the server
never sees it:

| Item | Value |
| --- | --- |
| Extension type | `0xF2E0` (RFC 9420 §17.3 private-use range) |
| Content | JSON: `admins` (member ids, hex), optional `name` (at most 128 characters), optional `features` (chat-scope key -> `{applied, option}`); optional since Wave 3: `roles`, `member_roles`, `restricted`, `community` (section 6.11.1) |
| Size | at most 16 KiB |
| Required capabilities | the group context also carries RequiredCapabilities naming `0xF2E0`, so every added device must support it (Tree key packages declare it) |

Rules every receiver checks before merging a commit, judged by the settings
**before** the commit:

1. A commit with a GroupContextExtensions proposal or any Remove proposal must
   come from an admin.
2. A new group context must hold exactly the RequiredCapabilities extension
   (naming only `0xF2E0`) and the settings.
3. The settings after the commit must name at least one admin who is a
   member after the commit, only `chat.*` feature keys, and a name of at most
   128 characters.
4. No feature entry may contradict a permanent lock (`chat.e2e` released,
   `chat.private_to_public` applied). An option that does not fit the
   feature's option format (table below) is not a reason to refuse: a newer
   client may know more values, and refusing a commit the others accept
   would split the group. Such an option reads as the default. A device
   never writes one itself (`check_own`).

The creator is the first admin. Admins appoint and drop admins, rename the
group and apply or release chat features (checked against the feature
registry: permanent locks such as `chat.e2e` cannot be released; an honest
client never writes a locked key at all). An admin who is removed drops out
of the admin list automatically. A leave request (section 6.5) is carried
out by an admin. Reading the settings also drops any entry that contradicts
a permanent lock (a group joined with one in its first settings, which no
commit check saw): a locked key always has its locked value.

Feature options, one table for every scope (`option_format` in
`crates/tree-core/src/features.rs`; applying anything else returns
`INVALID_OPTION` with the accepted format):

| Key | Option | Without an option |
| --- | --- | --- |
| `chat.disappearing` | duration, 1 s to 365 days | `1d` is stored |
| `chat.edit`, `chat.delete_for_all` | duration, 1 s to 30 days | 24 hours |
| `chat.mention_all` | `admins` or `all` | `admins` |
| `user.group_add` | `contacts` or `nobody` | `contacts` |
| `user.app_lock` | `passphrase`, `pin` or `bio` | `passphrase` |
| `user.storage_clean` | duration, 1 s to 365 days (the apps offer `30d`, `90d`, `365d`) | `90d` is stored |
| `user.profile_photo_visibility` | `chats` (everyone in my chats), `contacts` or `nobody` | `chats` |
| `chat.topics` | `admins` or `all` (who creates topics) | `admins` |
| `chat.welcome` | a text of 1 to 500 characters (no control characters but line breaks) | none (no text shown) |
| `chat.history_share` | a whole number, 25 to 100 (messages) | `50` is stored |
| `chat.slow_mode` | duration, 10 s to 1 h | `30s` is stored |
| every other standard feature (also `user.drafts`, `user.unarchive_on_message`, `user.username_link`, the rich-chat keys below) | none | |

Rich-chat keys (Wave 2 part B, [APP_PROTOCOL.md](APP_PROTOCOL.md) 8), each
with apply and release, enforced by the sender and every receiver:

| Key | Scope | Default | Effect |
| --- | --- | --- | --- |
| `chat.stickers` | chat (admins) | applied | stickers and custom emoji reactions |
| `chat.gifs` | chat (admins) | applied | GIFs found through the relay (files flagged `gif`) |
| `chat.location` | chat (admins) | applied | places and live locations |
| `chat.events` | chat (admins) | applied | events with replies |
| `chat.video_notes` | chat (admins) | applied | round video notes (files flagged `video_note`) |
| `chat.allow_per_chat_profiles` | chat (admins) | applied | members may show a name / photo for this chat only |
| `user.profile_photo_visibility` | user | applied, `chats` | which chats get the profile photo; released = nobody |
| `user.per_chat_profile` | user | released | this user may set a name / photo for one chat |
| `server.gif_relay` | server (operator) | released | GIF search relay (also needs `GIF_PROVIDER_URL`), 8.12 |
| `server.map_relay` | server (operator) | released | map tile relay (also needs `MAP_TILE_URL`), 8.12 |

Mute durations are not a feature option: muting is a per-chat action
(1 hour, 8 hours, 1 week or until unmuted, APP_PROTOCOL.md 6.1).

A duration is whole seconds (`90`) or a whole number with one unit `s`, `m`,
`h`, `d`, `w` (`30m`, `1d`, `2w`). The apps offer a few values per key
(`option_choices`).

Wave 2 part A adds the chat keys `chat.pins`, `chat.polls`,
`chat.forwarding` and `chat.export` (all applied by default, no option)
and the user key `user.storage_clean` (released by default). What they do
is in [APP_PROTOCOL.md](APP_PROTOCOL.md) 3 and 6.2; none of them needs the
server, which learns nothing new (pins, polls, votes and forwarded
messages are ordinary MLS application messages; scheduled messages and
reminders never leave the device before they are sent).

Chat features are stored here; what they enforce on each device (media off,
edit window, disappearing timer, ...) is implemented feature by feature.

### 6.11.1 Wave 3: roles, adds, restrictions, communities, the next admin

Four optional fields of the settings JSON. Older versions ignore unknown
fields, and every field is left out while empty, so groups that use none of
them encode exactly as before.

| Field | Content | Limits (checked by every receiver, `GroupSettings::check`) |
| --- | --- | --- |
| `roles` | role id (1 to 16 of `a-z`, `0-9`, `_`) -> `{name, color, perms}` | at most 16 roles; name 1 to 32 characters; colour `#rrggbb`; `perms` a subset of `pin`, `delete`, `add`, `topics` |
| `member_roles` | member id (hex) -> role ids | 1 to 4 roles per member, only existing roles; at most 150 assignments per group |
| `restricted` | member id (hex) -> until (unix seconds) | at most 50; an admin cannot be restricted |
| `community` | `{chats: [{id, name}]}`: the root of a community | at most 50 chats; id a 16-byte group id in lowercase hex, listed once; name at most 64 characters |

All of it counts against the same 16 KiB. Measured
([BENCHMARKS.md](BENCHMARKS.md)): 16 roles with 150 assignments take about
12 KB; with 50 restrictions and 50 community chats on top (19 KB) the value
no longer fits and the change is refused before anything is sent. Entries
about members who left stay in the value until the next settings change
(which drops them) and are ignored when read (`Group::settings`).

**Permissions.** Admins hold every permission; others hold those of their
roles while `chat.roles` is applied (`GroupSettings::may`). What a
permission allows is in [APP_PROTOCOL.md](APP_PROTOCOL.md) 9.2; all of it is
checked by the receiving devices with the MLS-authenticated sender.

**Adds (a new commit rule).** In addition to rules 1 to 4 of section 6.11,
judged by the settings before the commit:

5. A commit with an Add proposal must come from a member who may add:
   anyone while `chat.member_adds` is applied, otherwise an admin or a
   member whose role has `add` (`GroupSettings::may_add`).

A device of an older version does not check rule 5; a group that releases
`chat.member_adds` therefore needs all its members on a version that does,
or an add by a member without the permission would be merged by the older
devices and refused by the newer ones.

**Restrictions** are judged by each receiver's clock against the stored
time, and only while `chat.restrict` is applied.

**The next admin (`chat.owner_succession`).** The successor of a set of
leaving devices is the member in the lowest leaf of the ratchet tree that
is not leaving and not restricted (`Group::successor`). It depends only on
the tree and the settings, so every member computes the same one; because
MLS places each added device in the leftmost free leaf, it is the
longest-standing member unless a removal freed an earlier leaf. While the
key is applied, the group's only admin, before it sends its leave request,
commits a settings change naming the successor as admin (an ordinary admin
commit, checked by rules 1 to 5); the new admin then removes it. A last
admin cannot be removed otherwise: only admins remove (rule 1) and no device
removes itself (section 6.4).

**History for new members** travels as one MLS application message from
the adding device, addressed inside the encrypted payload to the new
members ([APP_PROTOCOL.md](APP_PROTOCOL.md) 9.5). The authors and times
inside are that device's claims: MLS authenticates the bundle's sender,
not the original senders, and the original signatures are not carried.
The receiver takes it only from the member that added it, which it learns
from the welcome: the signer of the welcome's group info (RFC 9420 12.4.3.1),
verified by MLS when it joins (`Client::join_from`), never from a later
roster.

**The self group** (8.14) is not a chat: roles, restrictions and slow mode
never apply in it on the sending or the receiving side, it is never a
community, and `topic`, `topics`, `history` and `join_chat` messages in it
are dropped.

**What the server learns.** Nothing new: the fields above are inside the
group context; topics, the admin log, join requests and history bundles
are application messages or device data; slow mode reads only the arrival
minute the mailbox already returned.

### 6.11.2 Wave 4: private channels

A private channel is an ordinary MLS group (end-to-end encrypted like
every group) whose settings carry `"channel": true`. Only admins post;
members read and, while `channel.comments` is applied, comment.

| Item | Rule (checked by every receiver, `GroupSettings::check`, `Group::receive`) |
| --- | --- |
| `channel` | set in the first settings (`Client::create_channel`) and fixed: rule 6 below |
| Size | at most 1,000 members (MLS leaves, i.e. devices; `MAX_CHANNEL_MEMBERS`) after any commit; the adding device refuses before building the commit |
| `channel.*` keys | allowed in the settings of a channel only |
| `chat.public_listing` | never applied in any group's settings: a private group or channel is never listed publicly |

6. A commit that changes the `channel` flag is refused (judged against the
   settings before the commit), so a group never becomes a channel and a
   channel never stops being one.

What members may send in a channel (APP_PROTOCOL.md 10.2): comments (a
`text` with `re` naming a post, while `channel.comments` is applied),
reactions, votes and event answers, edits and deletions of their own
comments, and the group's plumbing (names, rosters, receipts, leaving).
Everything else from a member who is not an admin is dropped by every
receiving device, judged by the MLS-authenticated sender; the sending
device refuses it first (`NOT_ADMIN`, `LOCKED_BY_CHAT`). A comment must
name a post the receiver holds (not a comment).

`channel.signatures` is a display rule: released, the apps show the
channel's name on posts instead of the posting admin's. Every member's
device still learns which admin device sent a post (MLS authenticates the
sender); a modified app can show it.

The server learns nothing new: the flag and the keys are inside the group
context. A channel is a group to the server (same mailboxes, same commit
rules).

### 6.11.3 Wave 6: description, owner, removed users, reactions, broadcast

Fields `about` (255 characters), `owner`, `banned` (account ids),
`hide_members`, `reactions` (allowed list) and `broadcast` (a broadcast
group: only admins send; once set it stays). Only the owner hands
ownership on; an ownerless group is claimed by an admin for itself
(`group.rs`). `tree-client/src/manage.rs`.

### 6.11.4 Wave 6b: admin rights, member permissions, exceptions, look

`group_rights.rs` (tree-core) adds to the settings, all judged by every
member's device for every commit (`group_rights::authorize`, against the
settings before the commit; the committer is MLS-authenticated):

| Field | Meaning |
| --- | --- |
| `admin_rights` | per admin: `r` bit mask of the reference's admin rights (`change_info`, `post_messages`, `edit_messages`, `delete_messages`, `ban_users`, `invite_users`, `pin_messages`, `manage_ranks`, `manage_welcome_messages`, `manage_call`, `add_admins`, `anonymous`, `manage_topics`, in this bit order), `t` custom title (16 characters), `b` promoter. No entry: every right but `anonymous` (groups made before). The owner holds every right. |
| `member_deny` | bit mask of the member permissions members may not use (`send_plain`, `send_photos`, `send_videos`, `send_docs`, `send_audios`, `send_voices`, `send_roundvideos`, `send_stickers`, `send_polls`, `embed_links`, `send_reactions`, `invite_users`, `pin_messages`, `edit_rank`, `change_info`, `manage_topics`). Absent: `pin_messages`, `change_info`, `manage_topics`, `edit_rank` (what groups already had). Admins are not held back. |
| `exceptions` | per member: `d` more bits denied, `u` until (0: forever). At most 50. |
| `look` | name and profile colour indexes, reply/profile/status emoji, group photo (an encrypted attachment reference). |

Commit rules (each device refuses the commit otherwise):

7. Name, description, look: `change_info` (admins), or a member while
   `change_info` is not denied to it. Other settings (features, reactions,
   broadcast, community): `change_info`.
8. Removed users, restrictions, exceptions, member permissions, hidden
   members, `chat.slow_mode`, `chat.restrict`: `ban_users`.
9. Roles and role holders: `manage_ranks`; a member changes its own roles
   while `edit_rank` is not denied.
10. Admins: added, dismissed, rights or title changed only by the owner, or
    by an admin with `add_admins` for admins it promoted (reference
    `can_edit`); it grants only rights it holds (the owner: all). An admin
    may step down, and set its own `anonymous`. Exceptions count whatever
    their time for these rules, so every device decides the same whatever
    its clock.
11. Removing members stays with any admin (an admin carries out a member's
    leave); banning (the list) needs `ban_users`.

Messages: every receiving device drops a member's message its permissions
or exception forbid (`rights::payload_right`: text `send_plain`, a text
with a link `embed_links`, files by kind, stickers and GIFs
`send_stickers`, polls and checklists `send_polls`, reactions
`send_reactions`); the sending device refuses first (`RESTRICTED`).
Channel posts need `post_messages`; an admin with `edit_messages` edits
another admin's post (every device checks). `anonymous` admins' messages
show as the group's (a display rule; MLS still names the device).

### 6.12 Attachments

Each file is encrypted on the sender's device with its own secret, padded to
a size bucket and uploaded in parts as one opaque blob (`/v1/uploads`,
SERVER_API.md). The reference, with everything the sender's app knows about
the file, travels only inside an end-to-end encrypted application message
([APP_PROTOCOL.md](APP_PROTOCOL.md) `file`). Format version 2
(`crates/tree-core/src/attachment.rs`).

**Keys.** A fresh 32-byte file secret `s` per file, from the operating
system's random generator; it is never used as a key itself. HKDF-SHA256
(RFC 5869), salt `tree/attachment/v2`, input `s`, derives one value per
label:

| Label (HKDF info) | Output | Used for |
| --- | --- | --- |
| `tree/attachment/v2/aead-key` | 32 bytes | the AES-256-GCM key |
| `tree/attachment/v2/nonce-prefix` | 7 bytes | the STREAM nonce prefix |
| `tree/attachment/v2/commit-key` | 32 bytes | the HMAC key of the key commitment |

No key serves two purposes; a key is used for one file only.

**Chunks: the STREAM construction.** Hoang, Reyhanitabar, Rogaway, Vizár
(CRYPTO 2015), as implemented by RustCrypto `aead::stream::StreamBE32` with
AES-256-GCM:

| Item | Value |
| --- | --- |
| Plaintext per chunk | 1 MiB (the last chunk may be shorter) |
| Nonce of chunk `i` | prefix (7) ‖ `i` as 32-bit big-endian ‖ last-chunk flag (1 byte: 1 for the last chunk, else 0) |
| Ciphertext per chunk | plaintext + 16-byte GCM tag |
| Nonce reuse | impossible: the key is unique to the file and every chunk has its own index |
| Reorder, drop, repeat | the chunk fails to authenticate under the nonce of its position |
| Truncation | the receiver knows the chunk count from the size in the message; a blob cut on a chunk boundary also fails because its new last chunk was sealed with flag 0 |
| Empty file | one padded chunk |

**Key commitment.** AES-GCM alone is not key-committing: one ciphertext can
be built to decrypt under two keys to two different files. The blob starts
with `C = HMAC-SHA256(commit-key, "tree/attachment/v2/key-commitment")`. The
receiver derives `C` from the secret in the message and compares it in
constant time before decrypting anything; two different secrets give the
same `C` only through an HMAC or HKDF collision. This is the "commitment
derived from the key" construction (a separate KDF output stored with the
ciphertext); the key it commits to is the one that derives the cipher key.
The message also carries SHA-256 of the plaintext, checked after
decryption, so a reported file is bound to its content.

**Padding.** Before encryption the plaintext is padded with zero bytes to
`padded_len(size)`:

| Plaintext size | Padded to |
| --- | --- |
| up to 1 KiB | 1 KiB |
| up to 1 MiB | the next power of two |
| above 1 MiB | Padmé (Nikitin et al., PETS 2019): keep the top `floor(log2 E) + 1` bits after the leading one of `E = floor(log2 L)`, round up the rest. At most about 3 % overhead from 1 MiB on (32 KiB steps just above 1 MiB, 64 MiB steps near 2 GiB) |

The padding is inside the encryption and authenticated; the receiver checks
that it is all zero and that the plaintext matches the size and hash in the
message. The server sees only the blob length, a function of the bucket:

```text
blob = C (32) ‖ chunk_0 ‖ ... ‖ chunk_{n-1}
len  = 32 + padded_len(size) + 16 · ceil(padded_len(size) / 1 MiB)
```

Largest file: 2 GiB of plaintext (design: free limit); the server's default
limit is 2 GiB + 64 KiB of blob.

**Metadata.** The name, type, plaintext size, picture or video width and
height, length (voice, video) and a small preview picture (JPEG or PNG, at
most 32 KiB, made by the sender's app) are fields of the encrypted message.
None of them is ever a separate server object. Receivers drop a reference
that does not fit the format (version, key length, limits).

**Upload.** The blob is written to the sender's media folder
(`<profile>.media/out/`, ciphertext only; its secret stays in the encrypted
profile) and uploaded part by part (`UPLOAD_CHUNK_BYTES`, default 1 MiB,
independent of the AEAD chunks). The server counts the parts it has; an
upload interrupted by the network, a crash or a restart resumes from that
count. Unfinished uploads are deleted by the server after 24 hours; the
client then starts again. When the last part arrives the blob becomes an
attachment with the upload's id. The message waits in the outbox until then
(section 6.13).

**Download.** By ranges of one part (`GET /v1/attachments/{id}?offset=`),
into `<profile>.media/in/<id>.part`; an interrupted download resumes from
what is on disk. The receiver checks the server's total against the length
the message implies, then the commitment, every chunk, the padding, the
size and the plaintext hash. A file written to disk goes to a temporary
name first and is renamed only when everything matched.

**Retention and visibility.** The server deletes the blob after the mailbox
TTL (30 days). It learns the padded size of each blob, when it was uploaded
(minute) and fetched, and, while an upload is unfinished, which device
uploads it; not its name, type, real size, dimensions, preview or content.
Any registered device that has the id can fetch the ciphertext; it is
useless without the secret from the message.

**Settings.** The group's `chat.media`, `chat.view_once` and `chat.voice`
(section 6.11) are enforced by every device: when released, sending is
refused and received references are dropped. A view-once reference is
deleted after the first successful open; the sender keeps none.

**Auto-download (`user.auto_download`).** Applied by default with option
`wifi:20m`. Option `<network>[:<size>]`: `wifi` (unmetered networks only),
`wifi+mobile` or `never`, and a plaintext size limit (`k`, `m`, `g`; at
most `2g`). The app reports the network (Wi-Fi or other unmetered, mobile,
none); until it does, nothing downloads by itself. A file downloads by
itself only if the setting allows the network and size, the sender is one
of the user's contacts (accepted, not blocked) or the user's own device,
the chat is not a request and the file is not view-once. Files from
strangers never do. Released: nothing downloads by itself.

Sticker images and manifests and profile photos are blobs of the same kind
(APP_PROTOCOL.md 8.1, 8.6): uploaded with this API, a fresh key each, the
reference (with key and hashes) only inside MLS or in a pack link. The
server cannot tell them from any other attachment.

### 6.13 Outbox: reliable sending

A send that meets a network error must neither be lost nor, when only the
answer was lost, arrive twice. Every application message except typing and
presence signals goes through a durable outbox in the device's encrypted
database (`tree_outbox`, SCHEMA.md 1.2; `crates/tree-core/src/storage/outbox.rs`,
`crates/tree-client/src/outbox.rs`).

States: `queued -> sending -> sent | retry -> sending ... | failed`.

1. **Enqueue.** One transaction stores the history entry (shown at once,
   with status pending), the outbox item and, when the message is sealed
   now, the group's advanced key state. An item has a random 16-byte local
   id; enqueue is idempotent by it (a second enqueue of the same id changes
   nothing, also after the item was sent).
2. **Seal once.** The MLS message is produced exactly once and stored with
   the item. Every attempt sends exactly these bytes; the device never
   re-encrypts on retry (that would use new message keys and put a second,
   different ciphertext of the same message into the group). Normally the
   item is sealed at enqueue. A chat message is franked first (8.5), which
   needs the server; if the server cannot be reached for the tag, the
   encoded payload waits in the outbox and the first attempt that obtains
   the tag seals it, once. The unsealed payload is erased when sealed.
   **No network inside a receive (F-024).** A received message is handled
   in one database batch (F-016). Anything its handling sends (a decline's
   `leave`, a roster, a profile) is sealed and enqueued inside that batch
   and nothing else: no server call (a chat message that needs a franking
   tag is enqueued unsealed), and the outbox is driven only after the batch
   committed (`sync` does it after the mailbox loop). Otherwise a crash
   after the server took a request but before the batch committed would
   roll back the keys that sealed it, and the next attempt would seal other
   bytes with the same keys. Debug builds assert this in every request.
   **Recipients at send time (F-028).** Every attempt sends to the
   recipients stored at the seal that are still in the group's roster now:
   a device removed after the seal gets nothing (and the server stores
   nothing for it). If the server answers `IDEMPOTENCY_KEY_REUSE` to such a
   smaller set, an earlier attempt already went out (its answer was lost),
   and the item is done. Residual: the bytes stay sealed in the epoch of the
   seal, which the removed member knew; a server that kept and forwarded
   them could let it read them. Re-sealing would break "seal once" when an
   earlier attempt did reach the server, so it is not done.
3. **Idempotency key.** Fixed when the item is sealed:

   ```text
   key = SHA-256( lp("tree/outbox/idempotency/v1") || lp(group_id)
                  || lp(sender member id) || lp(local_id) || lp(sealed message) )
   lp(x) = uint32 big-endian length of x || x
   ```

   It binds the group, the sender, the item and its content with length
   prefixes and a domain label, so two different items (other group, other
   sender, other local id or other bytes) cannot share a key; the server
   additionally scopes keys per sending device (8.10). It is an identifier,
   not a secret. Sent with every attempt.
4. **Attempt.** The item is stored as `sending` before the request leaves.
   The answer `200` makes it `sent`: the ciphertext and recipient list are
   erased, only ids and state stay (for 30 days, then the record goes).
   A passing error (network, server `5xx`, `408`, `425`, `429`) makes it
   `retry` with a wait of 5 s after the first counted failure, doubling to at
   most 1 h; after 8 counted attempts it is `failed`. Any other refusal
   (`4xx`, for example `SUSPENDED`) makes it `failed` at once.
5. **Order.** Items of one group go out in the order they were made: an item
   waiting for its next attempt holds back the later items of its group.
   Typing and presence signals are not queued and are not sent while
   messages of the group wait, so they never overtake them.
6. **User sends.** A new message makes its group's waiting items go now,
   in order, before it. Such an early attempt does not count against an
   item's 8 attempts (a user typing while offline does not use them up).
7. **Crash.** An item found in `sending` when the profile is opened was cut
   off: it becomes `retry`, due at once, and the interrupted attempt counts.
   Whether or not the server had received it, the resend carries the same
   key and bytes, so the server delivers it at most once (8.10).
8. **Sync** sends every due item after receiving; it reports `Sent` for a
   message that reached the server and `SendFailed` for an item given up.
9. **User actions on failed items.** Retry: a fresh budget of attempts and
   one attempt now. Cancel: the item and its ciphertext are deleted and the
   message leaves this device's history. A cancelled item may still have
   reached others if an earlier attempt arrived and only the answer was
   lost.

An item sealed in epoch `N` and resent after the group moved on is read by
the others as long as `N` is within the 2 past epochs they keep (6.2, F-002);
older items fail to decrypt there and are dropped. If the server's record
had expired and a copy did arrive twice, the second copy is still not shown
twice: its MLS message key was deleted after the first decryption (6.3), and
text and file payloads carry a message id the history stores only once.

Commits do not use the outbox: a pending commit is stored with the group
state and resubmitted with the same bytes (7.1 steps 5 and 7); the server
answers a retry from the winner hash it stores per epoch (7.4), so commits
are idempotent without a key.

---

**Files.** A file message is queued like any other, together with its
upload record; it is not sealed at enqueue, because the attachment id comes
with the upload. Each attempt first moves the upload on (resuming from the
server's count of parts), then seals and sends the reference. An attempt
that uploaded at least one part does not count against the item's budget;
a refusal (too large, quota) fails the item, which the user retries or
cancels (the blob and the partial upload go). An upload can be paused;
later items of the same chat wait behind it, so the chat's order holds. Apps
upload in slices (4 MiB per call through the bindings) so a long upload
never holds the session.

## 7. Commit ordering

MLS requires that all members apply the same sequence of commits (RFC 9420
§14). Tree uses the server as the sequencer: **the server accepts the first
commit it receives for each (group, epoch); clients merge a commit only after
the server accepted it.**

On `main`: the client side below is implemented in the core
(`PendingCommit`, `Group::confirm_commit`, `Group::discard_commit`,
`Group::pending_commit`); the steps that talk to the server belong to the
app. The server side (section 7.4) is implemented in `tree-server`
(`POST /v1/commits`).

### 7.1 Client: two-phase commit

1. **Create pending.** Build the commit for current epoch `N` without merging
   it (OpenMLS pending commit). Seal it with `K_N`. While a commit is pending
   the device MUST NOT create another commit for this group. It MAY keep
   sending application messages in epoch `N`.
2. **Submit** it to the server (section 7.4) together with the recipient list
   (all other devices of epoch `N`, including members being removed), the
   welcome (if the commit adds devices) and the devices being added. The
   welcome travels in the same request so that the server releases it only
   if the commit wins, and inserts it before any message of epoch `N+1` can
   exist.
3. **Accepted** (`200`): merge the pending commit (now epoch `N+1`) and
   record `SHA-256(envelope)` for echo recognition. A welcome MUST NOT be
   sent by any other path.
4. **Rejected** (`409 COMMIT_CONFLICT`): if `winner_sha256` equals
   `SHA-256` of this device's own envelope, the device actually won (a
   previous response was lost): treat as accepted. Otherwise discard the
   pending commit and its welcome, process the winning commit when it
   arrives from the mailbox, then decide again in epoch `N+1` (for example,
   the member to be removed may already be gone). A key package used in a
   discarded commit MAY be reused for the retry of the same add, since its
   welcome was never delivered; it MUST NOT be used for another group.
5. **No answer** (timeout, network error): resubmit the **same bytes**. The
   server answers idempotently. The device MUST NOT build a different commit
   for epoch `N` while the outcome is unknown.
6. **Winner arrives first.** If a commit for epoch `N` arrives from the
   mailbox while this device's own commit is pending, it is the winner (the
   server only delivers accepted commits). If its hash equals the pending
   envelope's hash, this device won: merge the pending commit. Otherwise
   discard the pending commit and process the winner.
7. **Crash.** The pending commit and its envelope are stored with the group
   state, in the same transaction as the MLS state. After a restart with a
   pending commit (`Group::pending_commit`), the device resubmits the same
   bytes (step 5) before doing anything else in the group. If the server
   had accepted it before the crash, the idempotent answer is `200` and the
   device confirms; if the accepted commit's echo is fetched from the
   mailbox first, step 6 merges it. Either way a crash between acceptance
   and merge ends with the commit merged.

### 7.2 Own echoes

If the committer lists its own other devices as recipients, they receive the
commit normally. If the committing device itself receives its commit back,
it recognises it by hash (section 6.6 step 2) and reports `OwnEcho`.

### 7.3 What a client never does

- merge its own commit before acceptance;
- merge a commit that did not come through the server's mailbox (for example
  one received over another transport);
- process a commit for an epoch other than its current one.

### 7.4 Server: ordering rules

Endpoint `POST /v1/commits` (signed like every request, section 8):

```json
{
  "group_id": "<base64 MLS group id>",
  "epoch": 17,
  "recipients": ["<device_id>", ...],
  "body": "<base64 envelope>",
  "added": ["<device_id>", ...],
  "welcome": "<base64 MLSMessage welcome, present iff added is non-empty>",
  "removed": ["<device_id>", ...]
}
```

Limits: commit and welcome 4 MiB each, recipients plus added at most 2048
devices (a 1,000-member group with two devices each; sizes from
[BENCHMARKS.md](BENCHMARKS.md)). The epoch must fit a signed 64-bit integer.

The server:

1. Parses the start of `body`: byte `0x01`, 32 tag bytes, then
   `uint16 version = 0x0001`, `uint16 wire_format = 0x0002`,
   `opaque group_id<V>` (RFC 9420 §2.1.2 variable-length integer prefix),
   `uint64 epoch`, `uint8 content_type`. It requires `group_id` and `epoch`
   to equal the JSON fields and `content_type = 3` (commit), else
   `BAD_REQUEST`. It does not verify the tag (it has no key). The length
   prefix of `group_id` must use the minimum encoding.
2. Within one database transaction, looks up the group record
   `(group_id) -> (last_epoch, eligible devices, winner hashes of the last 64
   accepted epochs)` and applies the first matching rule:
   1. no record: accept and create the record;
   2. `epoch <= last_epoch`: if `SHA-256(body)` equals the stored winner hash
      for that epoch, answer `200` as accepted again (idempotent retry);
      otherwise `409 COMMIT_CONFLICT` with `winner_sha256` (lowercase hex, or
      `null` if that epoch is older than the stored 64);
   3. sender's device not in `eligible`: `403 NOT_ELIGIBLE`;
   4. `epoch == last_epoch + 1`: accept;
   5. otherwise (`epoch > last_epoch + 1`): `409 EPOCH_MISMATCH` with
      `last_epoch`.
3. On accept, in the same transaction: stores `last_epoch = epoch`, the
   winner hash, `eligible = ({sender} ∪ recipients ∪ added) \ removed`;
   inserts the body into every recipient's mailbox and the welcome into every
   added device's mailbox (mailbox semantics of section 8.3). Response
   `200 {"accepted": true, "id": "...", "epoch": ..., ...}`; an idempotent
   retry returns the same `id`. Only registered devices enter `eligible`. If the welcome starts with a byte
   other than `0x00` or does not carry `wire_format = 0x0003`, the request is
   refused with `BAD_REQUEST` before anything is stored.

`POST /v1/messages` MUST refuse bodies that are envelopes with
`content_type` commit (use `/v1/commits`) or proposal (not allowed in v1),
and all bodies starting with `0x00` (welcomes travel only with their commit).

Why the eligibility set: without it, anyone who knows a group id and its
next epoch number (both in the cleartext MLS header, and epochs count up by
one) could submit a junk commit first and freeze the group, because the
server cannot check the seal. With it, only devices the server saw in the
group can take the slot. A removed device is excluded by the `removed` list.
A malicious **current** member can still freeze the group by submitting a
commit that the others reject (claim C11); the v1 recovery is to start a new
group.

Records are kept for the life of the group. A group whose last device is
deleted has its record deleted.

Machine-checked (abstract model, honest server): `formal/commit_ordering.pv`
(claim C9).

---

## 8. Server API security

The full API is in [SERVER_API.md](SERVER_API.md). This section fixes the
security-relevant constructions byte for byte.

### 8.1 Request authentication

Each device has an Ed25519 authentication key registered with the server.
Every authenticated request carries `X-Tree-Device`, `X-Tree-Timestamp`
(unix seconds, decimal digits only, at most 12), `X-Tree-Nonce` (16 to 64
characters of `[A-Za-z0-9_-]`) and `X-Tree-Signature` (standard base64 of the
64-byte Ed25519 signature) over:

```
"tree-auth-v1" \n METHOD \n PATH_AND_QUERY \n TIMESTAMP \n NONCE \n DEVICE_ID \n hex(SHA-256(body))
```

- fields joined by a single `0x0A`, no trailing newline;
- `PATH_AND_QUERY` exactly as sent (for example `/v1/messages?wait=25`);
- `DEVICE_ID` empty for signup;
- `hex` is lowercase; the body hash covers the raw body (empty body allowed).

Server checks, in order: header syntax; device exists; `|timestamp - now| <=
300 s`; `verify_strict` (rejects non-canonical signatures and small-order
keys); the signature has not been seen while inside the window (replay
cache); then the per-device rate limit (so forged requests cannot drain a
device's budget).

Replay cache: in memory, keyed by the 64 signature bytes, entry kept until
`timestamp + 300 s`. Ed25519 signatures are deterministic and strictly
verified, so a replay is byte-identical and is caught. Limits: the cache is
lost on restart (a request captured in the last 300 s could be replayed
once after a restart) and is not shared between server instances. Both are
open items (Q7). TLS 1.3 is required, so only the server or a TLS-breaking
attacker can capture requests in the first place.

Signed authentication protects server resources and mailbox access (fetch,
acknowledge, delete). Message confidentiality and authenticity never depend
on it.

### 8.2 Signup proof of work

```
SHA-256("tree-signup-v1" || auth_pub (32 bytes) || pow_nonce (8 bytes, big-endian))
```

must start with `POW_BITS` zero bits (default 20, about a million hashes on
average). It binds the work to the new key, so it cannot be reused for
another account. It is a cost, not a security property; it is combined with
a per-address signup rate limit (kept in memory only).

### 8.3 Mailbox semantics

- One mailbox per device. `POST /v1/messages` stores the body once and adds
  one entry per recipient device. The sender is not stored with the
  message; a send with an idempotency key leaves a separate record (8.10).
- Delivery is at least once, in insertion order per mailbox, until the
  recipient acknowledges. Clients MUST tolerate duplicates (section 6.6).
- Unacknowledged entries are purged after 30 days. A device that is offline
  longer loses messages and, if it missed a commit, cannot continue in that
  group; it must be removed and added again.
- A malicious server can drop, delay, reorder or withhold anything (claim
  C11). A dropped or reordered commit shows up as a stalled or failing epoch,
  not as wrong content.

### 8.4 Usernames

An account may register one @username. The client normalises it (trim, drop
a leading `@`, ASCII lower case; 3 to 32 characters of `a-z`, `0-9`, `_`,
starting with a letter) and sends only

```
username_hash = SHA-256("tree/username/v1" || normalised name)
```

The server stores the hash with the account id and answers lookups by hash.
Usernames are short and guessable, so the hash keeps them out of plain view
but does not hide them from a server that tries a dictionary: lookups cost 10
rate-limit tokens each, and an account can hide its name from lookups
(`user.discoverable` released) while keeping it reserved. The client
registers the name with `discoverable` taken from `user.discoverable`, and
applying or releasing that setting re-registers the name first (the setting
changes only once the server agreed). A lookup of a hidden name gets the same
`404` as a name nobody has; registering a hidden name for another account
still gets `409 USERNAME_TAKEN` (the name is reserved, the account is not
revealed). Non-ASCII names are not supported in v1.

`user.username` (user scope, released by default) is whether the account
has a @username (F-033): choosing a name applies it; releasing it releases
the name on the server (`/v1/usernames/release`, which also drops the
username link) and on the device; applying it without a name is refused.

**Username links and QR codes** (`user.username_link`, user scope,
released by default; `crates/tree-client/src/links.rs`). Applying it makes a
16-byte random token and the link `tree://u/<base64url token>`; the QR code
is the same text. The server stores only
`SHA-256("tree/ulink/v1" || token)` with the account (one per account) and
answers a lookup by that hash only while the account's @username is
registered and discoverable, with the same `404` otherwise. Resetting the
link registers a new token: the old link stops working, the @username
stays. Releasing the setting deletes the link; releasing the @username
deletes it too (and releases the setting on the device). The link does not
spell the name, so a reset link cannot be traced back by guessing names. A
device that opens or scans a link adds the account as a contact the user
chose (it has no pinned device until the server names one in a key-package
claim or the safety number is verified: 5.4, F-021). What the server
learns: that the account has a link, and which
accounts look one up (as for name lookups, 10 rate tokens each).

### 8.5 Reports with message franking, account suspension

The server never sees messages, so a report is a member's device handing
over messages it decrypted, by the user's choice (`user.report` is always
on). Franking lets the server check that a reported message is genuine and
was sent by the reported account, without storing anything per message
(`crates/tree-server/src/reports.rs`, `crates/tree-client/src/franking.rs`):

1. **Sender.** For every `text`, `edit` and `file` payload `P` (exact JSON
   bytes), a fresh random 32-byte key `k` and
   `com = HMAC-SHA-256(k, "tree/franking/v1" || u32(len(group_id)) || group_id || P)`.
   `POST /v1/franking {com}` returns
   `tag = HMAC-SHA-256(K_server, "tree/franking-tag/v1" || com || u32(len(account)) || account || i64(minute))`
   and `minute`, where `account` is the signed request's account. The server
   learns only that this account franked something at this minute, which it
   already knows from the send; `com` is random to it. Nothing is stored.
2. **Message.** The sender sends `{"t":"franked","p":P,"k":k,"tag":tag,"m":minute}`
   inside MLS (APP_PROTOCOL.md 1). The receiver takes `P` as the message and
   keeps `(P, k, tag, minute)` with it in its encrypted history
   (`tree_messages.franking`); it is erased with the message (deletion for
   everyone, disappearing messages).
3. **Report.** `POST /v1/reports` with the reported account, a reason and
   up to 20 messages `(P, k, tag, minute, group_id)`, all of one sender. The
   server recomputes `com` and `tag` and stores the report with the plaintext
   and a `verified` flag per message for operator review.
4. **Operator.** Lists open reports, resolves them, and can suspend an
   account (`apply` / `release`): every signed request of a suspended
   account is refused with `403 SUSPENDED`.

Receivers drop `text`, `edit` and `file` that arrive unfranked (F-013).
Limits: 20 reports per account per day, 16 KiB per message, only existing
accounts; resolved reports are deleted 30 days after resolution (F-012).
Reporting a `file` hands the operator its file key, so the operator can
read that attachment; apps say so before the user sends the report.

What a valid tag proves: the reported account's device asked for a tag on
exactly `P` for this group. A reporter cannot frame another account (the
tag binds the account), alter the text (binds `P` through `com`) or move it
to another group. What it does not prove: who else saw it, or that the
sender's client was honest about anything else. A sender that does not
frank (a modified client) makes its own messages unverifiable, which the
operator sees; the report still carries the text the reporter's device
received. `K_server` is 32 random bytes created on first start in the
server database (`server_secrets`); losing it makes older tags unverifiable,
nothing more. HMAC-SHA-256 as commitment and MAC follows the published
franking constructions; nothing new is built here. Symbolic model:
`formal/franking.pv` (no framing, altering or moving of a verified message;
server key secret), with a negative control showing why the tag must bind the
account.

### 8.6 Recovery phrase and account recovery

The recovery phrase restores the **account** (the ability to register a
device for it), never MLS state (RECOVERY_THREAT_MODEL.md 1). Code:
`crates/tree-core/src/recovery.rs`, `crates/tree-server/src/recovery.rs`.

- **Phrase.** BIP-39: 128 to 256 bits from the system random generator as 12
  to 24 words with checksum, standard English or Korean word list (`bip39`
  crate). 24 words is the default. Generated on the device, shown once,
  never stored by Tree, never sent anywhere.
- **Recovery key.** `seed = HKDF-SHA-256(salt "tree/recovery/v1", ikm = BIP-39
  entropy, info "account-recovery-key", 32)`, Ed25519 key pair from `seed`
  (RFC 8032). Test vector for the all-zero 128-bit entropy ("abandon … about"):
  public key `c5dda56a7105f6429ee484c58047cff5f59701f7ebb53a95d9f899597a02efed`.
- **Registration.** A device of the account sends the public key with a
  proof of possession, `Sig_new("tree-recovery-set-v1" || u32 len || account
  || new_pub)` (`POST /v1/recovery/apply`). One key belongs to at most one
  account. While a key is active, replacing it or releasing it
  (`user.recovery_phrase`) is immediate only with
  `Sig_current("tree-recovery-change-v1" || u32 len || account || new_pub or
  32 zero bytes)`, i.e. the old phrase; without it the change is pending for
  7 days, shown to every device (`GET /v1/recovery`), and the old phrase
  still recovers meanwhile. A recovery cancels any pending change. This
  keeps a stolen unlocked device from locking the owner out (F-010).
  On the device, `user.recovery_phrase` shows what the server reports:
  applied while a key can recover the account, so a release without the
  phrase stays applied with "release pending until <date>"
  (`Session::release_pending`, FFI `Feature.release_pending_until`) and
  reads released once the server dropped the key. Every answer from the
  server (`apply`, `release`, `GET /v1/recovery`) updates it.
- **Recovery.** A new device generates its request key, solves the signup
  proof of work and sends, signed with its new key (as signup),
  `recovery_pub`, its `auth_pub`, `ts` and
  `Sig_recovery("tree-recover-v1" || auth_pub || revoke_others || i64 ts)`.
  The server checks the proof of work, the request signature, that `ts` is
  within the clock-skew window (F-011), the recovery signature
  (`verify_strict`) and finds the account whose active key is
  `recovery_pub`; then adds the device. With `revoke_others` it first deletes every other device of the
  account with its mailbox and key packages (lost or stolen phone). Wrong
  key and unknown key get the same answer, `403 RECOVERY_REFUSED`. Per-IP
  limit as for signup.
- **After recovery.** The device is a new MLS member: groups, history and
  contacts' trust are not restored. Contacts add the device again and see a
  key change (`user.key_change_warning`, always on). The @username and any
  suspension stay with the account.

What the phrase protects: whoever has it can take over the account (and,
with `revoke_others`, cut off the owner's devices). It cannot read past
messages. Not yet: notifying the other devices of a recovery and a waiting
period in which they can cancel it (RECOVERY_THREAT_MODEL.md 2.3 item 6 asks
this for PINs; for the phrase it is planned with the apps), encrypted
backups keyed from the phrase (stage 3).

### 8.7 Group invite links

`chat.invite_link` (chat scope, admins; released by default). Code:
`crates/tree-client/src/invites.rs`, `crates/tree-server/src/invites.rs`.

1. An admin device makes a 16-byte random secret `T`. The link (version 2,
   F-025) is

   ```text
   tree://join/ b64u( 0x02 || T(16) || owner member id(32) || owner account id )
   proof     = HKDF-SHA-256(ikm = T, salt = none, info = "tree/invite/proof/v2")
   nonce_key = HKDF-SHA-256(ikm = T, salt = none, info = "tree/invite/nonce-key/v2")
   ```

   (`crates/tree-core/src/invite.rs`). It registers
   `SHA-256("tree/invite/v1" || proof)` with a lifetime (1 minute to 30
   days) and a use limit (1 to 10,000), and keeps locally which group the
   link is for and `nonce_key`. Making a link applies `chat.invite_link` in
   the group settings (a commit) if it was released. The owner's account and member id
   travel inside the link, out of band: the server cannot substitute them.
2. A device that opens the link makes a fresh 16-byte random nonce, seals
   it for the link's holder (AES-256-GCM under `nonce_key`, a random 12-byte
   AEAD nonce, associated data `lp("tree/invite/nonce/v2", joiner account
   id)`) and sends `proof` and the sealed nonce (`POST /v1/invites/join`, 5
   rate tokens). The server never sees `T` or the nonce. It checks expiry and
   uses, counts one use per account, queues a join request (with the sealed
   nonce) for the owner's device and returns the owner's account id; the
   joiner stops if that is not the account the link names. The joining
   device remembers (for one day) that the user asked to join, keyed by the
   nonce, with the owner's account and member id from the link.
3. The owner's device, on sync, fetches its requests, opens the sealed
   nonce (a request whose nonce does not open is handled without one) and
   adds the requester through the normal path (key-package claim, commit,
   welcome, and a roster naming the nonce; the joiner accepts the group
   without a request only if the nonce is one it sent for a link naming that
   account, the roster's sender is the device the link names, once: F-014,
   F-018, F-025) only if the
   link is still in its store, the group's settings still apply
   `chat.invite_link`, the device is still an admin, and the requester is not
   blocked. Otherwise it drops the request. Requests are acknowledged
   (deleted) either way.

Consent, in both directions (F-018):

- **The joiner** chose this group by opening the link, so the group is
  accepted although the joiner's `user.group_add` (even `nobody`) and
  message requests would otherwise refuse or hold it. Only the joiner's
  blocked list still applies. The exemption covers exactly one group: the
  one the owner's device adds for that request.
- **Nobody else can use the exemption.** Everyone who saw a published link
  knows its secret, so the secret does not identify the owner. Two things
  do: the roster must come from the owner's device as the link names it
  (the MLS-authenticated sender), and must name the nonce, which reaches
  only the owner's device and only sealed. Before F-025 the owner's account
  came from the server's answer and the nonce crossed the server in the
  clear, so a malicious server could name any owner and hand the nonce to
  that owner's device. A stranger who claims the owner's account in a
  roster is judged as any stranger (APP_PROTOCOL.md 5).
- **Version 1 links** (`tree://join/<b64u(T)>`, the bare secret, made by
  older clients) still work: the joiner sends `T` and no nonce, the owner is
  only the server's word, and the group arrives in the request inbox (not
  accepted, not declined by `user.group_add`).
- **The owner** publishes the link and adds only accounts that asked to
  join through it; nobody is put into a group on the owner's side, so
  `user.group_add` (a setting about being added) has nothing to decide
  there. The owner's admins control the link with `chat.invite_link`, and
  the owner's blocked accounts are refused.
- The marker lives on the device that opened the link. The joiner's other
  devices are added too and see the group as from a stranger (a request or
  declined), which errs on the safe side.
4. Revoking deletes the device's links on the server and releases
   `chat.invite_link` for the group, which makes every admin device refuse
   requests for its links too.

The server never learns the group: only the hash of the proof (version 1:
of the secret), the owner account and device, the limits, which accounts
asked, and the sealed nonces. Whoever holds the
link can ask to join; the limits and the admin's control of the setting
bound that. The joiner sees the members once it is in (and contacts' key
changes as usual); it cannot learn anything about the group before. Expired
links stay 7 days on the server so requests made in time are still
handled, then are purged.

### 8.8 Push wake-ups without content

Phones stop background connections, so the app needs a push to sync. Tree
sends **no content in push**: a device registers an endpoint URL that a push
gateway gave its app (UnifiedPush style), and when anything arrives in its
mailbox the server POSTs the fixed body `wake` there. The app then syncs
over its own authenticated connection and decrypts locally. Code:
`crates/tree-server/src/push.rs`.

- What the gateway learns: that this endpoint got a wake-up at this time.
  Not the sender, group, size, type or content. Wake-ups are coalesced (at
  most one per device per `PUSH_INTERVAL_SECS`, default 5 s), which also
  blurs message counts.
- Server-side request forgery: the server only accepts and only contacts
  hosts listed in `PUSH_ALLOWED_HOSTS` (`host` = default port only,
  `host:port` for another; https only, no credentials in the URL, no
  redirects followed, 10 s timeout). At most 16 gateways are contacted at
  once and the queue is bounded, so a slow gateway delays nobody else. Push
  is off when the list is empty.
- The vendor push services of the phone platforms need a gateway with the
  operator's credentials; that gateway receives the same `wake` only.
  Setting one up is part of deployment (HANDOFF 3.5, needs the owner).
- Client side (APP_PROTOCOL.md 6.3): the Android app gets its endpoint from
  a push distributor app through the open distributor broadcast protocol,
  checks the random token on every broadcast, and on a wake-up syncs if the
  profile is open; while the app lock has closed it, the database key is
  not in memory and the app shows a content-free "something arrived"
  notification. Without a distributor, a periodic system job syncs while
  the profile is open. Local notifications show the text only as
  `notification_plan` allows.

### 8.9 Anti-spam limits

Two operator flags, both applied by default (`crates/tree-server/src/limits.rs`):

| Flag | Who | Limit |
| --- | --- | --- |
| `server.new_account_limits` | accounts created today or yesterday | requests that reach others (send, commit, key-package claim, username lookup, invite-link join) cost 5 times the rate tokens; at most 50 devices per message or commit |
| `server.report_limits` | accounts with verified reports from 3 or more different accounts in the last 7 days | 10 times the tokens; at most 20 devices per message or commit |

These limit, they do not suspend: suspension stays a human decision.
Verified reports need genuine messages (8.5), so a group of people cannot
limit an account that sent them nothing. Reading the mailbox is never
limited. Paid or attested sign-up (design) and the stranger deposit (stage
3) are not implemented.

### 8.10 Idempotent sends

`POST /v1/messages` accepts an optional `idempotency_key` (base64, 16 to 64
bytes; the client sends the 32-byte key of 6.13). In the same database
transaction as the delivery the server keeps the record

```text
(sending device id, key) -> key_id || tag, delivered count, day
tag = HMAC-SHA-256( K_day, lp("tree/send-request/v2") || lp(body)
                           || uint32 n || lp(r_1) ... lp(r_n) )
```

with `r_1 ... r_n` the recipient ids sorted and de-duplicated (`lp` as in
6.13). `K_day` is 32 random bytes the server makes for each UTC day on
first use and holds **only in memory** (never in the database, a log or a
backup), identified by a random 8-byte `key_id`; it is forgotten once the
day after its day has passed. The server applies, before anything is
delivered:

1. no record for (device, key): deliver, store the record;
2. a record whose tag equals the tag of this request under the record's
   key (constant-time compare): answer `200` with the stored `delivered`
   count and `"replayed": true`; nothing is delivered or charged again;
3. a record with another tag: `409 IDEMPOTENCY_KEY_REUSE`; nothing is
   delivered;
4. a record whose key the server no longer holds (it restarted): it cannot
   be compared, and is answered as in 2 (the client's key already hashes
   the body, 6.13, so this is a retry of the same request).

The lookup and the delivery are one `BEGIN IMMEDIATE` transaction, so
concurrent copies of one request deliver once. Keys are scoped per sending
device: the same key bytes from another device are another record.
Duplicate recipient ids in one request are delivered once (they always were).

Metadata (F-023). The record is new metadata: the server keeps, for one to
two days, that a device sent a keyed message on a given day. It does not
keep the body, the recipients, the message id or the time of day; the
replayed answer therefore has empty `unknown_devices` / `full_devices`.
Before F-023 the record held a plain SHA-256 of the request, so anyone with
a copy of the database could recompute it for every stored body (`blobs`)
and its recipients (`deliveries`) and so learn which device sent which
message, for as long as the body was stored (up to 30 days). Now:

- a copy of the database (a backup, a seized disk) cannot join a record to
  a message: the tag needs `K_day`, which is never written down;
- what remains: the running server process (or whoever can read its
  memory) can, while `K_day` is held (at most two days), recompute the tag
  of each stored body for each sending device's records and so link a
  sender to a message. That process sees the authenticated sender of every
  request as it arrives anyway; Tree's claim is about what is stored;
- after `K_day` is forgotten its records are useless and the purge task
  deletes them (records of days before yesterday; records in the old
  format at once). Records also go with their device, and beyond
  `MAX_IDEMPOTENCY_KEYS` (default 10,000) per device the oldest are dropped
  at once.

A client retries within minutes, far inside the lifetime. A retry after the
record is gone is delivered again; receivers drop the second copy (its MLS
keys are used up), so a late duplicate costs only mailbox space.

### 8.11 Device linking with a two-sided code

`user.device_link_code` (user scope, permanently applied: a QR code alone
never links). A person adds a new device (N, e.g. a desktop) to the account
of a device they already use (E, e.g. a phone). Both devices show a
six-digit code computed from their own view of the exchange; the person
confirms on **both** that the codes are the same. Only then does E authorise
N on the server, send N the account data, and add N to its groups. Code:
`crates/tree-core/src/link.rs` (formats, transcript, code, HPKE),
`crates/tree-client/src/link.rs`, `crates/tree-server/src/links.rs`.

Notation: `lp(a, b, ...)` is each input preceded by its length as a 4-byte
big-endian number, concatenated. Every hash and signature input starts with
its own label. `b64u` is base64url without padding.

**Invitation (N shows it; QR code or text).** N creates its encrypted
profile first (it holds N's MLS identity, member id `member_N`, 5.2) and
makes its key packages **before** anything is shown: 8 one-time ones, then
its last-resort one (`kp_1 ... kp_9`, exactly 9). It makes its
request-signing key `auth_N` (Ed25519), an HPKE key pair `hpke_N` (X25519,
from a 32-byte random seed by RFC 9180 DeriveKeyPair), a random 16-byte
`link_id` and a secret 32-byte `nonce`, and shows

```text
tree://link/ b64u( 0x02 || link_id(16) || auth_N(32) || hpke_N(32)
                   || member_N(32) || commit(32) )
kp_digest = SHA-256(lp("tree/link/key-packages/v1", kp_1, ..., kp_9))
commit    = SHA-256(lp("tree/link/commit/v2", nonce, kp_digest))
```

Version 1 invitations (commitment over the nonce only) are refused: a link
lives 10 minutes, so none needs to keep working.

**Offer (E → N, relayed).** E reads the invitation and makes a fresh HPKE
key pair `hpke_E` (X25519). It opens a link session (`POST /v1/links`,
authenticated as E) with `link_id`, `auth_N` and the offer, JSON:
`{account_id, device_id, member_id, auth_pub: b64u(auth_E), hpke_pub:
b64u(hpke_E)}` (`member_id`: E's MLS member id, hex).

**Reveal (N → E, relayed).** Only after it fetched the offer, N reveals:
`{nonce: b64u, key_packages: [b64u ...]}` with exactly the 9 key packages
it committed to, in the committed order (8 one-time, the last-resort one
last). Requests of N carry no
device id and are signed with `auth_N` exactly as in 8.1; the server checks
them against the `auth_N` E registered for the session.

**Transcript and code (each device computes its own).** Before it shows
any code, E checks (and otherwise cancels, showing nothing):

- `SHA-256(lp("tree/link/commit/v2", nonce, kp_digest)) = commit`, with
  `kp_digest` over the revealed list in the order received (constant-time
  compare);
- exactly 9 key packages, no two equal, each a valid MLS key package
  (signature, ciphersuite, basic credential equal to the signature key, as
  for any add), each naming `member_N` from the invitation, only the last
  one marked last-resort.

```text
H = SHA-256(lp("tree/link/transcript/v2", link_id, auth_N, hpke_N, member_N,
               commit, account_id, device_id_E, member_id_E, auth_E, hpke_E,
               nonce, kp_digest))
d = SHA-256(lp("tree/link/code/v1", H))
code = (first 8 bytes of d as a big-endian u64) mod 1 000 000, shown "123 456"
```

The server relays every message but never computes or chooses the code; it
cannot, as N's inputs to H come from the invitation (out of band) and E's
check of the reveal against `commit` binds everything N reveals.

**Why a commitment.** A six-digit code alone could be ground: a relay that
can still choose any input of one side's transcript after it knows all the
others can try a million values until that side's code equals the other's.
Commit-then-reveal holds only if every input the relay can influence is
either fixed out of band or fixed before the other side reveals. Every
field, toward each device:

| Field | Toward | Relay can change it? | Why that gives no grinding |
| --- | --- | --- | --- |
| `link_id`, `auth_N`, `hpke_N`, `member_N`, `commit` | E | no | invitation, out of band (QR code) |
| offer: `account_id`, `device_id_E`, `member_id_E`, `auth_E`, `hpke_E` | N | yes (any offer of its own) | N takes one offer, once, and only then reveals: the relay fixes it without knowing `nonce`, so N's H is unpredictable to it |
| offer | E | no | E uses its own offer, not a relayed copy |
| reveal: `nonce` | E | no | in `commit` |
| reveal: key packages (content, order, count, repeats) | E | no | in `commit` through `kp_digest` (F-020: in version 1 they were not, and reordering N's own 9 key packages gave about 9^9 transcripts to search) |
| extra JSON fields in offer or reveal | both | yes | ignored; not in H |
| N's `H` and confirmation signature | E | only to something E refuses | E compares with its own H and verifies with `auth_N` from the invitation |
| sealed account data | N | only to something N refuses | HPKE Auth from the `hpke_E` of the offer N saw, `info` = N's H |
| `device_id` of N (server reply to N and E) | both | yes | assigned by the server, not in H; a wrong id only misroutes N's own mailbox, which the server controls anyway |
| state (`offered`, `confirmed`, `linked`, ...) | both | yes | only timing; each device acts on its own H and checks |

So a relay that changed anything sees matching codes with probability
10^-6, once: a link id is used once. `formal/device_link.pv` models the
code with grinding equations for the two inputs a relay could still choose
(key packages toward E, an offer field toward N) and proves the properties;
its negative controls find the attack when the key packages are not
committed (`device_link_kp_uncommitted.pv`) and when N reveals before the
offer (`device_link_reveal_first.pv`).

**Confirmation.** When its person confirms, N signs
`lp("tree/link/confirm/v1", link_id, H)` with `auth_N` and posts it with
`H`. When its person confirms and N's confirmation is there, E checks that
N's `H` equals its own and the signature verifies with the `auth_N` from the
invitation; otherwise it cancels ("the codes differed: nothing was
linked"). Then E sends `POST /v1/links/{id}/complete` with `H`, its
authorisation `Sig_E(lp("tree/link/authorise/v1", link_id, account_id,
auth_N, H))` and the sealed account data. The server adds `auth_N` as a
device of E's account only if the session is E's, open, confirmed, not
expired, N's stored hash equals `H` (constant-time), and E's signature
verifies with E's registered key. Refusing on either device cancels the
session; nothing is added.

**Account data (sealed to N).** HPKE (RFC 9180) mode Auth,
DHKEM(X25519, HKDF-SHA256), HKDF-SHA256, ChaCha20Poly1305: sender key
`hpke_E`, recipient `hpke_N`, `info = lp("tree/link/seal/v1", H)`, empty
AAD; carried as `enc || ciphertext`. The plaintext is JSON
`{account_id, entries: {key: base64 value}}` with the account's app data:
contacts (`contact/…`), settings (`feature/…`, which includes the
recovery-phrase state), username, notes chat, folders, muted chats, and the
member ids of the account's other linked devices. N opens it with the
`hpke_E` from the offer it saw and its own `H`: a relay that changed
anything, or forged a payload, fails here. N keeps only the listed keys.

**Groups.** E adds N itself, the simplest path that reuses the commit
machinery: for every group where E is a member and the group is accepted,
one add commit with one of N's key packages from the reveal (one-time ones
first, then the last-resort one), the usual roster message naming N's
device and account, and, where E is an admin, a settings commit making N an
admin too. N learns E's member id from the confirmed transcript and accepts
groups whose roster comes from it without a request. Other members see a
new device of the account (`Event::KeyChanged`) as for any key change.
Groups that fail (e.g. a lost commit three times) are returned so the app
can offer to invite the device by hand.

**Removing a device** (`DELETE /v1/devices/{id}` after the groups): E
removes the device's members by commit where it is an admin, and elsewhere
sends a `remove_device` message (`{"t":"remove_device","members":[hex]}`)
that admins see as a leave request for each named member, accepted only for
members of the sender's own account.

**Server limits.** A session lives 10 minutes and is used once (`linked` or
`cancelled`, never reopened; the link id stays taken until purged). At most
2 open sessions per account and 10 per hour; offer up to 1 KiB, reveal up to
64 KiB, sealed data up to 256 KiB. Relayed data is deleted when N
acknowledges it, on cancel, and on expiry; rows are purged an hour after
expiry. `POST /v1/devices` (adding a device with an existing device's
signature alone) is gone (`410 LINK_REQUIRED`).

**What the server sees.** The link id, `auth_N`, `member_N`, the offer (account and
device id, member id, public keys), the reveal (nonce, N's key packages),
`H`, both signatures, the size of the sealed account data, timing, and that
the account gained a device. It does not see the account data, cannot
choose the code, cannot add a device without E's signature over the hash N
confirmed, and cannot get a different key added than the one in the
invitation.

**Residual risk.** A person who is talked into scanning someone else's code
and confirming a code read to them over the phone still links that device:
the app says to confirm only while holding both devices. A device linked in
error is removed as above.

### 8.12 GIF and map relays

Two optional relays let devices use a GIF search service and a map tile
server without those services learning who asks (code:
`crates/tree-server/src/relay.rs`). Each is off unless the operator applies
its flag (`server.gif_relay`, `server.map_relay`, both released by default)
**and** configures an upstream (`GIF_PROVIDER_URL`, `MAP_TILE_URL`; there is
no default provider, and a provider key, `GIF_PROVIDER_KEY`, comes from the
environment only). Otherwise every relay endpoint answers `503
RELAY_UNAVAILABLE` and the apps hide the GIF button / show coordinates with
an "open in maps app" action. `GET /v1/relay` tells the apps which relays
exist.

| Who | Learns | Does not learn |
| --- | --- | --- |
| GIF provider / tile server | search words; which GIFs and tiles are fetched; the Tree server's address and the relay's fixed user agent | the user's address, device, account, any Tree header (no forwarding headers are added; the upstream request is built fresh) |
| Tree server | the search words of each search, which media ids and which tiles (roughly which area, at which zoom) a device fetched, with the authenticated device id of the request, while the request runs; not stored and not logged (logs keep the route template only) | anything about sent GIFs: the sender uploads the chosen GIF as a normal encrypted attachment (6.12), receivers never touch the relay |
| Receivers of a GIF | the GIF, from the encrypted attachment | — |

Rules: only signed requests of registered devices are relayed, each costs
rate tokens; a search is at most 100 characters (empty: the provider's trending list, `q=`) and returns at most 50 results;
only URLs the provider itself returned are fetched, through opaque ids kept
in memory for an hour (at most 1,000 per device, whose own oldest go first,
and 50,000 in all, oldest first: F-032); https only, no credentials in URLs,
no IP literals or localhost, no redirects, no proxy, a 10 s timeout, answers
only `image/*` or `video/*` (tiles: `image/*`) of at most `RELAY_MAX_BYTES`
(8 MiB). Host names are resolved by the relay itself and only public
addresses are used, and the connection goes to exactly those (F-027):
loopback, private, link-local (cloud metadata), carrier-grade NAT,
unique-local, multicast, documentation and reserved ranges are refused,
also inside IPv4-mapped, IPv4-compatible, NAT64 and 6to4 IPv6 addresses, so
a provider result naming an internal host, or DNS rebinding, reaches
nothing inside. Nothing is stored: answers are fetched and passed on.

The provider contract (an operator runs an adapter for whatever service it
uses): `GET <GIF_PROVIDER_URL>?q=<words>&limit=<n>` with `Accept:
application/json` and, if set, `Authorization: Bearer <GIF_PROVIDER_KEY>`,
answering `{"results": [{"title", "url", "preview"?, "width"?, "height"?}]}`.
Tiles: `MAP_TILE_URL` with `{z}`, `{x}`, `{y}` (zoom 0 to 19).

---

### 8.13 PIN and platform-key unlock

`user.app_lock` with the option `pin` or `bio` adds a second way to rebuild
the database key; the passphrase keeps working and the database is
unchanged (code: `crates/tree-core/src/storage/pin.rs`, client
`device.rs`).

- **PIN.** Enabling needs the passphrase: the key is derived as usual and
  checked against the database. A copy of it is stored in `<db>.pin`,
  AES-256-GCM-encrypted under `Argon2id(PIN, fresh 32-byte salt, secret =
  device secret)` with the same costs as the passphrase (64 MiB, 3 passes);
  the cost parameters, salt and nonce are the associated data. PINs are 6
  to 16 digits.
- **Attempt limit.** Each unlock first writes the incremented failure
  counter to the file (atomic replace), then derives and decrypts; success
  resets it. After 10 failures the file is overwritten and deleted, and
  only the passphrase opens the profile. The counter is not authenticated:
  changing it needs write access to the file, which also allows copying it.
- **Security level.** Against guessing through the app, 10 tries of 10^6
  (6 digits) is a 1 in 100,000 chance. Against someone who copies the
  files, the PIN file is only as strong as 10^6 Argon2id evaluations (about
  a day on one desktop core, faster with many machines), which is weaker
  than a good passphrase: enabling a PIN lowers the offline strength of
  that profile to the PIN unless a device secret is used. On Android the
  device secret is 32 random bytes encrypted by a non-exportable keystore
  key (hardware-backed where the phone has it), so a copy of the files
  alone does not allow offline guessing. Computers have no such store
  here: the apps say so before enabling a PIN.
- **Biometric (`bio`, Android 11+).** The database key, encrypted by a
  keystore AES-256-GCM key that can be used only right after a strong
  biometric check and is invalidated when a new biometric is enrolled
  (`<db>.bio`). The attempt limit is the system's. Phones without it show
  "not available".
- Leaving the option or releasing the lock wipes the PIN file (and the
  Android app deletes the biometric-wrapped key); deleting the account
  wipes it too.

### 8.14 Settings sync between own devices

User settings and chat-list choices travel between an account's own
devices as `settings` messages inside a private MLS **self group** whose
members are only those devices (APP_PROTOCOL.md 6.4). The first device link
creates it on the existing device; its id travels inside the HPKE-sealed
account data of the link (8.11), and the new device is added by an
ordinary commit. Receivers accept a `settings` message only in their own
self group and only from another member of it, so no other account can
change a user's settings, even from a group both are in. Conflicts: last
writer wins per key by the writer's timestamp. Locked settings stay
locked: every entry passes through the feature registry. The server sees
one more small group with the account's devices in it.

### 8.15 Public spaces: public groups and channels (not end-to-end)

**Not end-to-end encrypted.** Public groups (any number of members, every
member posts) and public channels (admins post, subscribers read and may
comment) live on the server in plaintext, behind the operator flag
`server.public_spaces` (released: every `/v1/public/...` request is
refused with `403 LOCKED_BY_SERVER`). The apps show a "Public" badge on
every public object (`is_public: true` in every server answer and every
client and FFI object) and say before creating, posting or commenting that
the server and anyone can read it. Code: `crates/tree-server/src/public.rs`,
`crates/tree-client/src/public.rs`; API in [SERVER_API.md](SERVER_API.md).

**A separate path.** Public spaces have their own tables
(`0015_public_spaces.sql`) and endpoints (`/v1/public/...`). Nothing in
them refers to MLS groups, mailboxes, deliveries or commits, nothing
from them goes into a mailbox, and no request names a private group: the
create request refuses unknown fields. A private group can never be
turned into a public one (`chat.private_to_public` is `AlwaysOff`), and a
private group's settings never carry `chat.public_listing` applied
(6.11.2). Posting in a public space is a new act of publishing, never a
copy of private history.

**What the server sees and stores, in plaintext:** the space (kind,
@handle, name, description, avatar reference, owner account, settings),
subscriptions (account, role, whether it wants wake-ups, the time of its
last post for slow mode), bans, and every post and comment (text,
attachment reference, author account, the display name the author
published with it, reply target, creation and edit times). Deleted posts
lose text, attachment and name at once; the tombstone (id, author,
times) is deleted 30 days later (`MESSAGE_TTL_SECS`). Anyone signed in may
read a space's posts; an account's display name becomes public when it
posts (apps say so). Reads are not logged per account, but the server sees
every request's device, as for everything else (11).

**Rules the server enforces** (it is the only place they can be enforced,
since it holds the content):

| Rule | Code |
| --- | --- |
| Public group: members post; channel: admins post | `NOT_MEMBER`, `NOT_ADMIN` |
| Comments in a channel only while `channel.comments` is applied; a comment answers a post, not a comment | `LOCKED_BY_CHAT`, `400` |
| Banned accounts cannot join, post or edit; a ban unsubscribes | `BANNED` |
| Slow mode (`chat.slow_mode`, 10 s to 1 h): one post per interval for non-admins | `429 SLOW_MODE` with `Retry-After` |
| Only the author edits; the author or an admin deletes | `NOT_AUTHOR`, `NOT_ADMIN` |
| Admins add and drop admins; the owner's role never changes; admins cannot be banned | `OWNER`, `ADMIN` |
| @handle: 5 to 32 of `a-z`, `0-9`, `_`, starting with a letter, unique among public spaces | `HANDLE_TAKEN` |
| Accounts under anti-spam limits (8.9) cannot create spaces; at most 10 owned, 1,000 joined, 50 admins | `LIMITED`, `LIMIT_EXCEEDED` |
| Rate: creating costs 21 tokens, a post 3, a directory search 5, a join 2 (times the account's factor, 8.9) | `429 RATE_LIMITED` |
| Directory and search only list spaces with `chat.public_listing` applied; an exact @handle finds any space | — |
| Post ids are chosen by the client: a retry with the same id and content is stored once (`"replayed": true`); the same id with other content is `409 IDEMPOTENCY_KEY_REUSE` | — |

Settings are feature keys with apply and release
(`POST /v1/public/spaces/{id}/features/{key}/apply|release`):
`chat.public_listing`, `channel.comments`, `channel.signatures`
(channels: the posting admin's account and name are shown with posts;
released, only the channel's admins see who posted) and `chat.slow_mode`.

**Cursors.** Each post has `seq` (creation order) and `rev` (grows with
every change). A client pages newest-first by `seq` and keeps a cache up to
date with "everything after `rev` N", which also brings edits and
deletions. The client caches subscribed spaces in its encrypted profile
(at most 1,000 posts per space) and counts unread posts there.

**Wake-ups.** A subscriber who applied notifications for a space gets the
content-free `wake` of 8.8 on each of its devices with a push endpoint, at
most once per `PUBLIC_PUSH_INTERVAL_SECS` (default 60) per space; posts in
between are covered by the next wake-up. The author is not woken. The
gateway learns only that the device was woken; the server already knows
the subscription.

**Reports.** `POST /v1/public/reports {post, reason}` goes into the same
operator queue and the same daily limit as reports of private messages
(8.5). The server holds the post, so the report names it and stores its
text; no franking is needed, and such a report counts as verified for the
anti-spam limits (8.9). Moderation duties and the handling of illegal
public content: **변호사 확인 필요** (STORE_CHECKLIST.md).

### 8.16 Bots: accounts, tokens, the gateway, bot lanes

Tree runs no bots. It offers a **bot factory**: a person registers a bot,
gets its token, and sets its description, commands and switches. The bot
runs on its developer's own server through the **bot gateway**
(`crates/tree-bot-gateway`, [BOT_GATEWAY.md](BOT_GATEWAY.md)), which holds
the bot's device keys. A bot is an ordinary MLS member: the device of a bot
account. Groups with bots stay end-to-end encrypted; the bot (and whoever
runs its gateway) reads what members' devices send it. Everything here is
behind the operator flag `server.bot_platform`, which starts **released**:
every `/v1/bots/...` request, every request of a bot's device and every
claim of a bot's key packages is refused with `403 LOCKED_BY_SERVER`, and
the server delivers nothing to bots' devices meanwhile (`refused_devices`),
so a bot cannot read later what it was sent while it was off. Code:
`crates/tree-server/src/bots.rs`, `crates/tree-client/src/bots.rs`; API in
[SERVER_API.md](SERVER_API.md); payloads in
[APP_PROTOCOL.md](APP_PROTOCOL.md) 11.

**Bot accounts.** Only an existing person's account creates a bot
(`POST /v1/bots`), never a bot. Creating one costs what a signup costs: the
signup's proof of work (8.2) at the server's `POW_BITS`, under its own
label (`SHA-256("tree-bot-signup-v1" || key || nonce)` over 32 random bytes
`key`, each `key` usable once), the same per-address signup budget,
`server.signups` applied, and an account under anti-spam limits (8.9) is
refused (`LIMITED`). An owner has at most `MAX_BOTS_PER_OWNER` (20) bots.
A bot's @username is plaintext (bots are public): 5 to 32 of `a-z`, `0-9`,
`_`, starting with a letter and **ending in `bot`**, and shares one
namespace with people's @usernames (the server compares their hashes,
8.4). A bot account has no recovery key, no device links, no @username of
the person kind and cannot delete itself (`NOT_FOR_BOTS`); its owner
deletes it, and an owner's bots go with the owner's account. Tree has no
phone numbers, so a bot never sees one; it never sees recovery data.

**Tokens.** `token = <bot account id> ":" base64url(32 random bytes)`,
in the creation answer only. The server stores
`HMAC-SHA-256(K, "tree/bot-token/v1" || len(bot id) || bot id || secret)`
under the bot token key `K` (`BOT_TOKEN_KEY` from the environment, or a
random key kept in the database), compares in constant time, and never
logs a token. Rotating (`/token/rotate`, a new token, shown once) or
revoking (`/token/revoke`, none) advances the token generation; **at once**:

1. every gateway device registered under the old generation stops
   authenticating (`401 BOT_DEVICE_DISABLED`), including a long-poll that is
   open at that moment (it is woken and answered `401`);
2. their key packages are deleted, so nobody can add them any more;
3. the old token no longer opens anything.

The gateway registers again with the new token and **the same device key**:
same device id, its mailbox kept, it catches up. Any other device of the bot
is deleted then.

**Gateway registration.** `POST /v1/bots/gateway/challenge` (bot token)
gives a 32-byte challenge, good once for 2 minutes and only for that bot.
`POST /v1/bots/gateway/register` carries the device's Ed25519 key and its
signature over `lp("tree/bot-gateway/v1", bot id, challenge, key)` (each
part with its 4-byte big-endian length): proof that the gateway holds the
key it registers. **One gateway device per bot**: a registration removes
every other device of the bot. Somebody with a stolen token can take the
bot over until the owner rotates it, but not silently: the owner's gateway
is cut off the moment the thief registers, and the rotation cuts the thief
off (tested: `rotate_and_revoke_cut_off_the_old_token_and_its_devices_at_once`).
From then on the device is an ordinary device: signed requests (8.1), key
packages, a mailbox, commits. Its requests also go through one token bucket
per bot (`BOT_RATE_PER_SEC`, `BOT_RATE_BURST`).

**Whom a bot reaches.** A person *contacts* a bot by claiming its key
packages (starting a chat with it, adding it to a group); the server records
the pair (`bot_contacts`). A bot may claim only key packages of people who
contacted it (`403 BOT_NO_CONTACT`), so it cannot start a chat with anyone
else. Its sends reach only its own devices, contacts' devices and devices of
groups its device is in (as the commit eligibility sets of 7.4 know them);
other recipients are refused (`refused_devices`), and a commit that would
reach anyone else is refused whole. `POST /v1/bots/{id}/stop` ends a
contact; the apps call it when a person blocks a bot. On the person's side,
a chat a bot starts is a message request unless the person accepted the bot
as a contact, also with `user.message_requests` released.

**The bot label.** The server marks every message (and commit and welcome) a
bot's device sends with the bot's account id in the mailbox (`"bot"`);
people's messages never carry a sender. Receivers label a member as a bot
from that mark, from the server's lookup of the group's devices and account
labels (`POST /v1/bots/lookup`, which names bots only), and from a
key-package claim that says the account is a bot. A label is only ever
added; no roster removes it, so a bot cannot pass as a person by what it
claims inside the group (its roster account label, its chosen name): apps
show the "bot" label and the bot's server-known username (tested:
`a_bot_claiming_to_be_a_person_is_still_a_bot`).

**Bot lanes (privacy mode).** What reaches a bot is decided by the senders'
devices, per payload, when they choose recipients:

| Payload | `bot.privacy_mode` applied (default) | released | 1:1 chat with the bot |
| --- | --- | --- | --- |
| Text that is a command for it (`/cmd`, `/cmd@itsname`), mentions it, or replies to one of its messages | yes | yes | yes |
| Any other text, file, reaction, edit, poll, sticker, location, receipt, typing | **no** | yes | yes |
| Roster, display names, topics, leave requests (it needs them to answer) | yes | yes | yes |
| A press of its button (`callback`) | to that bot only | to that bot only | — |
| Shared history (`chat.history_share`) | **never** | **never** | **never** |
| Another member's button press, a bot's answer to someone else | **never** | **never** | **never** |
| Commits (adds, removals, group settings) | yes (MLS needs them) | yes | yes |
| `lane_tick` (no content, below) | yes | yes | yes |
| Anything, while the group releases `chat.bots` | **no** | **no** | **no** |

Senders learn which recipients are bots' devices and each bot's settings
from the server (lookups are cached; settings for 5 minutes, and an app
refreshes on demand). A device not yet looked up counts as a person's; an
item sealed while such devices could not be checked waits in the outbox
for the check before it goes out. While the server says the bot platform
is released, devices are not looked up for 60 seconds (the server delivers
nothing to bots meanwhile).

**Keeping a bot's ratchet in reach.** An MLS receiver refuses an
application message more than 1,000 generations ahead of the last one it
read from that sender (sender ratchet, 6.1: maximum forward distance 1000).
Privacy mode keeps most messages from a bot, so without help a member who
wrote 1,000 messages the bot never got could no longer reach it until the
next commit. Every device therefore sends its group's bots a contentless
`lane_tick` (APP_PROTOCOL.md 11) after every 256 of its own application
messages in the group, through the outbox (also from inside a receive
batch, without network I/O there). It tells the bot only that the sender
wrote about 256 more messages; the server sees as much from message counts
anyway. Tested: `a_bot_still_reads_commands_after_many_messages_it_was_not_sent`
(fails without the tick).

**What privacy mode does not do.** The bot's device holds the group's MLS
keys: it could decrypt any message of the group if it got the ciphertext.
Privacy mode keeps honest members' devices from sending it; it does not
stop a member's modified client from forwarding messages to the bot, nor
the server from copying other members' ciphertext into the bot's mailbox
(the server sees every recipient list and does not do this; no member could
tell if it did). A separate MLS group per group and bot would close the
second gap at the price of a second tree to keep in step with the group;
not done in v1.

**Who sees what.**

| Party | Sees |
| --- | --- |
| The bot (its code) and whoever runs its gateway | in plaintext: everything members' devices send it (table above), the group's member list, display names, roster account labels and device ids, group name and settings (from commits); never people's recovery data or phone numbers |
| The server | that an account is a bot, its owner, username, description, commands and switches (plaintext); which people contacted which bot; which groups (ids) the bot's device is in, as for any device; every message a bot's device sends is marked as the bot's; the token only as an HMAC |
| Other members | that a member is a bot (label), its username and commands, its messages and buttons |
| The bot's owner (in the app) | the bot's settings, whether a gateway device is registered, how many people contacted it and how many reports about it are open; not its messages (unless the owner runs the gateway) |

**Buttons.** A bot's text may carry rows of inline buttons (at most 8 rows
of 8; text and data 1 to 64 characters). Receivers show buttons only on a
bot's messages. A press is a `callback` payload sent to that bot's devices
only; the bot accepts it only for its own message and a button that message
has (anything else is dropped: `forged_presses_and_answers_are_dropped`)
and may answer the presser only (`callback_answer`, at most 200
characters); the presser's device takes an answer only from the bot it
pressed and only once.

**Bot switches** (owner, `POST /v1/bots/{id}/features/{key}/apply|release`):
`bot.privacy_mode` (applied), `bot.join_groups` (applied; released, the
bot's gateway declines groups and members' apps refuse to add it to one;
1:1 chats only), `bot.inline` (released; the switch only, inline queries
are not built), `bot.directory` (released; applied, the bot is listed in
`GET /v1/bots/directory`; an exact @username finds any bot).
`bot.payments`, `bot.tips` and `bot.pay_out_points` are `AlwaysOff`: bots
never pay out points, and payments and tips wait for stage 4 (identity
verification, **변호사 확인 필요**). The group key `chat.bots` (applied)
lets admins keep bots out: released, members' devices refuse to add a bot,
send nothing to bots, and drop what bots send.

**Reports.** People report a bot's messages through the normal reporting
(8.5; a bot's messages are franked like anyone's). The operator's queue
names the bot's owner (`reported_bot_owner`); the owner's app shows the
number of open reports. Bot moderation duties: **변호사 확인 필요**
(STORE_CHECKLIST.md).

### 8.17 Stories (end-to-end encrypted)

Stories as the reference app has them (`ui/Stories/*`: the circles above
the chat list, the full-screen viewer, the camera and editor, the privacy
sheet, views and reactions, stealth mode, "Posts" on the profile, the
archive, channel stories), with the server holding only ciphertext that
expires. Engine `crates/tree-client/src/stories.rs`, tests
`crates/tree-client/tests/stories.rs`, server expiry
`crates/tree-server/src/attachments.rs` (migration `0026_attachment_expiry.sql`).

**A story** is one photo or video plus a caption (with entities), encrypted
as an ordinary attachment (6.12): a fresh 32-byte file secret, its own
key, padding, key commitment. The ciphertext is uploaded with an expiry
(below). The story's description — the attachment reference with its
secret, type, size and hashes, the caption, the poster's choices
(lifetime, "Keep on My Page", "Allow Screenshots", album) — is a `story`
payload (APP_PROTOCOL.md 12) that travels only inside MLS.

**Who gets the key: the poster's existing 1:1 chats, one MLS message each.**
The audience the poster picks (reference `StoryPrivacyBottomSheet`):

| Option | Gets the `story` message |
| --- | --- |
| Everyone (`StoryPrivacyOptionEveryone`) | every accepted 1:1 chat, contact or not, except the "Hide my stories from" list and the story's exclusions |
| Contacts (`StoryPrivacyOptionContacts`) | 1:1 chats with accepted, unblocked contacts, minus the story's exclusions |
| Close Friends (`StoryPrivacyOptionCloseFriends`) | 1:1 chats with the accounts on the close-friends list (a device-local list, synced to own devices) |
| Selected Contacts (`StoryPrivacyOptionSelectedContacts`) | 1:1 chats with the accounts picked for this story |

Blocked accounts never get one. The account's own self group (8.14) also
gets every story, so the poster's other devices show "My Story". A channel
story (posted by a channel admin with the `post_stories` right, 6.11.4)
goes to the channel's own MLS group: its audience is its members.

*Why 1:1 chats and not one "story audience" group per account.* A shared
MLS group would show every member the leaf of every other member: each
viewer would learn the poster's whole audience (in effect the contact
list), and every change of audience (a new close friend, an exclusion)
would be a commit the server sees and every member learns. The audiences
also differ per story (close friends vs. selected vs. everyone except),
which would need a group per audience or a commit before most stories.
The 1:1 chats already exist, are already end-to-end encrypted with forward
secrecy and post-compromise security, and nobody but the two sides learns
that a story went from one to the other. The cost is one small MLS message
per allowed chat per story (the attachment is uploaded once); at the
reference's limits (at most 100 live stories) this is the same fan-out as
a profile photo change (APP_PROTOCOL.md 8.6). The reference's "Everyone"
also reaches strangers who open the profile; Secretgram has no public
profile to open, so "Everyone" ends at the people the user has a chat with.

**Changes after posting.** Every sync compares, for each live or kept
story, the chats that should have it with the chats that got it, and sends
the difference: the story to chats newly allowed (a new contact, a privacy
edit), `story_delete` to chats no longer allowed. An edit (caption,
privacy, "Keep on My Page", album) sends the `story` payload again with the
same id and a higher version; receivers replace what they had. Deleting
sends `story_delete` everywhere and deletes the ciphertext on the server
with the story's delete token (below).

**Expiry.** Lifetimes are the reference's (`CaptionStory.periods`): 6, 12,
24 or 48 hours; 24 hours free, the others with Secretgram Premium
("Expiration Durations"). The upload carries `expires_in` = the lifetime;
the server deletes the blob at that time (minute resolution), whatever
else happens. Receivers drop the story at `min(posted_at, arrival) +
lifetime` by their own clock and delete the cached media; a posted time in
the future counts as the arrival. A story kept on the page ("Keep on My
Page") is uploaded without an expiry (the server's 30-day attachment
lifetime applies) and uploaded again after 20 days, its new reference sent
as an edit, like a profile photo; receivers keep it under "Posts" until the
poster removes it. The poster keeps its own expired stories (with their
media) in its archive ("Archived Stories"), on its devices only.

**Delete token.** The server stores no uploader for an attachment (6.12),
so the poster proves it may delete one early with a token: a random 32
bytes made per story, its SHA-256 sent with the upload (`delete_sha256`),
the token itself only in the poster's encrypted profile.
`DELETE /v1/attachments/{id}` with `{"token": …}` deletes the blob if the
hash matches. The hash links nothing to anybody.

**Views and reactions go back end-to-end encrypted, to the poster only.**
Opening a story sends `story_view {id, to}` in the same 1:1 chat it came
through (only the two sides are in it). Reactions (the heart and the
reaction panel, `StoriesLikeButton`) are `story_react {id, emoji, to}`.
In a channel the view and the reaction are addressed to the posting
admin's member: devices send them only to that member's devices (the same
routing as a bot's button answer, 8.16), so the other members get nothing.
The server sees one more small, padded MLS message in a chat that already
exists; it cannot tell a view from a typing notice or a text. The poster's
devices keep the views list (`SelfStoryViewsPage`): who, when, which
reaction. Without premium the list goes 24 hours after the story expires
(`ExpiredViewsStub`); with premium it stays ("Permanent Views History").

**Replies.** "Reply privately..." is a normal text in that 1:1 chat with
`xr` naming the story (older apps show it as a quote), followed by
`story_reply {story, msg}` that links the message to the story so both
apps draw the story's picture above it.

**Stealth mode (premium, a client behaviour).** "Hide My View"
(`StealthModeAlert`): for the next 25 minutes this device sends no
`story_view`, and for views it sent in the 5 minutes before, it sends
`story_unview {ids, to}`, which the poster's devices apply (the
reference's `stories_stealth_past_period` / `future_period`). Then a
1-hour cooldown (`stealth_cooldown_period`). A reaction or reply during
stealth still shows the viewer, as in the reference
(`StealthModeConfirmMessage`). An unview is a request to an honest
poster's app: a modified poster app can ignore it, as the reference's
server could.

**Receivers check** that a `story` came from a member of the chat who is
not blocked, in an accepted chat (never a message request), in a 1:1 chat
(exactly one other account), the self group (own devices) or a channel
from an admin with `post_stories`; that the reference fits the attachment
format and the size limit (photos 10 MiB, videos 64 MiB), that the
caption fits the poster's limit (200 characters, 2048 with premium,
entities only with premium), and that the lifetime is one of the four.
Who the story belongs to is the account this device vouches for (5.4); an
unvouched member's story is filed under that member, never under the
account it claims, so nobody can post as one of the user's contacts.

**Limits** (reference `MessagesController`): 50 live stories (100 with
premium), 7 a week (70) and 30 a month (300) — counted by the poster's
own devices.

**What the server learns.** Blobs with an expiry (6, 12, 24 or 48 hours,
or none) and a padded size, which may tell it that a blob is probably a
story; when it was uploaded and fetched, by whom (as for any attachment);
the number of MLS messages a device sent at about that time and into which
of its chats (the fan-out size, as with any message). Not: who may see a
story, its caption, who viewed it or reacted, or which messages are views.
Hiding the fan-out (cover traffic) is out of scope at this stage
(section 11).

### 8.18 Voice and video calls

1:1 calls in a 1:1 chat and group calls ("voice chats") in a group, voice
and video, end-to-end encrypted. Reference behaviour: `VoIPService`,
`VoIPFragment`, `GroupCallActivity`, `CallLogActivity` (see
docs/PARITY_SCREENS.md 43). Code: `crates/tree-client/src/calls.rs`
(signalling, state, keys, call log, privacy), `crates/tree-call`
(media), `crates/tree-server/src/calls.rs` (relay credentials).

**Stack (all standard, all libraries; nothing home-made).**

| Layer | Standard | Library (built in this repository's container) |
| --- | --- | --- |
| Signalling | MLS application messages (RFC 9420) through the normal mailboxes | `tree-client` `Payload::Call` |
| NAT traversal | ICE (RFC 8445), STUN (RFC 8489), TURN (RFC 8656) | str0m 0.26 (ICE agent), turn-client-proto 0.8, stun-proto 2 |
| Transport security | DTLS-SRTP (RFC 5764), DTLS 1.2 | str0m with the **OpenSSL** backend (the same vendored OpenSSL SQLCipher already builds) |
| End-to-end media encryption | SFrame (RFC 9605) AES_256_GCM_SHA512_128, keys from the MLS exporter (RFC 9420 §8.5, RFC 9605 §5.2) | sframe 2.1 (`rust-crypto`: RustCrypto AES-GCM, HKDF, SHA-512) |
| Voice | Opus (RFC 6716, RFC 7587), 48 kHz mono, 20 ms | libopus 1.3 (audiopus_sys, built from source) |
| Video | H.264 (RFC 6184) | Cisco OpenH264 (openh264 crate, built from source) |
| Relay | TURN REST API credentials (draft-uberti-behave-turn-rest-00) | coturn (`deploy/coturn/`) |

Why these: str0m is sans-I/O (deterministic tests, no async runtime, one
thread per link) and can use OpenSSL's DTLS instead of a less reviewed one;
webrtc-rs uses its own DTLS. libwebrtc through a JVM binding works on the
desktop only and cannot take SFrame keys from Kotlin without native glue.
So every platform uses the same Rust engine through UniFFI; only capture
and playback are platform code (desktop: Java Sound and a test-pattern
camera; Android: `AudioRecord`/`AudioTrack` with the platform echo
canceller and Camera2 — written, **not compiled here: no Android SDK**).
Size measured here (x86-64, unoptimised debug build): libopus 2.6 MB and OpenH264 2.8 MB of static archives before linking; the whole stripped `libtree_ffi.so` is 59 MB in that build (release builds are several times smaller; not measured here). The crates compile in this container with cmake and the vendored OpenSSL; no system library is needed.

**Topology.** 1:1: one connection between the caller's device and the
callee device that answered. Group calls: through the relay (`tree-sfu`)
when the server names one (`GET /v1/calls/ice` says `sfu: true`; up to
`MAX_PARTICIPANTS_SFU` = 1000), otherwise a mesh, one connection between
every two participants, at most `MAX_PARTICIPANTS` = 8. The starter
decides (`ring.sfu`) and everyone follows. Each frame is encrypted once and
sent on every link.

**The relay (SFU, `crates/tree-sfu`).** A separate service, not the API
server. Each participant opens one WebRTC connection to it (the relay is
ICE-lite; DTLS by OpenSSL through str0m) with one data channel `sframe`
(RFC 8831, unordered, no retransmits) and sends `kind(1 byte: 0 audio, 1
video) || SFrame ciphertext`; the relay copies each message to the other
connections of the same room and nothing else: it holds no key, cannot
decode a frame, stores nothing, logs no frame. Joining needs a token:
`POST /v1/calls/sfu {room}` (signed) returns the relay URL and
`<expiry>:<random>:<base64 HMAC-SHA256(SFU_SECRET, "tree-sfu-v1|" room "|"
expiry "|" random)>` (1 hour); the device posts `{room, token, offer}` to
`<url>/join` and gets the SDP answer. `room` = first 16 bytes of
SHA-256("tree/sfu-room/v1" || call id), hex: the relay never learns the
chat. Through the relay nobody can ask for a video keyframe, so senders
make one every 2 s. Being our server, the relay sees participants' IP
addresses (like the API server), but participants still never see each
other's.

**Live streams and recording.** A channel's call (admins start it) is a
live stream: `ring.muted` makes new participants join muted by admin
(listeners); admins switch it with `settings {muted}`
(`VoipGroupAllCanSpeak` / `VoipGroupOnlyAdminsCanSpeak`) and unmute people
(`mute {on: false}`), listeners raise a hand. Recording
(`VoipGroupRecordCall`) happens on the recording participant's device:
its engine writes what it plays plus its own microphone into a WAV file
there; `state.rec` makes everyone show "Voice chat is being recorded". No
server ever receives media to record.

**Call links** (`GroupCallCreatedLink*`). A call link is an invite link of
the chat (`invites.rs`, 30 days, 10,000 uses) written `tree://call/…`
instead of `tree://join/…`: using it asks to join the chat; its admin's
device adds the newcomer to the MLS group, and the app then joins the
running call. A link alone never gives the call's keys: only the MLS
group membership does. The "Create New Call" sheet shows the link, Copy,
its QR code and "Open Call".

**Rating.** The stars after a call stay on the device (`rate_call`); the
reference sends them to its servers, Secretgram sends them nowhere.

**Signalling** (`Payload::Call { c, op }`, `c` = 16 random bytes, hex):

| op | from | meaning |
| --- | --- | --- |
| `ring {video, conf, p2p}` | caller | rings the 1:1 chat's other account (all its devices), or starts a group call (`conf`) |
| `ringing` | callee device | it rings (the caller's screen goes from "Waiting" to "Ringing") |
| `accept {p2p}` | callee device | answered; the caller makes the offer to that device; the callee's other devices stop ringing |
| `decline {busy, why}` | callee device | declined, `busy` (in another call), or refused: `why` = `privacy` (the callee's "Who can call me?" rule) / `disabled` (`chat.calls` released) — the caller sees `CallNotAvailable` |
| `hangup {reason, dur}` | either | `missed` (cancelled before an answer), `hangup`, `disconnect` |
| `sdp {to, kind, sdp}`, `ice {to, cand}` | either | offer / answer / trickled candidate for one member; others ignore it |
| `state {mic, cam, screen, hand}` | participant | for "X's microphone is off", the participant list, raised hands |
| `join {video, mic}`, `leave`, `end {dur}` | group call | join; leave; end for everyone (admins, the starter, or the last one) |
| `mute {member, on}` | admin | mutes a participant for everyone (it may raise its hand) |
| `forget {ids}` | either | "Delete for everyone" in the call log: the other side removes those call lines |

In a group call the newcomer offers to every participant it knows of; the
others answer `join` with `state`, so the newcomer learns of everyone (no
glare: the joiner always offers).

**States and timeouts** as `VoIPService`: requesting → waiting → ringing
(caller), incoming (callee) → exchanging keys → connecting → established
(→ reconnecting) → ended / busy / failed. Ring timeout 90 s, receive 20 s,
connect 30 s (`MessagesController.java:1591-1594`). A ring while another
call goes on is answered `busy`. Every device writes the call line into the
chat's history when the call ends (`kind = "call"`, id `call-<c>`): reason
`missed`, `busy` (declined), `hangup`, `disconnect`, duration; the apps word
it as the reference (`CallMessageOutgoing`, `…OutgoingMissed` "Cancelled
Call", `…IncomingMissed` "Missed Call", `…IncomingDeclined` "Declined
Call", with `(duration)`). Group calls write "started" / "ended (duration)"
lines. The call log (`call_log`) is those lines of 1:1 chats, consecutive
calls with one person and of one kind grouped (CallLogActivity.java:272).

**Keys.** For call `c` in the chat's current epoch:

```
sframe_epoch_secret = MLS-Exporter("SFrame 1.0 Base Key", c, 32)
KID  = (0 << 16) | (sender_leaf_index << 8) | (epoch mod 256)      RFC 9605 §5.2, E = S = 8
key, salt = HKDF-SHA512 as RFC 9605 §4.4.2 under KID (sframe crate)
emoji = emojifyForCall(MLS-Exporter("tree/call/emoji/v1", c, 32))  4 of the reference's 333
```

RFC 9605 §5.2 exports with an empty context; here the context is the call
id, because each call restarts its SFrame counters and two calls in one
epoch must never share a key. Only members of the epoch can compute either
value: the server, the relay and anyone outside the chat cannot. When the
epoch changes (someone joins or leaves the chat, a key refresh), every
device derives the new key and sends under it; receivers keep the previous
epoch's keys for the switch (`KEEP_EPOCHS` = 2). The emoji change with the
epoch, as the reference says for its group calls
(`ConferenceEncryptedInfo`). The DTLS fingerprints travel inside the
MLS-protected SDP, so the transport hop is authenticated too.

H.264 NAL units: the NAL header byte stays readable (it is SFrame
metadata, authenticated) and the ciphertext gets emulation-prevention
bytes, so standard RTP packetization still works (`codec.rs`).

**Privacy.** "Who can call me?" (`PrivacyKind::Calls`, default Everybody)
is checked by the callee's device: a refused caller gets `decline
{why: privacy}` and no ring, no line. "Peer-to-Peer" (`PrivacyKind::P2p`,
default My Contacts): a call connects directly only if both sides' rules
allow the other (`ring.p2p` and `accept.p2p`); otherwise both offer only
relay candidates, so neither learns the other's IP address. A blocked
account cannot call. `chat.calls` (applied) lets a chat switch calls off.

**Relay credentials.** `GET /v1/calls/ice` (signed) answers
`{servers: [{urls}, {urls, username, credential}], ttl}` from `STUN_URLS`,
`TURN_URLS`, `TURN_SECRET`, `TURN_TTL_SECS` (default 86400): username
`<expiry>:<random id>`, credential `base64(HMAC-SHA1(TURN_SECRET,
username))`, which coturn checks with `use-auth-secret`. The id is random,
so the relay cannot tell accounts apart; it relays DTLS-SRTP packets whose
payloads are SFrame ciphertext. Media never passes through the API server.

**What the server sees:** that devices of a chat exchange messages at call
times (the signalling, like any message: size-padded ciphertext). **What
the relay sees:** the two IP addresses and ports, timing and packet sizes
of the media, for calls that use it.


## 9. Security claims

These are **claims with stated assumptions and reductions**, written so that
they can be checked and attacked. They are not machine-checked proofs, except
where the table in section 10 says a formal model checks a stated part of
them under stated abstractions. Attack-scenario tests on the reference
implementation (`crates/tree-core/tests`) exercise many of them but prove
none.

### 9.1 Adversaries

- **Network / server (A-net).** Dolev-Yao: reads, drops, delays, reorders,
  replays and injects on every network path; runs or controls the Tree
  server; can register any number of devices and write into any mailbox.
- **Insider (A-ins).** One or more current members of a group, running
  modified clients.
- **Removed member (A-rem).** A former member that keeps everything it had
  at removal time and acts as A-net afterwards.
- **State compromise (A-cmp).** At a time `t` obtains the complete local
  state of one device: database key, MLS signature key, HPKE private keys of
  its leaf and path, epoch secrets, secret-tree state, retained past-epoch
  state, envelope keys, unused key-package private keys.
- **Quantum (A-q).** Records traffic today and later has a large quantum
  computer (breaks X25519 and Ed25519, not ML-KEM-768, AES-256 or SHA-2 at
  the assumed levels).

### 9.2 Assumptions

- **A1 (MLS).** RFC 9420 provides confidentiality, authentication, forward
  secrecy and post-compromise security as analysed in the published
  literature, for example: Alwen, Coretti, Dodis, Tselekounis, "Security
  analysis and improvements for the IETF MLS standard for group messaging"
  (CRYPTO 2020); Brzuska, Cornelissen, Kohbrok, "Security analysis of the MLS
  key derivation" (IEEE S&P 2022); Cremers, Hale, Kohbrok, "The complexities
  of healing in secure group messaging: why cross-group effects matter"
  (USENIX Security 2021); Wallez, Protzenko, Beurdouche, Bhargavan,
  "TreeSync: authenticated group management for messaging layer security"
  (USENIX Security 2023). These analyses cover the protocol (some of them
  earlier drafts), not the OpenMLS implementation, and each has its own model
  and limits.
- **A2 (HPKE KEM).** The X-Wing KEM is IND-CCA secure if ML-KEM-768 is
  IND-CCA secure **or** X25519 satisfies the strong Diffie-Hellman
  assumption, in the random-oracle model for SHA3-256, as shown in Barbosa,
  Connolly, Duarte, Kaiser, Schwabe, Varner, Westerbaan, "X-Wing: the hybrid
  KEM you've been looking for" (IACR Communications in Cryptology, 2024).
  Tree does not re-prove this.
- **A3 (symmetric).** AES-256-GCM is a secure AEAD; HKDF-SHA384 and the MLS
  labelled derivations behave as PRFs; HMAC-SHA-256 keyed with a uniformly
  random 32-byte key is a PRF (hence a MAC); SHA-256 is collision resistant.
- **A4 (signatures).** Ed25519 (strict verification) is EUF-CMA secure
  against classical adversaries.
- **A5 (implementation).** OpenMLS 0.9 and its crypto providers implement
  RFC 9420 and the primitives correctly, in constant time where required,
  and erase deleted secrets. **Tree has not verified this.** Their audit
  status must be recorded before stage 1 (Q2).
- **A6 (randomness).** The operating system's random generator is secure and
  its output is not available to the attacker.
- **A7 (deletion).** Deleted keys cannot be recovered from the device (see
  section 6.3 item 5 for the limits).

Notation: `G` group, `N` epoch, "member of `G` in epoch `e`" = holds a leaf
in the tree of epoch `e`; "honest" = not controlled by the adversary and not
compromised at the relevant time.

### C1. Envelope authenticity against non-members

**Statement.** If an honest device accepts an envelope past the seal check
for group `G` and epoch `e` (and therefore passes its `mls_bytes` to MLS),
then those exact `mls_bytes` were sealed by a member of `G` in epoch `e`.

**Adversary.** A-net that is not a member of `G` in epoch `e` (it may be a
member of other groups or of other epochs of `G`, and it may know
envelope keys of those).

**Assumptions.** A1 (the exporter secret of `e` is known only to members of
`e`), A3 (HMAC-SHA-256 PRF, exporter as PRF).

**Reduces to.** Unforgeability of HMAC under a key indistinguishable from
random; secrecy of the MLS exporter secret.

**Not claimed.** Sender authentication (any member of `e` can seal); replay
protection (a replayed envelope passes the seal; MLS rejects it); protection
against members or removed members during the past-epoch window; welcomes
(not sealed, F-006 handles damaged welcomes).

**Checked:** `formal/envelope_seal.pv` (symbolic; abstractions in
`formal/README.md`).

### C2. Message confidentiality

**Statement.** An application message sent by an honest member in epoch `e`
of `G` reveals nothing beyond its padded length (section 6.8), its cleartext
header (group id, epoch, content type) and its timing, to an adversary that
is not a member of `G` in epoch `e`, unless (a) some member of `e` was
compromised while it still held key material for that message (C4), or
(b) a compromise of a member before `e` had not healed by `e` (C5), or (c)
the adversary controls a member of `e` (including through a key package it
substituted and the adder accepted without verification, C3).

**Adversary.** A-net, A-rem, A-cmp, A-q (for recorded traffic).

**Assumptions.** A1, A2, A3, A5, A6.

**Reduces to.** MLS key indistinguishability of epoch and message keys, with
the HPKE KEM used in TreeKEM and in welcomes being IND-CCA (A2), and AEAD
security.

**Not claimed.** Metadata protection (section 11). Confidentiality against
members. Confidentiality of stored plaintext history on a compromised device.

### C3. Authentication and agreement

**Statement.** If an honest device accepts an application message in epoch
`e` of `G` attributed to member id `X`, then it was created in epoch `e` of
`G` by the holder of `X`'s signature key. Honest members that accept the same
epoch of `G` agree on its group context (membership, tree, ciphersuite,
transcript).

**Adversary.** A-net, A-ins (other than `X`), A-rem.

**Assumptions.** A1, A3, A4 (classically), A5.

**Reduces to.** MLS framing signatures and AEAD; transcript hash and
confirmation tag agreement (RFC 9420 §8.2).

**Not claimed.**
- That member id `X` belongs to a particular person. v1 has no
  authentication service beyond the user comparing safety numbers; a
  malicious server can substitute key packages (section 5.3). Key
  transparency is planned for stage 4.
- That display names are genuine (F-008); they are claims made inside the group.
- Authentication against A-q: Ed25519 is not post-quantum (section 2.4).
- Deniability (the opposite holds).
- Global ordering of messages from different senders.

### C4. Forward secrecy

**Statement.** Let device `D` be compromised at time `t` while in epoch `N`
of `G` (A-cmp). With the deletion schedule of section 6.3:

- **Not exposed:** every application message of `G` that `D` had already
  encrypted or decrypted before `t`; every message of epochs `<= N-3`.
- **Exposed:** every application message of epochs `N`, `N-1`, `N-2` that
  `D` had not yet decrypted at `t` (the compromise reveals the ratchet heads,
  so all later generations of those epochs, and the retained skipped keys
  inside the out-of-order window); all messages of later epochs until healing
  (C5); welcomes addressed to `D`'s unused key packages; and any plaintext
  history stored by the app.
- **Exposed for integrity only:** envelope keys `K_N`, `K_{N-1}`, `K_{N-2}`
  (the attacker can burn keys, not read).

**Adversary.** A-cmp plus A-net (which recorded all ciphertext).

**Assumptions.** A1, A3, A5, A7.

**Reduces to.** One-wayness of the secret-tree ratchet (RFC 9420 §9) and
effective deletion (§9.2).

**Not claimed.** A bound in wall-clock time: a message waiting in an offline
device's mailbox stays exposed to a compromise of that device for as long as
it waits (up to 30 days). Protection against forensic recovery of deleted
pages together with the database key.

**Checked:** the within-epoch part, `formal/forward_secrecy_chain.pv`.

### C5. Post-compromise security

**Statement.** Let device `D` be compromised at time `t` in epoch `N` of `G`
(A-cmp). Messages of epoch `M > N` of `G` are again confidential (C2) if all
of the following hold:

1. **Healing commit.** Between `t` and epoch `M` the server accepted, and
   honest members merged, either
   (a) a commit created by `D` itself that carries an UpdatePath (a key
   refresh or a removal; Tree's adds carry none, section 6.4), with path
   secrets drawn from randomness the attacker does not know; or
   (b) a commit by an honest member that removes `D`.
   Healing applies from the epoch that commit creates.
2. **Access ended.** The attacker had no access to `D`'s state or randomness
   after `t` up to and including the creation of that commit.
3. **No active use of the signature key.** The attacker did not use `D`'s
   signature key to inject its own commit for `D` before (1). A refresh does
   not replace the signature key, so an attacker who uses it can install a
   leaf key of its choice and is **not** healed by `D`'s later refreshes
   (`D` sees a commit from its own leaf that it did not make and MUST alert
   the user). In that case only (1b) followed by adding a new device identity
   heals.
4. **No other unhealed compromise.** No other member of epoch `M` is
   compromised without its own healing commit.
5. **Per group.** `D`'s compromise affects every group `D` is in; each group
   heals only through a commit in that group (cross-group effects, A1).
6. **Key packages.** Welcomes using `D`'s key packages from before `t` are
   exposed regardless; `D` must stop using them (Q6).

A commit by another honest member that does not remove `D` (for example that
member's own key refresh) does **not** heal `D`'s compromise: its path
secrets are encrypted to `D`'s current, compromised leaf key.

**Adversary.** A-cmp then A-net (passive w.r.t. `D`'s signature key unless
stated).

**Assumptions.** A1, A2, A3, A5, A6.

**Reduces to.** TreeKEM post-compromise security of the published analyses
(A1).

**Not claimed.** Healing of authentication (signature key) by key refresh.
Healing while `D` stays offline: if `D` never commits and nobody removes it,
the group never heals; a removal policy for inactive devices is open (Q5).

**Checked:** `formal/pcs.pv` (healing by own refresh; no healing by another
member's refresh) and `formal/pcs_signing_key_leaked.pv` (no healing when
the signature key is used).

### C6. Removed members

**Statement.** Let `R` be removed by a commit created by an honest member,
accepted for epoch `N` (so it creates `N+1`). `R`, keeping everything it had
and acting as A-net afterwards, learns nothing about application messages
encrypted in epochs `> N`.

`R` can read: messages of epochs `<= N`, including epoch-`N` messages that
honest members sent before merging the removal and that are still accepted
inside the past-epoch window.

**Conditions.** No current member colludes with `R` or is compromised
without healing; all of `R`'s devices are removed (a person with several
devices has several leaves); honest members never **send** in a past epoch
(the past-epoch window is receive-only).

**Assumptions.** A1, A2, A3, A5.

**Checked:** `formal/removal_secrecy.pv`; the negative control
`formal/removal_secrecy_send_in_past_epoch.pv` shows that sending in a past
epoch would leak to `R`.

### C7. Downgrade resistance

**Statement.** A v1 group's ciphersuite is `0x004E` for its whole life, and
no honest member adds a device whose key package uses another ciphersuite.

**Adversary.** A-net (including the server substituting key packages),
A-ins.

**Assumptions.** A1, A4, A5.

**Reduces to.** The ciphersuite is part of the MLS group context (bound by
the key schedule and signatures); key packages are signed and carry their
ciphersuite; Tree checks the key-package ciphersuite on add, and rejects
ReInit commits (section 6.4).

**Not claimed.** Protection if a release build is made without the `pq`
feature (section 2.3) or if the provisional code point changes meaning
(section 2.1).

### C8. Hybrid KEM security

**Statement.** Confidentiality of everything MLS protects with HPKE (path
secrets in commits, group secrets in welcomes) holds as long as **either**
ML-KEM-768 **or** X25519 holds, to the extent stated by the X-Wing analysis
(A2). Recorded traffic stays confidential against A-q if ML-KEM-768 holds.

This is **inherited from the ciphersuite's combiner analysis; Tree does not
prove it** and adds no combiner of its own.

**Not claimed.** Post-quantum authentication (section 2.4). Security if both
KEMs fail.

### C9. Commit agreement

**Statement.** With an honest server, two honest members never merge
different commits for the same (group, epoch); every merged commit was
accepted by the server.

**Adversary.** A-net except that it cannot impersonate the server on the
TLS-authenticated client-server channel; A-ins may submit arbitrary commits.

**Assumptions.** TLS server authentication; the client rules of section 7.

**Not claimed.** Agreement against a malicious server: it can show different
commits to different members (a fork). Members then end up in different
group states and can no longer read each other; the fork shows as a mismatch
of the verification code (section 6.10). Confidentiality is not affected
(C2), only availability.

**Checked:** `formal/commit_ordering.pv` (bounded to three epochs, unbounded
members); negative control `formal/commit_ordering_merge_early.pv` (the
stage-0 behaviour forks).

### C10. Server request authentication

**Statement.** Within one running server instance, a request is accepted
for device `D` only if it was signed by `D`'s authentication key within
300 seconds of the server's clock, and each signed request is accepted at
most once.

**Assumptions.** A4, A3 (SHA-256), honest server.

**Not claimed.** Replay protection across a server restart or across
instances (section 8.1, Q7). Anything about message content.

### C11. Availability: what is not provided

- The server (or anyone controlling the network) can drop, delay, reorder or
  withhold any message, commit, welcome or key package, and can refuse
  service. Reordering beyond the out-of-order window or across a commit makes
  messages fail; it does not make wrong content accepted.
- A malicious server can fork a group (C9).
- A current member can make specific messages undecryptable for others by
  sealing a modified copy that arrives first (F-001 residual), can freeze a
  group by winning the commit slot with a commit the others reject, and can
  leak anything it reads.
- A removed member can burn keys of messages of the epochs it knew while they
  are inside the past-epoch window.
- Anyone who can write to a mailbox can fill it (10,000 entries) or exhaust a
  device's key packages through claims (rate limited, not prevented).

---

## 10. What is machine-checked

Tool: ProVerif 2.05 (symbolic model, Dolev-Yao attacker). Commands and full
results: [`formal/README.md`](../formal/README.md).

| Model | Claim | Result |
| --- | --- | --- |
| `envelope_seal.pv` | C1: no forged or modified MLS bytes are accepted or reach MLS key consumption in an epoch the attacker is not a member of; honest envelope keys stay secret | verified |
| `envelope_seal_check_after_mls.pv` | negative control: checking the seal after MLS lets forged input consume keys (F-001) | attack found, as expected |
| `commit_ordering.pv` | C9: same (state, epoch) => same merged commit; merged => accepted | verified (3 epochs) |
| `commit_ordering_merge_early.pv` | negative control: merging own commit at once forks (F-003) | attack found, as expected |
| `removal_secrecy.pv` | C6: removed member learns no later-epoch message | verified |
| `removal_secrecy_send_in_past_epoch.pv` | negative control: sending in a past epoch leaks | attack found, as expected |
| `pcs.pv` | C5: own refresh heals, another member's refresh does not | verified / attack found, as expected |
| `pcs_signing_key_leaked.pv` | C5 condition 3: no healing when the signature key is used | attack found, as expected |
| `forward_secrecy_chain.pv` | C4 within one sender chain | verified / exposure found, as expected |

These models check the **Tree-specific logic** under abstractions (MLS key
schedule and TreeKEM as ideal one-way functions and ideal encryption). They
do not check MLS itself, the libraries, or the implementation. Claims C2, C3,
C7, C8, C10 and C11 are not machine-checked by Tree.

---

## 11. Metadata at stage 1

"Server" includes anyone who compromises or compels it. "Protected" means
the server cannot learn it from what it sees or stores.

| Item | Stage 1 | What the server sees | Later |
| --- | --- | --- | --- |
| Message content, media keys, group name and settings, admin list | protected | ciphertext only (section 6.11) | — |
| Display names | protected | nothing: not in key packages or credentials (F-009), only inside the group | — |
| @usernames | **partially protected** | a hash per account; guessable names can be found by trying (section 8.4) | — |
| Sender identity | **not protected** from the server | the authenticated device id of every send request (not stored) and the connection address | stage 4: sealed sender with anonymous delivery tokens |
| Sender identity towards other members | not hidden (by design) | — | — |
| Recipient device | **not protected** | mailbox id = device id, stored with each entry | stage 4: rotating mailbox ids |
| Group membership | **not protected** | the cleartext MLS group id in every message header plus the recipient list of each send; commit endpoint keeps an eligibility set | stage 4: group mailboxes with anonymous subscription |
| Group size | **not protected** | number of recipients; commit and welcome sizes grow with the tree | stage 4 reduces (group mailbox); not fully hidden |
| Group epoch and message type | **not protected** | cleartext `epoch` and `content_type` (application or commit) | none planned in MLS framing |
| Message size | **partially protected** | ciphertext padded to multiples of 256 bytes | larger padding buckets (open) |
| Attachment size | **partially protected** | the padded blob size only: powers of two up to 1 MiB, Padmé buckets above (section 6.12); name, type, real size, dimensions and previews are inside the encrypted message | — |
| Attachment uploader | **partially protected** | the uploading device while an upload is unfinished (at most 24 hours), then nothing; bytes per account per day for the quota | sealed sender (stage 4) |
| Timing | **not protected** | exact arrival time live; stored rounded to the minute | stage 4-5: cover traffic (optional) |
| Sending activity per device | **not protected** | idempotency records (8.10): sending device, day, request hash per keyed send, kept up to the message TTL; no recipients, body or time of day | sealed sender (stage 4) removes the device id |
| IP address | **not protected** from the server or network | live only; not stored (signup limiter keeps it in memory) | stage 4: relayed requests for sensitive endpoints; stage 5: independent proxies |
| Online status | **not protected** | long-poll and fetch times per device; acknowledgements | partly with relays; push providers learn wake-ups |
| Contact graph | **not protected** (derivable) | sender device -> recipient devices per request, group ids linking them, key-package claims; the address book is never uploaded | stage 4: sealed sender, anonymous credentials |
| Key package claims | **not protected** | which device claimed key packages of which account, and when | stage 4: anonymous credentials for claims |
| Account <-> device linkage | **not protected** | which device ids belong to an account | — |
| Feature flags: server scope | public | — | — |
| Feature flags: chat and user scope | **partially protected** | values are kept on devices / inside the group, never sent to the server in clear; their effects (typing indicators, read receipts) create observable traffic | — |
| Push notifications | **not protected** from push providers | a content-free wake-up per device | optional push without a platform provider (planned) |
| GIF searches (if the operator offers the relay) | **not protected** from the server | the search words and fetched media per device, live only (8.12); the provider sees neither the user's address nor the device | a relay outside the Tree server (later) |
| Map views (if the operator offers the tile relay) | **not protected** from the server | which tiles a device fetched, live only (8.12) | — |
| Stickers, profile photos, locations, events | protected | opaque blobs (6.12) or ciphertext only; blob sizes and fetch times | — |
| Private channels (6.11.2) | protected | as any group: the channel flag, `channel.*` keys and comments are inside MLS | — |
| Public groups and channels (8.15) | **not protected, by design** | everything in plaintext: names, @handles, descriptions, posts, comments, authors and their published names, subscribers, roles, bans, read requests per device | — (labelled "Public" in every app) |
| Bots (8.16) | **not protected, by design**, for the bot's own data | a bot's account, owner, username, description, commands and switches; who contacted which bot; every message a bot's device sends is marked as the bot's (people's never); the bot (and its gateway's operator) reads what members send it (8.16 table) | — (labelled "bot" in every app) |
| Stories (8.17) | **protected** (key over MLS, ciphertext with an expiry) | that a blob probably is a story (its expiry), its padded size and upload/fetch times; how many MLS messages a device sent at once and into which of its chats (the fan-out) | who may see it, the caption, who viewed or reacted, which messages are views |

---

## 12. Open questions

- **Q1 Provider.** `0x004E` is available only on the RustCrypto-based
  provider; the formally verified libcrux ML-KEM is available only with
  `0x004D`. Which provider and suite ship at stage 1?
- **Q2 Library assurance.** Record the review/audit status of OpenMLS 0.9,
  `openmls_rust_crypto`, the `x-wing` and `ml-kem` crates and libcrux before
  stage 1; Tree relies on them for every claim (A5).
- **Q3 Two-phase commit details.** Answered for the client in section 7.1
  step 7 (pending commit stored in the same transaction; resubmit after a
  restart). Remaining: how long a client keeps retrying before it gives up
  and discards.
- **Q4 Safety number format.** Decided for v1 in section 5.4 (needs the
  external review like everything else).
- **Q5 Inactive devices.** Policy for removing devices that never come back
  online (they block healing, C5, and lose mailbox messages after 30 days).
- **Q6 Key-package revocation.** An API to delete one's own unused key
  packages after a compromise.
- **Q7 Replay cache.** Persist the replay cache or shard it so restarts and
  multiple instances keep C10.
- **Q8 Device id binding.** v1 has no in-band binding between an MLS member
  and its server device id (needed to address mailboxes). Decided for v1: the
  app keeps the mapping as a roster that the adding member sends inside the
  group ([APP_PROTOCOL.md](APP_PROTOCOL.md)). A wrong entry misroutes
  messages (availability) but reveals nothing. An in-band binding stays a
  possible v2 change.
- **Q9 Leaving a group** without proposals (section 6.5): a self-remove
  mechanism once a standard one exists.
- **Q10 Commit freezing by insiders** (C11): a recovery path short of a new
  group.
