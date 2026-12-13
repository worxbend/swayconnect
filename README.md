# swayconnect

[![Rust CI](https://github.com/worxbend/swayconnect/actions/workflows/rust.yml/badge.svg)](https://github.com/worxbend/swayconnect/actions/workflows/rust.yml)
[![Android CI](https://github.com/worxbend/swayconnect/actions/workflows/android.yml/badge.svg)](https://github.com/worxbend/swayconnect/actions/workflows/android.yml)
[![Pages](https://github.com/worxbend/swayconnect/actions/workflows/pages.yml/badge.svg)](https://worxbend.github.io/swayconnect/)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![Releases](https://img.shields.io/github/v/release/worxbend/swayconnect)](https://github.com/worxbend/swayconnect/releases)

**Secure remote control for a [sway](https://swaywm.org/) Wayland desktop.**

A Rust daemon on your computer (`swayconnectd`) streams live workspace layouts, windows, app icons, audio, and media state to paired clients—and executes typed desktop actions over pinned TLS 1.3. Clients include a Rust CLI (`swayconnect`) and a Jetpack Compose Android app.

[Project Site](https://worxbend.github.io/swayconnect/) · [Releases](https://github.com/worxbend/swayconnect/releases) · [Operations Guide](docs/OPERATIONS.md) · [Protocol Spec](docs/PROTOCOL.md) · [Security Policy](SECURITY.md)

---

## Features

| Capability | Rust CLI (`swayconnect`) | Android App | Backend |
|---|---|---|---|
| **Live desktop & layout map** | `info`, `state`, `workspaces`, `windows`, `layout`, `icon`, `watch` | Workspace carousel, interactive tiling mini-map, window list, app icons | Sway IPC (`GET_TREE`, events) + sandboxed SVG/PNG rasterizer |
| **Window & workspace control** | `workspace`, `focus`, `fullscreen`, `move`, `float`, `close --yes` | Tap/swipe workspace drive, window cards, hold-to-close sheet | Typed `swayconnect-sway` command builder (no raw command strings) |
| **Keep awake & screen lock** | `awake on [--for 90m]`, `awake off`, `lock` | Quick tiles & duration sheet in More | `systemd-inhibit` + configured lock argv + `/proc` lock detection |
| **Audio & MPRIS media** | `audio devices`, `volume`, `mute`, `audio default`, `media players`, `play`, `media next\|previous` | Audio area, hardware volume keys, now-playing capsule | PipeWire/PulseAudio (`pactl`) + D-Bus MPRIS (`zbus`) |
| **App launcher** | `apps`, `launch <id>`, `launcher open` | Launch area with fuzzy search & target workspace pill | XDG desktop entries via `systemd-run --user --scope` + `fuzzel` |
| **Remote keyboard** | `type --window <id>` (stdin), `key --window <id> <key>`, `--launcher` | Keys area (`FLAG_SECURE`), private mode, special key rows | Wayland `zwp_virtual_keyboard_v1` with lock, grabber & focus guards |
| **Audit & administration** | `swayconnectd pair\|devices\|revoke\|audit` | Pairing by link/paste with 6-digit code verification | Append-only audit log + per-device scopes + `SIGUSR1` panic switch |

## Architecture

```mermaid
flowchart LR
    Phone["Android App (Compose)"] -- "TLS 1.3 + Cert Pin + HMAC" --> Daemon["swayconnectd"]
    CLI["swayconnect CLI"] -- "TLS 1.3 + Cert Pin + HMAC" --> Daemon
    Daemon --> Sway["sway IPC (typed commands only)"]
    Daemon --> PipeWire["PipeWire / pactl"]
    Daemon --> DBus["MPRIS / D-Bus (zbus)"]
    Daemon --> Wayland["zwp_virtual_keyboard_v1"]
    Daemon --> Systemd["systemd-run / systemd-inhibit"]
```

## Security Model

Read this before exposing `swayconnectd` on a network:

- **Typed sway IPC only**: sway IPC can execute arbitrary programs, so `swayconnectd` never forwards raw command strings or invokes a shell. Every sway command is built in [`crates/swayconnect-sway`](crates/swayconnect-sway) from validated numeric IDs and typed enums.
- **Mandatory TLS 1.3 & pairing**: TLS 1.3 (`swayconnect/1` ALPN), pinned server certificate fingerprint, per-device random keys, and 6-digit code confirmation over HMAC-SHA256 proofs. Encryption and authentication cannot be turned off.
- **Loopback by default**: listens on `127.0.0.1:28414`. Wildcard addresses (`0.0.0.0`, `::`) are refused, and non-loopback listeners require an explicit `allow_from` CIDR list. Do **not** expose the port to the public internet.
- **Explicit permission scopes**:
  - Granted by default on `swayconnectd pair`: `state.read`, `state.titles`, `control`, `audio`, `media`, `idle.inhibit`, `launch`, `input.keys`, `input.text`.
  - **Off by default** (must be granted by name): `destructive` (close windows), `audio.capture` (microphone control), `launch.risky` (terminals and entries in `[apps] risky`).
  - With default scopes, an unlocked paired phone can open the launcher and type into windows. Pair only devices you own, or narrow scopes via `swayconnectd pair --scopes state.read,control` and `swayconnectd devices deny <prefix> <scope>`.
- **Remote typing safeguards**: refused while the screen is locked or a keyboard grabber runs, stops immediately if focus moves, shows a desktop notification when a typing session starts, and logs sensitive actions to `swayconnectd audit`.
- **Independent audit status**: the pairing handshake was designed for this project and has not received an external cryptographic review.

Full threat model and security policy: [`SECURITY.md`](SECURITY.md) and [`docs/DESIGN.md`](docs/DESIGN.md) (section 5).

## Quick Start

### 1. Install `swayconnectd` and `swayconnect`

Download a prebuilt Linux `x86_64` archive from [GitHub Releases](https://github.com/worxbend/swayconnect/releases), or build from source with Rust (toolchain pinned in [`rust-toolchain.toml`](rust-toolchain.toml)):

```sh
cargo install --locked --path crates/swayconnect-daemon
cargo install --locked --path crates/swayconnect-cli
```

### 2. Start the daemon

Run in the foreground (listens on `127.0.0.1:28414` by default):

```sh
swayconnectd run
```

Or install the systemd user service:

```sh
install -Dm644 packaging/systemd/swayconnectd.service ~/.config/systemd/user/swayconnectd.service
systemctl --user enable --now swayconnectd
```

### 3. Pair a client

In one terminal on the desktop:

```sh
swayconnectd pair
```

It prints a QR code and a pairing URI. To pair the local CLI, run `swayconnect pair` in a second terminal and paste the URI on stdin (never as a CLI argument, which is visible in process listings):

```sh
swayconnect pair
```

Compare the 6-digit code shown on both sides, then confirm with `y` in the `swayconnectd pair` terminal.

### 4. Control your desktop

```sh
# Inspect state
swayconnect workspaces
swayconnect windows
swayconnect layout
swayconnect watch

# Control workspaces and windows
swayconnect workspace 2
swayconnect focus <window_id>
swayconnect fullscreen <window_id> on
swayconnect move <window_id> 3
swayconnect float <window_id> on
swayconnect close <window_id> --yes     # requires the destructive scope

# Power, lock, audio, media, apps, and remote input
swayconnect awake on --for 90m          # awake off
swayconnect lock                        # requires [session] lock in config.toml
swayconnect audio devices
swayconnect volume 30                   # mute on|off; --device <id>
swayconnect audio default <device_id>   # sources require audio.capture
swayconnect media players
swayconnect play                        # media next|previous; --player <id>
swayconnect apps
swayconnect launch firefox
swayconnect launcher open               # then type or key with --launcher
echo hello | swayconnect type --window <window_id>
swayconnect key --window <window_id> Escape

# Audit sensitive actions
swayconnectd audit -n 20
```

List commands (`audio devices`, `media players`, `apps`, `workspaces`, `windows`) print aligned tables by default, or newline-delimited JSON with `--json`.

### 5. Connect from Android over your LAN

1. Copy [`config.example.toml`](config.example.toml) to `~/.config/swayconnect/config.toml` and set your computer's LAN address and subnet:

   ```toml
   listen = ["127.0.0.1:28414", "192.168.1.200:28414"]
   allow_from = ["192.168.1.0/24"]
   ```

2. Open TCP port `28414` on your host firewall for your LAN subnet (see [`docs/OPERATIONS.md`](docs/OPERATIONS.md) for UFW, firewalld, and nftables examples):

   ```sh
   sudo ufw allow from 192.168.1.0/24 to 192.168.1.200 port 28414 proto tcp
   ```

3. Install the signed `swayconnect-vX.Y.Z.apk` from [GitHub Releases](https://github.com/worxbend/swayconnect/releases), restart `swayconnectd`, run `swayconnectd pair`, and scan the QR code or paste the pairing link.

## Panic Switch

Send `SIGUSR1` to drop the running daemon into read-only mode until restarted. Paired devices can still view state, while all actions are refused with `read_only`, any active keep-awake ends, any daemon-opened launcher closes, and remote keys are released:

```sh
pkill -USR1 -x swayconnectd
# or: systemctl --user kill -s USR1 swayconnectd
```

Bind it in `~/.config/sway/config`:

```sway
bindsym $mod+Shift+F12 exec pkill -USR1 -x swayconnectd
```

To permanently cut off a single device: `swayconnectd devices`, then `swayconnectd revoke <device_id>`.

## Configuration

Config path: `~/.config/swayconnect/config.toml`. Every key is optional; unknown keys fail startup. See [`config.example.toml`](config.example.toml) and [`docs/OPERATIONS.md`](docs/OPERATIONS.md) for full examples.

| Key | Default | Description |
|---|---|---|
| `server_name` | system hostname | Label shown to paired clients |
| `listen` | `["127.0.0.1:28414"]` | Listen addresses (wildcards refused) |
| `allow_from` | none | Allowed client CIDR subnets for non-loopback listeners |
| `read_only` | `false` | Refuse all state-changing actions |
| `sway.socket` | empty (auto-discover) | Explicit sway IPC socket path |
| `icons.aliases`, `icons.theme` | empty, `hicolor` | App-id to desktop-entry fallbacks and preferred icon theme |
| `session.lock` | unset | Lock command argv (omitted = `session.lock` disabled) |
| `session.lock_processes` | `["swaylock"]` | Process names treated as locked screen |
| `session.keyboard_grabbers` | `fuzzel`, `wofi`, `bemenu`, `tofi`, `swaylock` | Processes that block remote typing |
| `keep_awake.*` | `systemd-inhibit`, `sleep`; 1h / 2h / 4h / 15m | Idle inhibitor executables and duration/cooldown caps |
| `notify.notify_send` | `/usr/bin/notify-send` | Desktop notification binary |
| `audio.pactl`, `audio.max_volume_pct` | `/usr/bin/pactl`, `100` | Audio CLI path and maximum allowed volume (100–150) |
| `apps.systemd_run`, `deny`, `risky`, `terminal` | `/usr/bin/systemd-run`, `[]`, `gparted` / `KernelManager`, `alacritty -e` | App launch scope runner, hidden apps, risky apps, terminal wrapper |
| `launcher.argv` | `["/usr/bin/fuzzel"]` | Launcher command invoked by `launcher.open` |
| `input.seat`, `wayland.socket` | `seat0`, auto-discover | Virtual keyboard seat and Wayland compositor socket |

## Repository Layout

| Path | Description |
|---|---|
| [`crates/swayconnect-protocol`](crates/swayconnect-protocol/README.md) | Wire protocol messages, framing, HMAC proofs, pairing URI |
| [`crates/swayconnect-sway`](crates/swayconnect-sway/README.md) | Sway IPC client and the sole typed command builder |
| [`crates/swayconnect-daemon`](crates/swayconnect-daemon/README.md) | `swayconnectd` daemon and admin CLI |
| [`crates/swayconnect-cli`](crates/swayconnect-cli/README.md) | `swayconnect` CLI and Rust client library |
| [`crates/swayconnect-testkit`](crates/swayconnect-testkit/README.md) | Fake sway server, `fake-proc`, fixtures, and sealed real session |
| [`clients/android`](clients/android/README.md) | Jetpack Compose Android client (`:protocol` and `:app`) |
| [`protocol/vectors/v1`](protocol/vectors/v1/README.md) | Shared Rust & Kotlin protocol conformance vectors |
| [`docs`](docs/README.md) | Protocol spec, design & threat model, UX spec, and operations guide |
| [`packaging/systemd`](packaging/systemd/swayconnectd.service) | User systemd service unit |
| [`site`](site) | Static GitHub Pages microsite |

## Development & Verification

Requires [`just`](https://github.com/casey/just) and [`cargo-deny`](https://github.com/EmbarkStudios/cargo-deny) for Rust, plus JDK 21+ and Android SDK (`platforms;android-37.0`) for Android. See [`CONTRIBUTING.md`](CONTRIBUTING.md) for details.

```sh
# Full Rust CI gate (fmt, clippy -D warnings, rustdoc -D warnings, workspace tests, cargo-deny)
just ci

# Real-backend integration tests (headless sway, private PipeWire, private D-Bus, foot, fuzzel)
just real

# Android protocol vectors, unit tests, strict lint, and debug APK
cd clients/android && ./gradlew :protocol:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

## Releases & App Distribution

Each release tag (`vX.Y.Z`) runs [`.github/workflows/release.yml`](.github/workflows/release.yml) to verify Rust and Android builds and atomically publish:

- `swayconnect-vX.Y.Z-x86_64-unknown-linux-gnu.tar.gz` — portable archive with `swayconnectd`, `swayconnect`, [`install.sh`](packaging/install.sh), `config.example.toml`, `swayconnectd.service`, `LICENSE`, and `README.md`
- `swayconnect_X.Y.Z_amd64.deb` — Debian/Ubuntu package installing `/usr/bin/swayconnectd`, `/usr/bin/swayconnect`, and `/usr/lib/systemd/user/swayconnectd.service`
- `swayconnect-vX.Y.Z.apk` — release-signed Android APK (Android 10+)
- `obtainium.json` — ready-to-import [Obtainium](https://obtainium.imranr.dev/) configuration for automatic signed APK updates from GitHub Releases
- `SHA256SUMS.txt` and per-asset `.sha256` checksums

A release-signed APK cannot upgrade over a debug build; uninstall any debug build first and re-pair.

## License

MIT. See [`LICENSE`](LICENSE).
