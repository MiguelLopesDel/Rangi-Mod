#!/usr/bin/env python3
"""Makes a production mod whose mixins name their targets in SRG (m_123_ / f_123_) with no
refmap load in the dev runs, where the game uses Mojang names.

Production Forge runs on SRG names, so such mixins work there; in a dev run Mixin finds no
refmap to translate them and fails ("could not find any targets matching 'm_117960_'").
This rewrites every SRG token in the string constants of the jar's mixin classes to its
Mojang name (SRG names are globally unique), then writes the jar into the local maven repo.

usage: patch_srg_mixins.py <in.jar> <namedToIntermediate.tsrg> <maven dir> <name> <version>
"""
import io
import re
import struct
import sys
import zipfile
from pathlib import Path

SRG = re.compile(rb"\b[mf]_\d+_\b")


def load_mappings(tsrg):
    """srg name -> Mojang name, from a named -> intermediate TSRG file."""
    srg = {}
    for line in Path(tsrg).read_text().splitlines():
        if not line.startswith("\t") or line.startswith("\t\t"):
            continue
        parts = line.strip().split(" ")
        named, inter = parts[0], parts[-1]
        if re.fullmatch(r"[mf]_\d+_", inter):
            srg[inter.encode()] = named.encode()
    return srg


def patch_class(data, srg):
    """Rewrites SRG tokens in the class's CONSTANT_Utf8 entries; returns (bytes, changes)."""
    out = io.BytesIO()
    out.write(data[:10])
    count = struct.unpack(">H", data[8:10])[0]
    pos, i, changes = 10, 1, 0
    sizes = {3: 4, 4: 4, 5: 8, 6: 8, 7: 2, 8: 2, 9: 4, 10: 4, 11: 4, 12: 4, 15: 3, 16: 2, 17: 4, 18: 4, 19: 2, 20: 2}
    while i < count:
        tag = data[pos]
        if tag == 1:
            length = struct.unpack(">H", data[pos + 1:pos + 3])[0]
            text = data[pos + 3:pos + 3 + length]
            new = SRG.sub(lambda m: srg.get(m.group(0), m.group(0)), text)
            if new != text:
                changes += 1
            out.write(b"\x01" + struct.pack(">H", len(new)) + new)
            pos += 3 + length
        else:
            size = sizes[tag]
            out.write(data[pos:pos + 1 + size])
            pos += 1 + size
            if tag in (5, 6):  # long and double take two slots
                i += 1
        i += 1
    out.write(data[pos:])
    return out.getvalue(), changes


def main():
    jar, tsrg, maven, name, version = sys.argv[1:6]
    srg = load_mappings(tsrg)
    target = Path(maven) / "local" / name / version
    target.mkdir(parents=True, exist_ok=True)
    total = 0
    with zipfile.ZipFile(jar) as src, zipfile.ZipFile(target / f"{name}-{version}.jar", "w", zipfile.ZIP_DEFLATED) as dst:
        for entry in src.infolist():
            data = src.read(entry)
            if entry.filename.endswith(".class") and "/mixin/" in entry.filename:
                data, changes = patch_class(data, srg)
                total += changes
            dst.writestr(entry, data)
    (target / f"{name}-{version}.pom").write_text(f"""<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <groupId>local</groupId>
  <artifactId>{name}</artifactId>
  <version>{version}</version>
</project>
""")
    print(f"{name} {version}: {total} constants remapped")


if __name__ == "__main__":
    main()
