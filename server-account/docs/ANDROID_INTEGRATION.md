# Chordly Android integration

The Android client uses https://chordly.duckdns.org for Chordly services. Keep this origin consistent with the server configuration, public DNS and TLS certificate.

- Verify a party invitation from a cold start and from an open app. Check the party code before confirming the join. See [WebSocket messages](WEBSOCKET.md).
- Start and stop playback, then check presence counts after the heartbeat and expiry intervals.
- Test a track with known word timings and a track with line timings. The source may return either or have no lyrics.
- Model downloads use `/api/models/{id}/download`. Configure storage or pinned redirects on the server. The app validates each download against its expected size and SHA-256.
- Check [backup and restore](HISTORY.md) using a disposable account. Keep tokens and authorization links out of issue reports.

Use the [API guide](API.md) for routes and [deployment instructions](DEPLOYMENT.md) for server changes.
