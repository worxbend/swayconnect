# swayconnect-cli (`swayconnect`)

Reference CLI client and Rust client library for **swayconnect**.

## Install

```sh
cargo install --locked --path crates/swayconnect-cli
```

## Common Commands

```sh
# Pair by pasting the URI on stdin (never passed via argv)
swayconnect pair

# Inspect desktop state
swayconnect info
swayconnect state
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
swayconnect close <window_id> --yes

# System, audio, media, apps, and typing
swayconnect awake on --for 90m
swayconnect lock
swayconnect audio devices
swayconnect volume 30
swayconnect mute on
swayconnect media players
swayconnect play
swayconnect apps
swayconnect launch firefox
swayconnect launcher open
echo hello | swayconnect type --window <window_id>
swayconnect key --window <window_id> Escape
```

Most list commands support `--json` for newline-delimited JSON output.

## Tests

```sh
just test swayconnect-cli
```
