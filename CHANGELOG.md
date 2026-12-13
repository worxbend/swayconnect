# Changelog

All notable changes to **swayconnect** are documented in this file.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.0.0] - 2026-12-13

### Added
- **Stable release readiness**:
  - Workspace version aligned at `1.0.0` across all Rust crates and the Android client (`BuildConfig.VERSION_NAME` reported in `ClientInfo`).
  - Adaptive Android launcher icon (`drawable/ic_launcher.xml` with Android 13+ monochrome themed-icon layer) matching the swayconnect visual identity.
  - Local phone preferences card in the More area (Appearance: System/Light/Dark, Haptics: Full/Subtle/Off, Reduce motion toggle, and live version info) persisted via `SharedPrefsSettingsStore`, plus dynamic edge-to-edge system bar icon contrast and clipboard copy confirmation in pairing onboarding.
  - Strict Android Lint (`warningsAsErrors = true`), Kotlin compiler `allWarningsAsErrors = true`, and workspace `rustdoc` gate (`just doc` / `RUSTDOCFLAGS="-D warnings"`).
  - Production CI/CD & distribution: release workflow builds and publishes Linux `x86_64` tarballs (with `install.sh`), Debian/Ubuntu `amd64` `.deb` packages, signed Android APKs, Obtainium auto-update manifest (`packaging/obtainium.json`), unified `SHA256SUMS.txt`, and changelog-driven GitHub Release notes.
  - Automated weekly Dependabot updates (`.github/dependabot.yml`) across Cargo, Gradle, and GitHub Actions.
  - Static project microsite (`site/`) deployed to GitHub Pages via `.github/workflows/pages.yml`.
  - Repository documentation suite: `CHANGELOG.md`, `SECURITY.md`, `CONTRIBUTING.md`, `docs/README.md`, `docs/OPERATIONS.md`, crate READMEs, and GitHub issue/PR templates.
- **Android client architecture**:
  - Modularized `MainViewModel` into focused domain controllers (`DesktopNavigator`, `WindowController`, `AudioMediaController`, `LaunchController`, `TypingController`, `MoreController`, `PairingCoordinator`, `ShellNavigator`, `ConnectionSupervisor`, `ActionRunner`).
  - Expanded unit test suite covering pairing, session lifecycle, desktop navigation, actions, and area topic flows.

### Fixed
- Upgraded `serde_json` to `1.0.157` (resolving `RUSTSEC-2026-0649`, `RUSTSEC-2026-0650`, and `RUSTSEC-2026-0659`) and updated yanked `pin-project-lite` (`0.2.19`) and `serde` (`1.0.230`).
- Fixed `input::guard::tests::a_wedged_swaysock_lookup_does_not_stall_the_runtime` when `net.core.somaxconn` exceeds `RLIMIT_NOFILE`.
- Resolved broken and private intra-doc links in `swayconnect-daemon`.
- Resolved Android lint warnings (`MissingApplicationIcon`, `UseKtx`) and documented intentional `targetSdk = 36` in `clients/android/app/lint.xml`.

## [0.2.2] - 2026-12-07

### Changed
- Android UI polish across Desktop, Audio, Launch, Keys, and More areas:
  - Cleaner audio device names with ALSA profile detail lines and inline volume/Make-default controls for non-default outputs.
  - Per-app tinted layout map tiles with focus ring, title strip, and app icons.

## [0.2.1] - 2026-12-07

### Changed
- Re-tagged Android release build for v0.2.1 UI polish.

## [0.2.0] - 2026-11-14

### Added
- **Desktop controls & extensions (Protocol v1 additive extensions)**:
  - Live workspace layout mini-map geometry and sandboxed SVG/PNG app icon rasterization (`icon.get`).
  - Window operations: move to workspace, toggle floating, change container layout, scratchpad toggle, and hold-to-confirm close (`destructive` scope).
  - Logind idle inhibitor (`keep_awake.set`) with configurable duration, continuous cap, and cooldown.
  - Screen lock command execution (`session.lock`) and lock-state / keyboard-grabber `/proc` detection.
  - PipeWire/PulseAudio control via `pactl` (volume, mute, default sink/source).
  - MPRIS media player control over D-Bus via `zbus`.
  - Desktop entry indexing, isolated app launching via `systemd-run --user --scope`, and `fuzzel` launcher integration.
  - Remote virtual keyboard (`zwp_virtual_keyboard_v1`) with lock, grabber, and per-part focus guards.
  - Append-only audit log (`swayconnectd audit`) for sensitive operations.
- **Sealed real-backend integration test suite (`just real`)**:
  - Runs audio, media, app launch, and virtual keyboard tests against headless `sway`, private PipeWire, private `dbus-daemon`, `foot`, and `fuzzel`.
- **Release automation**:
  - Signed Android APK GitHub Release workflow (`.github/workflows/release.yml`).

## [0.1.0] - 2026-11-13

### Added
- Protocol v1 specification (`docs/PROTOCOL.md`) and shared cross-language conformance vectors (`protocol/vectors/v1/`).
- Rust workspace: `swayconnect-protocol`, `swayconnect-sway`, `swayconnect-daemon` (`swayconnectd`), `swayconnect-cli` (`swayconnect`), and `swayconnect-testkit`.
- TLS 1.3 transport with certificate pinning, QR/URI pairing with 6-digit confirmation code, per-device HMAC-SHA256 authentication, scopes, and `SIGUSR1` read-only panic switch.
- Core read and control operations (`desktop` state snapshots, workspace focus, window focus, window fullscreen).
- Initial Jetpack Compose Android client (`clients/android`) and systemd user service unit (`packaging/systemd/swayconnectd.service`).
