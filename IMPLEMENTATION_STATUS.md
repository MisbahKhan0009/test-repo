# Implementation status

Work log against `Unsaid_SRS.md` v1.0 (the SRS remains the source of truth).

## Decisions recorded (where the SRS left room)

* Toolchain pinned to a proven, mutually compatible set: AGP 8.7.3, Kotlin 2.0.21 (Compose compiler plugin),
  KSP 2.0.21-1.0.28, Room 2.6.1, Compose BOM 2024.12.01, Navigation 2.8.5, Lifecycle 2.8.7, SQLCipher 4.6.1.
  Newer majors exist; they were not adopted to keep the build predictable. compileSdk/targetSdk 35, minSdk 26.
* Persistence: Room + SQLCipher (so SQL `LIKE` search works over encrypted content). Settings: SharedPreferences
  instead of Preferences DataStore (read synchronously in lifecycle callbacks; non-sensitive only).
* KDF: PBKDF2-HMAC-SHA256 600 000 it. + Android Keystore wrap (see SECURITY.md §2).
* Audio: AudioRecord/AudioTrack with PCM encrypted during capture (no plaintext temp file), instead of
  MediaRecorder/MediaPlayer which require a plaintext file.
* Drafts are stored in the encrypted DB (key `new:<TYPE>` or `edit:<entryId>`). The Draft table adds `recipientLabel`,
  `mood`, `entryId` and an `UNSENT_LETTER` type; audio drafts are not kept (interrupted audio is discarded).
* `FLAG_SECURE` is applied globally (every screen, plus dialogs) rather than per sensitive screen.
* Domain layer is kept thin (repositories + services) rather than one class per use case.
* DI: hand-rolled `AppContainer` / `UnlockedSession`.
* Delete-all rotates the master key (requires passcode + typed `DELETE`); full reset needs typed `RESET`.
* Lock screen "can't remember" offers only a destructive erase behind a typed `ERASE`; no recovery is claimed.
* Edit is offered for text entries and unsent letters (audio is immutable, per FR-023).

## Requirement status

| Phase / area | Status |
|---|---|
| 0 Recon, 1 Bootstrap + design system (tokens, 4 gradients, grain, motion, reduce-motion) | Done |
| 2 Security (passcode, throttle, keys, lock, FLAG_SECURE, backup exclusion) | Done, unit-tested |
| 3 Text journaling (home, editor, drafts, history, detail, edit, delete, search) | Done |
| 4 Audio (permission flow, record/pause/resume/stop, review, playback, recovery) | Done |
| 5 Moods, unsent letters, filters, settings, biometrics, privacy/about | Done |
| 6 Export/import, delete-all, full reset | Done, unit-tested (format) |
| P1 FR-030 local reminders | Done (off by default, generic text, local alarms) |
| 7 Hardening / 8 Release readiness | Lint clean, release build verified (see below) |

## Verification actually performed

| Check | Result |
|---|---|
| `./gradlew :app:testDebugUnitTest` | 61 tests, 0 failures (crypto 14, auth/throttle/policy 15, archive 18, search/dates/reminders 9, Paparazzi renders 5) |
| `./gradlew :app:lintDebug` | No errors (dependency-freshness / locked-orientation warnings only) |
| `./gradlew :app:assembleDebug`, `:app:assembleRelease` | Both succeed (release is R8-minified, unsigned) |
| `./gradlew :app:assembleDebugAndroidTest` | Instrumented tests compile |
| Merged manifest | No `INTERNET`/network-state/storage permissions |
| Source scan | No logging calls, no networking classes |
| Paparazzi renders | Welcome, lock-like, home-like, recorder/review-like, gradients inspected visually |
| Instrumented tests / on-device run | **Not run: no KVM in the build environment** |

## Not verifiable here (needs a device)

SQLCipher open/key syntax at runtime, Keystore/biometric prompts, AudioRecord/AudioTrack behaviour, SAF pickers,
screenshot blocking, notification delivery, and the instrumented suite in `app/src/androidTest`.
