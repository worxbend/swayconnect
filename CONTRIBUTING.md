# Contributing to swayconnect

Thank you for your interest in contributing to **swayconnect**.

## Repository Layout

| Path | Purpose |
|---|---|
| `crates/swayconnect-protocol` | Wire protocol messages, framing, HMAC proofs, pairing URI |
| `crates/swayconnect-sway` | Sway IPC client and the sole sway command builder |
| `crates/swayconnect-daemon` | `swayconnectd` daemon and admin CLI |
| `crates/swayconnect-cli` | `swayconnect` CLI client and Rust client library |
| `crates/swayconnect-testkit` | Fake sway IPC server, `fake-proc`, fixtures, and sealed real session |
| `clients/android` | Kotlin + Jetpack Compose Android client (`:protocol` and `:app`) |
| `protocol/vectors/v1` | Normative cross-language conformance vectors |
| `docs` | Protocol specification, architecture/security design, UX spec, and operations guide |
| `site` | Static GitHub Pages microsite |

## Prerequisites

- **Rust**: pinned in [`rust-toolchain.toml`](rust-toolchain.toml) (managed automatically by `rustup`).
- **Task runner & dependency audit**: [`just`](https://github.com/casey/just) and [`cargo-deny`](https://github.com/EmbarkStudios/cargo-deny).
- **Android** (when touching `clients/android` or `protocol/vectors`): JDK 21+ (Temurin) and Android SDK with `platforms;android-37.0`.
- **Sealed real-backend tests** (optional, for `just real`): `sway`, `foot`, `fuzzel`, `grim`, `pipewire`, `wireplumber`, `pactl`, and `dbus-daemon`.

## Running Checks

### Rust

Run the full local gate before opening a pull request:

```sh
just ci
```

This runs:
1. `just fmt-check` — `cargo fmt --all -- --check`
2. `just lint` — `cargo clippy --workspace --all-targets -- -D warnings`
3. `just doc` — `RUSTDOCFLAGS="-D warnings" cargo doc --workspace --no-deps --locked`
4. `just test` — `cargo test --workspace --locked`
5. `just deny` — `cargo deny check`

For real-backend integration tests (runs in an isolated headless sway, private PipeWire, and private D-Bus without touching your live desktop):

```sh
just real
```

> **Note:** Build concurrency is intentionally capped in [`.cargo/config.toml`](.cargo/config.toml) (`jobs = 4`, `RUST_TEST_THREADS = "4"`), and `just` serializes runs with `flock`.

### Android

From `clients/android`:

```sh
./gradlew :protocol:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Android lint runs with `warningsAsErrors = true`.

## Engineering Standards

- **No `unsafe` in production Rust crates**: keep all production crates free of `unsafe` and stray `#[allow(...)]` suppressions.
- **No raw sway commands**: every sway action must be constructed through typed builders in `crates/swayconnect-sway`.
- **Protocol compatibility**: any wire-level change must update [`docs/PROTOCOL.md`](docs/PROTOCOL.md), add or update shared vectors under `protocol/vectors/v1/`, and verify both Rust (`swayconnect-protocol`) and Kotlin (`:protocol`) conformance suites.
- **Security first**: never log secrets, device keys, pairing tokens, or sensitive user window titles; keep authentication and TLS mandatory.
- **Licensing**: all Rust dependencies must satisfy [`deny.toml`](deny.toml).

## Pull Requests

1. Fork or branch from `main`.
2. Keep commits focused and descriptive (Conventional Commits style preferred, e.g. `feat(daemon): ...`, `fix(android): ...`, `docs: ...`).
3. Ensure `just ci` and (if applicable) the Android Gradle checks pass cleanly.
4. Fill out the pull request template and note which test suites were executed.
