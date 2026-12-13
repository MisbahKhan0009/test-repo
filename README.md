# Unsaid

A private, offline emotional journal for Android. Write it. Say it. Leave it here.

Unsaid is a quiet place to unload your mind: text entries, unsent letters and voice notes that never leave your
phone. No account, no cloud, no analytics, no AI, no internet. Everything is encrypted at rest and behind a passcode
(with optional biometrics).

> Theme: **Nocturne**, dark greens (Black Forest `#080D0B`, Deep Moss `#111B16`, Forest `#193529`, Jade `#38C98A`,
> Mint Glow `#75F0B5`) with four signature gradients and fine grain. Android Dynamic Color is intentionally unused.

## Features

| Area | What's there |
|---|---|
| Lock | 6-digit passcode (4–12 optional), weak-PIN policy, in-app keypad, persisted escalating throttle, optional biometrics, auto-lock (immediately / 30 s / 1 min / 5 min), manual **Lock now**, `FLAG_SECURE` + blanked recents |
| Capture | Distraction-free text editor with encrypted draft autosave, unsent letters, voice recording (pause/resume/stop, review, save/discard) |
| Journal | Date-grouped history, local search (title/body/recipient/mood), filters (type, mood, date range), entry detail, edit, secure delete |
| Audio | Recorded and **encrypted while capturing** (no plaintext temp files), seekable playback, never autoplays |
| Data | Encrypted archive export/import (Storage Access Framework), merge or replace, delete-all, full reset |
| Settings | Passcode change, biometrics, auto-lock, theme (Nocturne / Dark neutral), reduce motion, optional daily reminder, privacy & about |

Nothing is a placeholder: every control is wired to real persistence, crypto, audio and lifecycle code.

## Requirements

* JDK 17+ (built and tested with JDK 21)
* Android SDK with **platform 35** and **build-tools 35.0.0** (`ANDROID_HOME` or `local.properties` → `sdk.dir=...`)
* Gradle is provided by the wrapper (8.14.3). Min SDK 26 (Android 8.0), target/compile SDK 35.

## Build, run, test

```bash
./gradlew :app:assembleDebug           # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:installDebug            # install on a connected device/emulator
./gradlew :app:testDebugUnitTest       # JVM unit tests (crypto, auth, throttle, archive, search, dates, snapshots)
./gradlew :app:connectedDebugAndroidTest   # instrumented tests (needs a device/emulator)
./gradlew :app:lintDebug
./gradlew :app:assembleRelease         # R8-minified, unsigned: sign with your own key
```

Visual reference renders (Paparazzi, JVM, no device needed) live in `app/src/test/snapshots/images/`. Regenerate with
`./gradlew :app:recordPaparazziDebug`.

## Architecture

Single module, pragmatic layers, unidirectional data flow, hand-rolled service locator (no DI framework).

```
app/unsaid
├── security/   Crypto, ChunkedCipher (streaming AEAD), AuthManager, KeyProtector (Keystore), Throttle, PasscodePolicy
├── data/       Room + SQLCipher entities/DAO, JournalRepository, AudioStore, SettingsStore
│   └── archive/  Encrypted archive format, reader/writer, SAF-facing ArchiveService
├── platform/   PcmRecorder, PcmPlayer, BiometricVault, Reminders
├── ui/         Nocturne theme (tokens, gradients, grain), components, screens + ViewModels, navigation
├── Session.kt  UnlockedSession: keys + open DB + ViewModelStore, torn down on lock
└── AppContainer.kt  lock lifecycle, delete-all, full reset
```

Key idea: **everything that holds decrypted content lives in `UnlockedSession`**. Protected screens are composed
only while a session exists, and locking closes the database, clears every ViewModel (which stops recording and
playback), and zeroes the in-memory key. Process death also locks, since keys exist only in memory.

## Data storage and encryption (summary)

See [`SECURITY.md`](SECURITY.md) for the full note.

* Random 256-bit **master key**; sub-keys via HKDF-SHA256 (database, per-audio-file).
* Master key wrapped by a **PBKDF2-HMAC-SHA256 (600 000 iterations)** passcode key, then again by a non-exportable
  **Android Keystore** AES-GCM key.
* Database: Room over **SQLCipher** keyed with a derived raw key (never the passcode).
* Audio: chunked AES-256-GCM files with opaque UUID names and per-file keys. Drafts live in the encrypted DB.
* Excluded from Android backup and device transfer. No `INTERNET` permission.

## Permissions

| Permission | Why |
|---|---|
| `RECORD_AUDIO` | Requested only when you start a voice entry; used only while recording |
| `USE_BIOMETRIC` | Optional biometric unlock |
| `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED` | Only used if you turn on the optional daily reminder (off by default) |

No internet, network state, storage, contacts, location or camera. Export/import use the system file picker (SAF).

## Export / import

Settings → **Export & import**.

* **Export:** choose a password (≥ 8 chars; it cannot be recovered), then a location via the system picker. The
  `.unsaid` file is AES-256-GCM encrypted with a key derived (PBKDF2, 600 000 it.) from that password. The internal
  master/database keys are never exported.
* **Import:** pick an archive, enter its password, then **Merge** (default; skips entries that already exist) or
  **Replace** (asks for confirmation). Wrong password, tampering, truncation, unsupported versions and oversized or
  malformed archives are rejected with a generic message and change nothing.

## Known limitations

Honest list; see also `SECURITY.md` §6.

* **Instrumented tests were written and compile, but could not be executed in the build environment** (no
  hardware virtualization, so no Android emulator). The SQLCipher/Keystore/AudioRecord/UI paths have therefore not
  been run on a device by the author. Run `connectedDebugAndroidTest` on a device before release.
* Voice is stored as raw 16 kHz mono PCM (≈ 115 MB/hour) rather than compressed, to avoid any plaintext temporary
  file during encoding. Compression could be added by encoding straight into the encrypted stream.
* A recording interrupted by the app being locked or killed is discarded (and swept on next unlock); backgrounding
  stops recording and keeps what was captured for review.
* Passcode derivation uses PBKDF2 (platform-provided), not Argon2id; the Keystore wrapping layer is what makes
  offline brute-force of a short PIN impractical.
* Throttle timing uses the wall clock; changing the device clock could shorten a lockout (capped at its maximum).
* Memory can't be perfectly zeroized on the JVM; PIN digits are held in wipeable arrays but keys may linger briefly.
* Rooted/compromised devices, malware, screen-recording on devices that ignore `FLAG_SECURE`, and flash wear-levelling
  (secure delete is best-effort) are out of scope.
* Screen orientation is fixed to portrait.
