# 0001: The Talos client key stays PEM, sealed in the vault

Status: accepted (milestone 1)

## Context

A talosconfig carries, per context, the cluster CA, a client certificate and its private key. Talos authorizes by the
roles in the certificate's subject organizations, so the key is the cluster credential. pock8s imports client keys of a
kubeconfig into the AndroidKeyStore as non-exportable keys and keeps only the certificate and the key alias in its vault.
The question for poctos was whether it can do the same.

What we know:

- `talosctl gen config`, `talosctl config new` and Omni issue **Ed25519** client keys. ECDSA or RSA client certificates
  only appear when someone builds them by hand.
- The AndroidKeyStore only offers Ed25519 from API level 33 (Android 13), and only where the KeyMint implementation
  supports curve 25519. poctos runs from API level 30 like pock8s.
- talos-kmp signs the TLS handshake with Bouncy Castle's JSSE, because Android's Conscrypt has no Ed25519 and Talos
  servers sign with Ed25519. A key from another provider (`TalosIdentity.KeyManager`) is supported for **ECDSA and RSA
  only**; talos-kmp's own documentation says "an Ed25519 key belongs in a `TalosIdentity.Pem`"
  (`talos-kmp-client/.../TalosTls.kt`).
- Importing a key into the Keystore needs its certificate chain parsed by the platform's `CertificateFactory`, which
  cannot parse Ed25519 certificates before Android 13 either.

So on every supported Android version, a Keystore-held Ed25519 key could not be used for the handshake today, and on
Android 11 and 12 it could not even be stored. A hardware path just for ECDSA and RSA keys would cover almost no real
talosconfig while doubling the code that handles identities.

No device probe was run for this decision: the client side (talos-kmp) rules the path out independently of what a given
device's KeyMint accepts.

Added on 15 December 2026, from the sources of v1.15.0-rc.0: `talosctl` of Talos 1.15 makes new CAs with **ECDSA on
P-384**, and the client key in a talosconfig follows the CA. A cluster made for 1.14 or older keeps its Ed25519 CA after
an upgrade, until `talosctl rotate-ca` of 1.15 replaces it with one on P-384. So the sentences above that only Ed25519
keys are met in practice hold for the clusters of today, not for
those made with 1.15 and later. The decision below covers every key algorithm and stands until it is revisited.

## Decision

The private key is stored as PEM text inside its vault entry, for every key algorithm:

- The entry is sealed with AES-256-GCM under the vault's content key, with associated data binding the format version
  and the entry name (`cluster/<id>/talos-identity`), exactly like every pock8s vault entry.
- The content key exists only wrapped by the vault key in the AndroidKeyStore (StrongBox or TEE, user authentication
  per use, `setUnlockedDeviceRequired`, invalidated when the screen lock is removed), and is unwrapped only through a
  BiometricPrompt `CryptoObject`. So the key at rest is as strong as the vault key; it is not readable without the
  user's authentication on this device. (Corrected on 7 December 2026: this said the vault key was invalidated by a
  new biometric enrolment. A key that also accepts the device credential is bound to the screen lock, not to the
  enrolled biometrics; changing the PIN keeps it and only removing the screen lock invalidates it. BACKLOG P2-14.)
- It is decrypted only when a session is built (after the app and the vault are unlocked and the local network check
  passed), handed to talos-kmp as `TalosIdentity.Pem`, and lives in the live client. Locking the app closes every
  session, wipes the content key and drops the client.
- The import never shows, logs or writes the key elsewhere; `SecretValue` and `ContextCredentials` redact it in
  `toString`.

## Consequences

- An attacker with code execution in the unlocked app process can read the key from memory. With a Keystore key they
  could have used it but not copied it. This is the price of Ed25519; SECURITY.md states it.
- JVM strings cannot be wiped: the decrypted PEM text stays on the heap until collected. Byte arrays of the codec are
  wiped; strings are dropped with the session.
- The import recommends `os:reader` identities, which limits what a leaked key can do: read-only, no secrets.

## Revisit when

- clusters made with Talos 1.15 or later are common: their client keys are ECDSA P-384, for which talos-kmp can already
  sign with a key of another provider. Whether the Keystore of the supported devices does it was not tried; or
- poctos raises minSdk to 33 **and** talos-kmp can sign Ed25519 handshakes with a Keystore key; or
- poctos generates its own key in the Keystore and has the cluster sign a certificate for it (a CSR flow needs the
  Talos CA key or an admin call, so it belongs with the write features, not milestone 1).
