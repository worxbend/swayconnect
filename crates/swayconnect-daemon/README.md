# swayconnect-daemon (`swayconnectd`)

Desktop daemon for **swayconnect**. Connects to the local sway compositor and serves paired clients over TLS 1.3 with certificate pinning, scoped permissions, rate limiting, and audit logging.

## Install

```sh
cargo install --locked --path crates/swayconnect-daemon
```

## Subcommands

- `swayconnectd run` — start the TLS 1.3 daemon (listens on `127.0.0.1:28414` by default)
- `swayconnectd pair [--scopes ...]` — start an interactive pairing window (QR code + URI + 6-digit code confirmation)
- `swayconnectd devices` — list paired devices and their scopes
- `swayconnectd devices grant|deny <prefix> <scope>` — adjust a paired device's scopes
- `swayconnectd revoke <device_id>` — permanently revoke a paired device
- `swayconnectd audit [-n 20]` — inspect the append-only audit log of sensitive operations

## Configuration & Systemd

See [`config.example.toml`](../../config.example.toml), [`packaging/systemd/swayconnectd.service`](../../packaging/systemd/swayconnectd.service), and [`docs/OPERATIONS.md`](../../docs/OPERATIONS.md).

## Tests

```sh
# Fast unit and fake-sway integration suite
just test swayconnect-daemon

# Sealed real-backend suite (headless sway, private PipeWire, private D-Bus)
just real
```
