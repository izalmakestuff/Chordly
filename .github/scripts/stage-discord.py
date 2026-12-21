"""Provision the pinned Android SDK from a private Chordly-Discord.zip."""
import hashlib
import sys
from pathlib import Path
from zipfile import ZipFile

entries = {
    "discord_partner_sdk.aar": (30196368, "4001d396ee59ee5883440811c965993e63b0c4b7c0010f0d164b84e8508ed978", "discord_partner_sdk.aar"),
    "License-Notices.txt": (18373, "e8afa66340c225431e69768543cc34a7240f3494a9d759189fe118620ea8eebf", "assets/discord/License-Notices.txt"),
}
root = Path("app/discord-sdk")
verified = {}
with ZipFile(sys.argv[1]) as archive:
    for name, (size, digest, dest) in entries.items():
        if archive.namelist().count(name) != 1 or archive.getinfo(name).file_size != size:
            sys.exit(f"Incorrect SDK archive entry: {name}")
        data = archive.read(name)
        if hashlib.sha256(data).hexdigest() != digest:
            sys.exit(f"Unexpected Discord SDK checksum for {name}")
        verified[root / dest] = data
for path, data in verified.items():
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(data)
print("Verified Discord Android SDK and notices")
