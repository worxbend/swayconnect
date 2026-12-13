# swayconnect Documentation

| Document | Audience | Contents |
|---|---|---|
| [`OPERATIONS.md`](OPERATIONS.md) | Users & operators | Systemd user service, LAN & firewall rules (UFW / nftables / firewalld), sway keybindings, scope recipes, audit log, troubleshooting |
| [`PROTOCOL.md`](PROTOCOL.md) | Client & daemon implementers | Normative Protocol v1 specification (`tls-frames` transport, pairing URI, handshake proofs, operations, topics, limits, additive v1 extensions) |
| [`DESIGN.md`](DESIGN.md) | Contributors & reviewers | System architecture, threat model, security boundaries, daemon/CLI/Android design decisions |
| [`UX.md`](UX.md) | Android contributors | Visual design system, light/dark color tokens, layout map, motion, gestures, and accessibility specification |
| [`RESEARCH.md`](RESEARCH.md) | Background | Stage 1 protocol, transport, and sway IPC research and evaluated alternatives |
| [`V2_RESEARCH.md`](V2_RESEARCH.md) | Background | Layout map, icon rasterization, PipeWire/MPRIS, desktop entry launch, idle inhibition, and virtual keyboard research |

## Related Files

- [`../README.md`](../README.md) — project overview and quick start
- [`../config.example.toml`](../config.example.toml) — complete annotated daemon configuration
- [`../SECURITY.md`](../SECURITY.md) — security model and vulnerability disclosure policy
- [`../CONTRIBUTING.md`](../CONTRIBUTING.md) — development environment and CI gates
- [`../CHANGELOG.md`](../CHANGELOG.md) — release history
- [`../protocol/vectors/v1/README.md`](../protocol/vectors/v1/README.md) — shared Rust/Kotlin conformance vectors
