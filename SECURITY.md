# Unsaid: privacy & security architecture

Document status: describes the shipped v1.0.0 implementation. It makes no claim of being "unhackable".

## 1. Goals and threat model

Protect against: casual access to an unlocked phone; opening the app without the passcode/biometric; content in
screenshots, screen recordings, recents thumbnails, notifications, logs and caches; accidental cloud backup; reading
the app's private storage offline; reading an exported archive without its password.

Out of scope (disclosed in-app): rooted/compromised devices, privileged malware or accessibility abuse, OS
vulnerabilities, someone who knows the passcode, exports copied to untrusted places, guaranteed physical erasure of
flash, universal screen-capture blocking, recovery after key loss.

## 2. Key hierarchy

```
masterKey  (32 random bytes, SecureRandom, created once at setup)
 ├─ HKDF-SHA256 "unsaid/db/v1"            → SQLCipher raw key
 └─ HKDF-SHA256 "unsaid/audio/v1/<id>"    → per-audio-file AES-256-GCM key

masterKey ──AES-256-GCM(K1)──► sealed ──AES-256-GCM(Android Keystore key)──► SecurityMetadata.wrappedMasterKey
K1 = PBKDF2-HMAC-SHA256(passcode, 16-byte random salt, 600 000 iterations)
```

* The passcode is never stored. A wrong passcode is detected by GCM authentication failure.
* The Keystore layer (non-exportable, hardware-backed where available) means that an attacker who copies the app's
  files still needs the device's Keystore to even begin guessing a short PIN offline.
* **Why PBKDF2, not Argon2id:** the SRS prefers Argon2id via a maintained Android library. PBKDF2-HMAC-SHA256 is
  provided by the platform (no extra native dependency, API 26+) and is combined with the Keystore layer, which is
  the dominant defence for a numeric PIN. Parameters are stored in the metadata (`format version`, `kdf`, `iterations`)
  so they can be upgraded without breaking existing installs.
* **Passcode change** re-wraps the same master key under a new salt: no entry or audio is re-encrypted.
* **Biometrics (opt-in):** a *copy* of the master key is encrypted by a Keystore key that requires strong-biometric
  authentication per use (`setUserAuthenticationRequired`, `setInvalidatedByBiometricEnrollment`, used with a
  `BiometricPrompt.CryptoObject`). If the biometric set changes, the key is invalidated, biometrics are switched off,
  and the passcode (whose wrapping is independent) still unlocks.
* **Delete all journal data** requires the passcode and *rotates the master key* (re-wrapped under the same
  passcode), so any residual ciphertext is cryptographically unreadable even if flash was not physically overwritten.
  **Full reset** also deletes the Keystore keys, credentials and settings.
* No cryptographic primitive is hand-written; only JCA AES-GCM, HMAC-SHA256, PBKDF2 and `SecureRandom` are used.

## 3. Data at rest

| Data | Protection |
|---|---|
| Entries, drafts | Room on **SQLCipher** (AES-256, raw 256-bit derived key), `secure_delete=ON`, journal mode TRUNCATE (no WAL sidecar) |
| Audio | App-private `files/audio/<uuid>` (opaque names). Raw PCM is **encrypted as captured** with chunked AES-256-GCM (64 KiB chunks, nonce = 8-byte random prefix ‖ chunk index, AAD = index ‖ final flag) so reordering/dropping/truncation is detected. No temp files. |
| Security metadata | `files/security.json`: KDF params, salt, Keystore-wrapped master key, biometric blob, throttle counters. No plaintext secrets. |
| Settings | SharedPreferences, non-sensitive only (auto-lock, theme, reduce motion, reminder time) |

Backups: `android:allowBackup="false"`, `fullBackupContent` and Android 12+ `dataExtractionRules` exclude everything
for both cloud backup and device transfer.

## 4. Lock and session behaviour

* Protected UI is composed only while an `UnlockedSession` exists. Lock tears down the DB, clears all ViewModels
  (stopping recording/playback, dropping decrypted state and search queries) and wipes the in-memory key.
* Locks on `onStop` when auto-lock is *Immediately* (default); otherwise on return after the chosen interval.
  A short, bounded "external flow" grace covers the system permission dialog, file picker and biometric prompt.
* Process death implies locked (keys are memory-only).
* `FLAG_SECURE` is set on the activity window and on dialog windows; `setRecentsScreenshotEnabled(false)` on API 33+.
* Throttle: free attempts 1–4, then 30 s, 1 min, 5 min, 15 min, 60 min. State persists in `security.json`. No
  wipe-after-N behaviour. The lock screen reveals nothing about content, and wrong-code feedback is generic.
* The in-app keypad keeps the passcode away from the system keyboard (suggestions, learning, clipboard). PIN digits
  are held in a wipeable `CharArray`.

## 5. Export / import

`.unsaid` = `"UNSA"|ver|iterations|salt` header followed by the same chunked AES-256-GCM stream (header bound as AAD)
carrying a ZIP (`manifest.json` first, then `audio/<uuid>.pcm`). The key comes from the user's archive password
(PBKDF2, 600 000 it.), never from the internal keys. The importer: bounds the KDF iteration count before doing work;
caps manifest/entry/audio sizes and counts; whitelists ZIP entry names (no path ever derived from an archive name);
validates every field, type, mood, id and audio reference; requires audio sizes to match exactly; drains the whole
stream to verify the final authenticated chunk; writes audio to *new* encrypted files; commits entries in a single DB
transaction; and deletes any written audio on failure. Wrong password and tampering are intentionally
indistinguishable to the user.

## 6. Known limitations and trade-offs

1. PBKDF2 instead of Argon2id (see §2).
2. Raw PCM audio (≈115 MB/h) to avoid plaintext encoder temp files.
3. A recording interrupted by lock/kill is discarded (orphan sweep on unlock); backgrounding keeps the captured audio
   for review.
4. Throttle uses wall-clock time; a user changing the clock can shorten (not bypass) a lockout, capped at the maximum.
5. JVM memory cannot be reliably zeroized; Compose text fields (archive passwords, confirmation phrases) hold `String`s.
6. Secure delete is best-effort (overwrite then unlink); flash wear-levelling may retain blocks. Key destruction
   (master-key rotation / Keystore key deletion) is the real guarantee.
7. If `security.json` were lost while the database remained, the data is unrecoverable; the app then starts a fresh
   setup and clears the unreadable leftovers.
8. The Keystore wrapping key is not bound to user authentication (so passcode-only unlock works). An attacker with
   code execution as the app's UID (root/malware) is out of scope.
9. The author could not run the instrumented test-suite or the app on an emulator/device in the build environment
   (no hardware virtualization). Run it on a device before relying on it.

## 7. Dependencies

AndroidX (Compose, Navigation, Lifecycle, Room, Biometric, Fragment, Core), Kotlin coroutines, SQLCipher for Android
(`net.zetetic:sqlcipher-android`). No analytics, crash reporting, ads, remote config, networking, AI or cloud SDKs.
Test-only: JUnit, `org.json`, coroutines-test, AndroidX test, Compose UI test, Paparazzi.
