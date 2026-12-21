# Chordly Server 1.1 • Android

For the existing Oracle installation start with [UPGRADE-1.1.md](docs/UPGRADE-1.1.md). Keep the existing environment file. The website is embedded at / and the service summary is at /api/status. See [DOWNLOADS.md](docs/DOWNLOADS.md) for the GitHub release and workflow requirements.

One local Go process for Chordly by IZAL. The server coordinates parties. Each phone still resolves music independently. Optional encrypted recent-track backups persist in bbolt. See docs/HISTORY.md. The server never needs a YouTube account or audio. A restart clears parties and counts.

## Try the local build

On Linux, run these commands from the extracted directory. Use arm64 for aarch64 and amd64 for x86_64. Both builds include the web UI. Only amd64 was executed here.

```sh
uname -m
(cd dist && sha256sum -c SHA256SUMS)
chmod +x dist/chordly-linux-amd64
./dist/chordly-linux-amd64
```

In a second terminal run `curl -fsS http://127.0.0.1:8787/healthz`. Stop with Ctrl+C. No automatic configuration file loading. The systemd template loads the optional configuration in .env.example. To rebuild offline with Go 1.27.0+ and vendored sources run `make test race build`. The race detector also requires a supported host and C compiler. Use the same Go 1.27.5 version to reproduce the supplied builds.

## Read in order

1. docs/ARCHITECTURE.md and docs/benchmark.txt explain memory, performance and limitations.
2. docs/API.md, docs/WEBSOCKET.md and docs/examples.json describe the Android contract. The examples came from the packaged binary with synthetic users and redacted tokens. The collection and API specs are in docs.
3. docs/ANDROID_INTEGRATION.md describes checks for the Android client.
4. docs/DEPLOYMENT.md covers the shared VPS. Nothing is installed remotely. docs/SECURITY.md covers exposure and data handling.

The default configuration permits local testing of parties, invites, QR, time and presence. The dashboard, App Links verification, APK link, model storage and live lyrics require configuration. No external service is required for testing.
