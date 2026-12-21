# Website downloads

Publish the tested, permanently signed all-device APK from the Chordly-release-files artifact on izalmakestuff/Chordly. For tag v1.12.2 the file must be named Chordly-v1.12.2.apk. Use the version that matches the actual build. Attach the complete corresponding source archive, build instructions, licenses and attribution notices to the same public release. Verify redistribution permissions for bundled dependencies and rights to content services before distribution. Review the public policy pages, contact form and privacy practices before going live.

GET /download redirects directly to that APK through GitHub's release CDN. The server selects only uploaded, nonempty APKs with GitHub SHA-256 metadata and an exact repository, tag and filename match. It does not inspect file contents or signing certificates. A workflow artifact, draft, prerelease or platform-specific APK alone will not activate the button. No storage of APKs or access token is required on the website server. The Android metadata API remains backwards compatible. A release lookup can be cached for ten minutes, or two minutes on transport failure.

The showcase uses a local 24-second music demo. Scan the QR code to open the download area on a phone. The privacy, terms and disclaimer pages are served at /privacy, /terms and /disclaimer.

Run make test and make build. Set CHROMIUM_BIN to the installed Chromium executable and run python tools/site_check.py with Playwright and cryptography installed to test the site locally.

## APK scan reports

The scan section uses the SHA-256 of the combined APK from the current release. It makes no automatic submissions. The provider buttons open public VirusTotal and MetaDefender lookups by hash. Confirm that the reports are public and match the final signed APK before declaring them. In the public GitHub release description include one plain line per confirmed provider, replacing HASH with the 64 hexadecimal digits from the site or sha256sum.

    VirusTotal sha256:HASH
    MetaDefender sha256:HASH

Use no indentation or bullets. Remove a line if the report is withdrawn. The server ignores declarations for other hashes. The labels describe availability as reported by the publisher. They do not certify safety or imply a detection count. Allow up to ten minutes for the cached release metadata to refresh.
