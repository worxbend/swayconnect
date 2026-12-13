# Security Policy

## Security Model Summary

swayconnect controls a live Linux desktop session. Treat every paired device as a trusted remote for your user account:

- **Typed IPC only**: `swayconnectd` never forwards arbitrary sway command strings or runs `/bin/sh -c`. Every sway action is built in `crates/swayconnect-sway` from validated numeric IDs and typed enums.
- **Mandatory transport security**: TLS 1.3 only (`swayconnect/1` ALPN), pinned server certificate fingerprint, per-device random keys, and HMAC-SHA256 handshake proofs. Authentication and encryption cannot be disabled.
- **Loopback by default**: `swayconnectd` listens on `127.0.0.1:28414` unless configured otherwise. Wildcard bind addresses (`0.0.0.0`, `::`) are refused, and non-loopback listeners require an explicit `allow_from` CIDR list.
- **Explicit scopes**:
  - Default pairing scopes: `state.read`, `state.titles`, `control`, `audio`, `media`, `idle.inhibit`, `launch`, `input.keys`, `input.text`.
  - Off by default (must be granted explicitly): `destructive` (close windows), `audio.capture` (microphone control), `launch.risky` (terminals and entries in `[apps] risky`).
  - Narrow scopes at pairing time with `swayconnectd pair --scopes state.read,control` or revoke individual scopes with `swayconnectd devices deny <prefix> <scope>`.
- **Remote keyboard safeguards**: Refused while the screen is locked or a keyboard grabber runs, re-checks focus before every part, posts a desktop notification when a remote typing session starts, and logs sensitive actions to the audit log (`swayconnectd audit`).
- **Instant panic switch**: Sending `SIGUSR1` (`pkill -USR1 -x swayconnectd`) immediately switches the daemon to read-only mode, releases keep-awake, closes any daemon-opened launcher, and releases remote keys until restart.

## Important Caveats

- The pairing and authentication handshake was designed specifically for swayconnect (TLS 1.3 + pinned certificate + HMAC-SHA256 proofs) and has **not** undergone an independent third-party cryptographic audit.
- Do **not** expose the daemon port to the public internet.
- With the default scopes, an unlocked paired phone can open the launcher and type into windows, which can reach a terminal even without `launch.risky`. Pair only devices you physically control, protect them with a screen lock, and narrow scopes where appropriate.

See [docs/DESIGN.md](docs/DESIGN.md) (section 5 and section 11) for the full threat model and known boundaries.

## Supported Versions

| Version | Supported |
|---|---|
| `1.x` | Yes |
| `< 1.0` | No |

## Reporting a Vulnerability

Please **do not** open a public GitHub issue for security vulnerabilities.

Instead, report security issues privately via [GitHub Security Advisories](https://github.com/worxbend/swayconnect/security/advisories/new) on this repository. Include:

- A clear description of the vulnerability and affected component (`swayconnect-protocol`, `swayconnect-sway`, `swayconnect-daemon`, `swayconnect-cli`, or `clients/android`).
- Reproduction steps or a minimal proof of concept.
- Any relevant configuration or environment details (OS, sway version, Rust/Android versions).

We aim to acknowledge reports within 72 hours and coordinate a fix before public disclosure.
