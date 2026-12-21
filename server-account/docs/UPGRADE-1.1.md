# Chordly 1.1 for an existing Oracle installation

This is a local release candidate for the x86_64 Oracle host. No change has been made to the server, Caddy, Telegram bot or GitHub. Use this guide for an existing installation instead of the first-install instructions. A restart disconnects active listening parties.

## Before changing anything

Confirm that the service is named chordly, uses /opt/chordly/chordly and reads /etc/chordly/server.env. Check that the live proxy routes chordly.duckdns.org to port 8787 and preserves the /api and /ws paths. Do not overwrite an existing custom service unit. The Telegram site on port 8080 stays unchanged.

```sh
systemctl show chordly -p FragmentPath -p ExecStart -p EnvironmentFiles
systemctl is-active caddy tgstream chordly
curl -fsS http://127.0.0.1:8787/healthz
(cd dist && sha256sum -c SHA256SUMS)
sudo diff -u /etc/systemd/system/chordly.service deploy/chordly.service
```

For the original 1.0 unit the only additions should be StateDirectory and StateDirectoryMode. If paths differ, adapt the upgrade to that installation. Leave the existing environment file in place, including the administrator token digest. Keep backups private.

## When approved for deployment

From the extracted server directory on the VPS, use the same terminal for the upgrade and any rollback.

```sh
set -e
backup=$(sudo mktemp -d /root/chordly-before-1.1.XXXXXX)
echo "$backup"
sudo cp -p /opt/chordly/chordly /etc/chordly/server.env /etc/systemd/system/chordly.service "$backup/"
sudo install -m 755 dist/chordly-linux-amd64 /opt/chordly/chordly.next
sudo install -m 644 deploy/chordly.service /etc/systemd/system/chordly.service
sudo systemd-analyze verify /etc/systemd/system/chordly.service
sudoedit /etc/chordly/server.env
```

Keep existing settings. Set JAM_PUBLIC_ORIGIN=https://chordly.duckdns.org and ANDROID_DOWNLOAD_URL=https://chordly.duckdns.org/ once Caddy points at Chordly. The invite page falls back to /#download if the download setting is empty. For a private backup trial add CHORDLY_HISTORY=1. Omit that setting to leave storage off. Keep one entry per variable. See HISTORY.md for limitations. The supplied unit creates the private database directory.

```sh
sudo mv /opt/chordly/chordly.next /opt/chordly/chordly
sudo systemctl daemon-reload
sudo systemctl restart chordly
curl -fsS --retry 5 --retry-connrefused http://127.0.0.1:8787/healthz
curl -fsS https://chordly.duckdns.org/api/status
curl -fsS https://chordly.duckdns.org/api/v1/android
curl -sS -o /dev/null -w '%{http_code}\\n' https://chordly.duckdns.org/api/v1/history
systemctl is-active caddy tgstream chordly
systemctl show chordly -p MemoryCurrent -p CPUUsageNSec
```

History returns 401 to a request without a recovery handle when enabled and 503 when disabled. Check the homepage in a browser. Check a Telegram stream separately. No new public listener or Caddy reload is needed when the hostname already forwards to Chordly.

## Rollback

Use the original backup directory printed earlier. The commands leave history.db untouched. Never copy that file while writes are in progress.

```sh
test -n "$backup"
sudo systemctl stop chordly
sudo cp -p "$backup/chordly" /opt/chordly/chordly
sudo cp -p "$backup/server.env" /etc/chordly/server.env
sudo cp -p "$backup/chordly.service" /etc/systemd/system/chordly.service
sudo systemctl daemon-reload
sudo systemctl start chordly
```
