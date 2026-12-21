# Runtime and capacity

One process owns a single set of rooms. The HTTP mux handles creation and membership. A WebSocket per connected device carries only control events and metadata. Party locks serialize mutations. The hub serializes writes per socket with five-second deadlines, without a growing outbound queue. A slow connection can delay its own room. Playback snapshots repeat every five seconds. The sweeper also removes expired memberships and rooms. For more than one process, route each code to its owning instance and design shared presence aggregation before scaling.

An independent UUID tracker publishes aggregate counts every 15 seconds. A bounded lyrics cache and a maximum of four upstream fetches isolate the optional gateway. The model service uses redirects, with no model or audio buffers in the process. The web assets are embedded. The dashboard holds its 60 samples in the browser while open.

## Local measurements

Linux amd64, Go 1.27.5, stripped native build, two Go execution threads, 80 MiB soft GC target. See benchmark.txt. Reproduce on Linux amd64 with Python 3.11+ and websockets 16 using `python3 tools/loopback.py dist/chordly-linux-amd64`. Run on an isolated test host. It binds child processes to ephemeral localhost ports only, creates synthetic listeners and rewrites examples.json. Run tools/contracts.py afterwards to refresh the specs.

The 2-client pass includes two expected 503s (unconfigured models and disabled lyrics), reconnect, duplicate command rejection and host closure. The capacity passes form five-client rooms and send track, seek and pause from each host to a listener. Each client then sends one ping in a concurrent burst. The probe closes all sockets and checks the count after 300 ms. Presence runs separately. The test raises per-IP limits, maximum rooms to 55 and socket cap to 260 for one loopback address.

RSS is a point sample after the burst. CPU is process CPU seconds divided by elapsed seconds, expressed as a percentage of one core. The short P95 figures include local client scheduling. They do not measure audible phone-to-phone synchronization or sustained production capacity. The 250-client run lasted under one second. The 1,000 installation test measures a different workload. No test combined a full lyrics cache, full queues, the reverse proxy and the Telegram bot.

Before public use, run a sustained trial on the target host with two phones. Compare free RAM, swap, bot response time and CPU to baseline. Test handoff between Wi-Fi and mobile, lock screen, reconnect within 45 seconds and after, late join, host transfer, concurrent controls, app closure and offline playback. Confirm the count after two sweeps. No Oracle, production TLS, live lyrics, hosted weights, physical Android or ARM runtime tests were performed.

After the measurements, only presentation changed in the executable (invitation button text and desktop grid). The final builds passed the Go tests again. Chromium loaded the QR image, app link and authenticated dashboard at 390 px width. Screenshots in this directory show a synthetic local room. The QR code uses an example hostname and is not a real invitation.
