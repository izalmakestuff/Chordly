# Optional encrypted history backups

The service is disabled by default. Existing parties, live counts, bot and Caddy configuration are independent. The running VPS has not been updated. To enable in a future deployment use the new binary and bundled systemd unit together, then set `CHORDLY_HISTORY=1` in the existing private environment file. The unit creates a private state directory. The database lives at `/var/lib/chordly/history.db`. Keep HTTPS and avoid logging request bodies and Authorization headers. A restart clears parties and counts, while backups persist.

The Android app makes requests only after the user chooses a backup action in Settings. No sign-up, account email, YouTube Music credential or audio is needed. Each independent recovery key selects a backup. Protect it like a password. The service cannot recover a lost key. Anyone holding it can access, overwrite or delete the snapshot. Signing out and uninstalling do not remove a remote backup.

## Wire format

Use HTTPS on `/api/v1/history`. Encode 64 random bytes as unpadded URL-safe Base64 for the recovery key. Encode the first 32 raw bytes separately in that same format as the bearer value for Authorization. Use the other 32 raw bytes only on-device for AES-256-GCM. The server indexes by SHA-256 of the decoded bearer bytes. Each upload uses a fresh random 12-byte nonce. The envelope contains version byte 0x01, nonce, ciphertext and 16-byte authentication tag. Associated data is the single byte 0x01. Plaintext is a UTF-8 JSON array of up to 24 tracks with id, title, artist, optional art URL and video boolean. The server does not inspect encrypted metadata.

- PUT replaces one snapshot, returns 204. Body size is 30 to 32768 bytes.
- GET returns 200 with the binary envelope, or 404 for a missing snapshot.
- DELETE returns 204 even if already absent. This is logical deletion, and filesystem backups may retain old encrypted pages.
- 400 indicates invalid envelope framing. 401 indicates a malformed access key. 405 indicates unsupported method. 429 indicates rate limiting, 503 disabled or overloaded, 507 full.

The last write wins. There is no automatic merge, streaming handoff or account verification. This is suitable for a limited private test. Any new random key can claim a slot. Before a public rollout add enrollment limits and a retention policy. The 2048-row limit caps live payloads at 64 MiB, excluding database overhead, fragmentation and free pages. Monitor disk usage and RSS on the 1 GB host.

Version 1.1 limits new backup handles to eight per address per hour and writes including deletion to twelve per address per minute. These are per-process limits. Existing keys may still overwrite when new registrations are limited. Configure trusted forwarding correctly before relying on these limits. The private admin page shows enabled state and aggregate successful save, restore and delete request counts since startup. It displays no recovery keys or music metadata. CHORDLY_HISTORY_PATH is an optional local test override. On the VPS use the default directory created by the systemd unit.
