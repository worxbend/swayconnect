# swayconnect-sway

Async sway IPC client and the sole sway command builder for **swayconnect**.

## Design Guarantees

- **No raw command strings**: every sway command is built from typed Rust enums and validated numeric container/workspace IDs. No shell (`exec`) or arbitrary `RUN_COMMAND` strings are accepted.
- **Allowlisted IPC message types**: restricts IPC traffic to the minimal set of read/subscribe/command message types needed by `swayconnectd`.
- **Safe socket discovery**: supports explicit `sway.socket` paths or validated discovery via `SWAYSOCK` and `XDG_RUNTIME_DIR`.

## Tests

```sh
just test swayconnect-sway
```
