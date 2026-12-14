"""Builds the ad block assets.

usage: build_blocklist.py <stevenblack hosts> <hagezi wildcard dir> <easylist repo>
"""
import pathlib
import struct
import sys

ASSETS = pathlib.Path(__file__).resolve().parents[1] / "app/src/main/assets"


def fnv1a(text):
    value = 0xCBF29CE484222325
    for byte in text.encode():
        value = ((value ^ byte) * 0x100000001B3) & 0xFFFFFFFFFFFFFFFF
    return value - (1 << 64) if value >= (1 << 63) else value


hosts, hagezi, easylist = map(pathlib.Path, sys.argv[1:])
domains = {line.split()[1] for line in hosts.read_text().splitlines()
           if line.startswith("0.0.0.0 ") and line.split()[1] != "0.0.0.0"}
for name in ("pro-onlydomains.txt", "popupads-onlydomains.txt"):
    domains |= {line.strip() for line in (hagezi / name).read_text().splitlines()
                if line.strip() and not line.startswith("#")}
hashes = sorted(fnv1a(d.lower()) for d in domains)
(ASSETS / "adhosts.bin").write_bytes(struct.pack(f">{len(hashes)}q", *hashes))

names = ["adservers", "adservers_popup", "general_block", "general_block_popup", "specific_block",
         "specific_block_popup", "thirdparty", "thirdparty_popup", "allowlist", "allowlist_popup",
         "general_hide", "specific_hide", "allowlist_general_hide",
         "general_block_dimensions", "allowlist_dimensions"]
rules = []
for name in names:
    for line in (easylist / "easylist" / f"easylist_{name}.txt").read_text().splitlines():
        if line and not line.startswith(("!", "[", "%")):
            rules.append(line)
(ASSETS / "filters.txt").write_text("\n".join(rules) + "\n")
print(len(domains), "domains,", len(rules), "rules")
