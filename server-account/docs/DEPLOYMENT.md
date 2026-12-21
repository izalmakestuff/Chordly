# Shared Oracle VPS • deployment plan only

No remote action has been taken. Treat every command after the first block as an example for a future authorized deployment. Leave the Telegram bot and its service files alone. Keep a copy of the current proxy configuration and a bot health baseline.

## Read-only preflight

```sh
uname -m
cat /etc/os-release
free -m
df -h /
nproc
ss -lnt
ps -eo comm,rss,%cpu --sort=-rss | head -12
systemctl is-active caddy nginx
systemctl --version
```

Review memory over the bot's busy period, not just a single snapshot. If free headroom is tight, do not install yet. The example's 160 MiB ceiling is an operator choice. Leave room for Linux, the bot and the proxy. Confirm cgroup memory enforcement and reduce the 100-socket default initially if needed. A process limit does not guarantee the bot cannot be affected. Choose a free internal port. Check existing directory and unit names before installation.

## Stage and verify

Build off-server. Transfer only the matching executable, its checksum, service template and configuration. On the extracted host verify SHA256SUMS in dist. Select amd64 for x86_64 or arm64 for aarch64, never guess. The unit creates its own temporary user via DynamicUser. The following assumes fresh paths and systemd with the listed controls available.

```sh
sudo install -d -m 755 /opt/chordly
sudo install -d -m 700 /etc/chordly
sudo install -m 755 dist/chordly-linux-amd64 /opt/chordly/chordly
sudo install -m 600 .env.example /etc/chordly/server.env
sudoedit /etc/chordly/server.env
sudo install -m 644 deploy/chordly.service /etc/systemd/system/chordly.service
sudo systemd-analyze verify /etc/systemd/system/chordly.service
sudo systemctl daemon-reload
sudo systemctl start chordly
curl -fsS http://127.0.0.1:8787/healthz
systemctl show chordly -p MemoryCurrent -p CPUUsageNSec
sudo journalctl -u chordly -n 30 --no-pager
```

Check bot responsiveness and available RAM again. Enable at boot with `sudo systemctl enable chordly` only after checks pass. Use existing journald rotation. Do not change global retention for the bot.

## Hostname and HTTPS

No domain purchase is required. A free dynamic DNS hostname such as a DuckDNS subdomain is one option if available. Create one yourself, point it at the public address, and confirm resolution. Never share the DNS update token. Use a static address or keep the record up to date. Set JAM_PUBLIC_ORIGIN=https://YOUR_HOST, without a path. No hostname is needed for QR with a custom scheme or for manual codes, but both phones still need the same reachable server.

Keep SSH rules intact. Permit 443/TCP for the new HTTPS site and 80/TCP if required for certificate issuance or redirects in the Oracle network rules and host firewall. Do not expose 8787. If a proxy is already running, add one isolated site using deploy/Caddyfile.example or deploy/nginx.conf.example. Do not install a second proxy or overwrite existing vhosts. The Nginx example assumes a certificate is already issued and renewable. Replace placeholder hosts and paths. Check configuration with caddy validate or nginx -t before reloading the chosen proxy. Set JAM_TRUST_PROXY=true only when the proxy supplies the actual client IP. Restart only chordly for environment changes. Test public health, websocket upgrade, invite, QR and assetlinks.json.

## Optional services

Dashboard is disabled initially. Create a random token privately on a trusted machine. Save the first output in a password manager and put only the second output into ADMIN_TOKEN_SHA256. Keep it out of shared terminals, shell history and chat.

```sh
python3 -c 'import secrets,hashlib; t=secrets.token_hex(32); print(t); print(hashlib.sha256(t.encode()).hexdigest())'
```

Set ENABLE_ADMIN_DASHBOARD=true and protect both admin paths as described in SECURITY.md. Never bind to a public interface.

For approved model distribution, upload all three original verified filenames under v1/ and set MODEL_STORAGE_BASE_URL to their parent HTTPS prefix without v1. Test HEAD, Range, ETag, file sizes and SHA-256. A normal download redirects directly and the VPS sends no weights. Leave this blank until all assets are ready. Leave lyrics off until rights are confirmed. No subscription was purchased. Hosting, DNS and object storage charges depend on account quotas and actual transfers. Each complete set of weights is 59,037,204 bytes.

## Maintenance and rollback

Plan restarts outside active parties. Stage a new binary under a separate filename, verify its checksum, preserve the old binary and environment, then atomically rename the new file on the same volume. Restart only chordly, test health and check the bot. If unhealthy restore the previous pair and restart chordly. For removal disable and stop only chordly, remove its dedicated proxy site after validation, remove its unit and reload systemd. Archive only its own configuration as needed. Leave shared DNS, firewall, proxy and Telegram resources alone.


## Version 1.2

The Oracle upgrade enables the gateway and USE_PINNED_GITHUB_MODELS. A configured MODEL_STORAGE_BASE_URL still takes precedence. Otherwise the server redirects to the original publisher’s v1.11.1 GitHub assets. Android checks exact lengths and SHA-256 before installation. No model data is copied to Chordly. Set USE_PINNED_GITHUB_MODELS=false to require custom storage.

The v2 gateway shares identical in-flight lookups. Each API version allows four simultaneous distinct queries and defaults to 2 MiB of cached payloads for five minutes. LRCLIB requests are serialized with at least 750 ms between starts. Word results win over line and plain text. The dashboard reports attempts separately from successful Android playback.
