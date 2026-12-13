#!/usr/bin/env bash
set -euo pipefail

# User-level installer for swayconnect Linux release tarballs.
# Installs swayconnectd and swayconnect into ~/.local/bin (override with BIN_DIR),
# installs the systemd user unit, and preserves any existing config.toml.

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
BIN_DIR="${BIN_DIR:-${XDG_BIN_HOME:-$HOME/.local/bin}}"
SYSTEMD_USER_DIR="${XDG_CONFIG_HOME:-$HOME/.config}/systemd/user"
CONFIG_DIR="${XDG_CONFIG_HOME:-$HOME/.config}/swayconnect"

for bin in swayconnectd swayconnect; do
    if [[ ! -f "$SCRIPT_DIR/$bin" ]]; then
        echo "error: expected $bin next to install.sh in $SCRIPT_DIR" >&2
        exit 1
    fi
done

install -d -m 0755 "$BIN_DIR"
install -m 0755 "$SCRIPT_DIR/swayconnectd" "$BIN_DIR/swayconnectd"
install -m 0755 "$SCRIPT_DIR/swayconnect" "$BIN_DIR/swayconnect"

install -d -m 0755 "$SYSTEMD_USER_DIR"
sed "s|ExecStart=%h/.cargo/bin/swayconnectd run|ExecStart=$BIN_DIR/swayconnectd run|" \
    "$SCRIPT_DIR/swayconnectd.service" > "$SYSTEMD_USER_DIR/swayconnectd.service"
chmod 0644 "$SYSTEMD_USER_DIR/swayconnectd.service"

install -d -m 0700 "$CONFIG_DIR"
if [[ ! -e "$CONFIG_DIR/config.example.toml" ]]; then
    install -m 0600 "$SCRIPT_DIR/config.example.toml" "$CONFIG_DIR/config.example.toml"
fi

echo "Installed swayconnectd and swayconnect to $BIN_DIR"
echo "Installed systemd user unit to $SYSTEMD_USER_DIR/swayconnectd.service"
echo
echo "Next steps:"
echo "  1. Ensure $BIN_DIR is in your PATH."
echo "  2. Enable the daemon:  systemctl --user daemon-reload && systemctl --user enable --now swayconnectd"
echo "  3. Pair a client:      swayconnectd pair"
echo "  4. For LAN access, copy $CONFIG_DIR/config.example.toml to $CONFIG_DIR/config.toml and edit listen/allow_from."
