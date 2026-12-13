# swayconnect-protocol

Wire protocol library for **swayconnect** (Protocol v1 + additive v1 extensions).

## Scope

- Length-prefixed UTF-8 JSON framing (`tls-frames` transport binding, ALPN `swayconnect/1`)
- Pairing URI parsing and generation (`swayconnect://pair?...`)
- Certificate fingerprint encoding, 6-digit pairing confirmation codes, and HMAC-SHA256 handshake proofs (`ring`)
- Typed session messages, operations, scopes, rate classes, desktop/layout/audio/media/apps/input payloads, and strict size/text validation

## Conformance Vectors

All implementations share the normative vectors under [`protocol/vectors/v1/`](../../protocol/vectors/v1/README.md) and the specification in [`docs/PROTOCOL.md`](../../docs/PROTOCOL.md).

```sh
just test swayconnect-protocol
```
