# swayconnect-testkit

Internal test harness crate (`publish = false`) used by `swayconnect-daemon` and `swayconnect-cli` tests.

## Contents

- `FakeSway` — in-process sway IPC server over a temporary Unix socket for deterministic CI tests (`just ci`).
- `fake-proc` — controlled subprocess shim for testing `pactl`, `systemd-inhibit`, lock commands, `notify-send`, and app launchers without touching the host desktop.
- `RealSession` (behind `--features real-backends`) — sealed test session launching headless `sway`, private `dbus-daemon`, private PipeWire with null sinks, and `mpris-test-player` for `just real` and `just sealed-session`.
- `TestDirs` and `fixtures` — isolated temporary XDG directories and layout/tree fixtures.
