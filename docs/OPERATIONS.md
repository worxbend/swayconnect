# Operations Guide

This guide covers running `swayconnectd` as a persistent user service, exposing it safely on a local network for the Android app, narrowing device scopes, binding the panic switch in sway, and troubleshooting common issues.

## 1. Systemd User Service

Install the bundled unit file from [`packaging/systemd/swayconnectd.service`](../packaging/systemd/swayconnectd.service):

```sh
install -Dm644 packaging/systemd/swayconnectd.service ~/.config/systemd/user/swayconnectd.service
systemctl --user daemon-reload
systemctl --user enable --now swayconnectd
```

Check status and logs:

```sh
systemctl --user status swayconnectd
journalctl --user -u swayconnectd -f
```

> **Note:** Exit code `2` indicates a configuration or file-permission error (such as an unknown key in `config.toml` or overly permissive private state files). The unit sets `RestartPreventExitStatus=2` so it stops cleanly instead of crash-looping.

## 2. LAN Access & Host Firewall

By default, `swayconnectd` listens only on `127.0.0.1:28414`. To reach it from a phone on your LAN:

1. Copy [`config.example.toml`](../config.example.toml) to `~/.config/swayconnect/config.toml` and set your machine's LAN IP and subnet:

   ```toml
   listen = ["127.0.0.1:28414", "192.168.1.200:28414"]
   allow_from = ["192.168.1.0/24"]
   ```

   Wildcard addresses (`0.0.0.0`, `::`) are refused at startup. Every unknown config key is rejected so a typo cannot silently weaken a setting.

2. Allow TCP port `28414` from your LAN subnet in your firewall:

   **UFW**
   ```sh
   sudo ufw allow from 192.168.1.0/24 to 192.168.1.200 port 28414 proto tcp
   ```

   **firewalld**
   ```sh
   sudo firewall-cmd --permanent --add-rich-rule='rule family="ipv4" source address="192.168.1.0/24" port port="28414" protocol="tcp" accept'
   sudo firewall-cmd --reload
   ```

   **nftables**
   ```nft
   add rule inet filter input ip saddr 192.168.1.0/24 tcp dport 28414 accept
   ```

3. Restart `swayconnectd` and pair your phone:

   ```sh
   systemctl --user restart swayconnectd
   swayconnectd pair
   ```

## 3. Sway Keybindings (Panic Switch)

Sending `SIGUSR1` immediately puts `swayconnectd` into read-only mode until restarted, ends any active keep-awake hold, closes a daemon-opened launcher, and releases remote keys:

```sh
# Directly
pkill -USR1 -x swayconnectd

# Via systemd
systemctl --user kill -s USR1 swayconnectd
```

Add a binding in `~/.config/sway/config` so it works regardless of which window holds focus:

```sway
bindsym $mod+Shift+F12 exec pkill -USR1 -x swayconnectd
```

## 4. Managing Devices & Scopes

List paired devices:

```sh
swayconnectd devices
```

### Scope Recipes

Default pairing grants:
`state.read`, `state.titles`, `control`, `audio`, `media`, `idle.inhibit`, `launch`, `input.keys`, `input.text`.

Dangerous scopes are **off by default**:
- `destructive` — close windows (`window.close`)
- `audio.capture` — control microphone mute/volume/default source
- `launch.risky` — launch terminal emulators and entries listed under `[apps] risky`

Examples:

```sh
# Pair a read-only dashboard device
swayconnectd pair --scopes state.read,state.titles

# Pair a couch media/window remote (no app launch or typing)
swayconnectd pair --scopes state.read,state.titles,control,audio,media

# Grant window closing to an already-paired device
swayconnectd devices grant <device_prefix> destructive

# Remove remote typing from an existing device
swayconnectd devices deny <device_prefix> input.text
swayconnectd devices deny <device_prefix> input.keys

# Permanently revoke a lost or retired device
swayconnectd revoke <device_id>
```

## 5. Screen Lock & Keep Awake

- **Screen lock**: `session.lock` is disabled until you configure an explicit command argv in `config.toml`:
  ```toml
  [session]
  lock = ["/usr/bin/swaylock", "-f"]
  lock_processes = ["swaylock"]
  ```
- **Keep awake**: uses `systemd-inhibit` (`sleep` child) with configurable defaults and hard caps (`default_duration_s = 3600`, `max_duration_s = 7200`, `max_continuous_s = 14400`, `cooldown_s = 900`).

## 6. Audit Log

Every tier-2 / sensitive action (window close, lock, keep-awake, app launch, launcher open, remote typing) is recorded in an append-only local audit log:

```sh
swayconnectd audit -n 50
```

## 7. Troubleshooting

| Symptom | Cause & Fix |
|---|---|
| Phone times out when pairing over LAN | Check that `listen` includes your LAN IP (not just `127.0.0.1`), `allow_from` includes the phone's subnet, and the host firewall allows TCP `28414`. |
| Daemon exits with status `2` | Run `swayconnectd run` in a terminal to see the exact config or file-permission error. Private state files and directories must be owned by your user with `0600`/`0700` permissions. |
| `swayconnect` shows `sway offline` | Ensure `swayconnectd` runs inside the same user session with `SWAYSOCK` (or `XDG_RUNTIME_DIR`) visible, or set `[sway] socket` explicitly. |
| Remote typing is refused | Check whether `swaylock` or a configured keyboard grabber (`fuzzel`, `wofi`, `bemenu`, `tofi`) is running, whether the target window lost focus, or whether `WAYLAND_DISPLAY` / `[wayland] socket` is reachable. |
| App icons missing for a specific window | Add a mapping under `[icons] aliases` in `config.toml` (for example `Emulator = "jetbrains-studio"`) and set `[icons] theme` to your installed icon theme. |
