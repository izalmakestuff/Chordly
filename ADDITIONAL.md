# Chordly development guide

Use the production application ID `io.github.izalmakestuff.chordly` for updates. Kotlin and JNI use `com.music.chordly`. The two identifiers serve different purposes.

## Before releasing

1. Run the tests in the [README](README.md). Check a fresh installation and an upgrade with the same signing key.
2. Confirm the library, downloads, account selection and lyrics settings survive an upgrade.
3. Connect Discord and start playback. Restart the process, interrupt the network and resume playback. Confirm the activity returns. Disconnect, restart and confirm it stays disconnected.
4. Open a party invitation, test playback with two listeners and check the [server integration](server-account/docs/ANDROID_INTEGRATION.md).
5. Publish only a verified signed build with the matching version and source. See [download configuration](server-account/docs/DOWNLOADS.md).

## Reference

- [Lyrics translation](docs/LYRICS_TRANSLATION.md)
- [Proxy settings](docs/PROXY.md)
- [Community guidelines](CODE_OF_CONDUCT.md)
