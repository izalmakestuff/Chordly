# Troubleshooting

- Startup fails. Check architecture, executable permissions, systemd logs, public HTTPS URL syntax, free port and configured token digest.
- Everyone gets rate limited. Confirm the proxy overwrites X-Forwarded-For and JAM_TRUST_PROXY is set only for that proxy. Mobile NAT can group devices.
- Party opens but does not sync. Verify WebSocket upgrade forwarding and Bearer header, clock samples and queue revisions. A cold restart loses in-memory rooms.
- Install count stays zero. The existing Android presence sender is disabled. After integration allow up to 15 seconds plus HTTP cache time for a refresh.
- Invite opens a browser. Install the new Android build first, check signing identity and host verification, and use manual entry as fallback.
- Models return 503. Check storage permission and URL. Live lyrics 503 is expected by default.
- Rising memory. Compare RSS with heap and bot baseline. Reduce admissions and disable optional providers before a controlled restart. Avoid raising limits blindly.
