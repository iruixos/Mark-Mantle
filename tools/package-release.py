"""Build the operator distribution from the Maven JAR and pinned companion files."""
import argparse
from contextlib import nullcontext
from datetime import datetime
from hashlib import sha256
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
from xml.etree import ElementTree
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo


ROOT = Path(__file__).resolve().parents[1]


def checksums(payload):
    return "".join(f"{sha256(payload[name]).hexdigest()}  {name}\n" for name in sorted(payload))


def companions(path, pins):
    with (nullcontext() if path.is_dir() else ZipFile(path)) as archive:
        for line in pins.decode("utf-8").splitlines():
            expected, name = line.split(maxsplit=1)
            relative = Path(name)
            if relative.parent != Path("companions") or relative.suffix != ".jar":
                raise ValueError(f"Unexpected companion name {name}")
            if archive is None:
                contents = (path / relative.name).read_bytes()
            else:
                if archive.namelist().count(name) != 1:
                    raise ValueError(f"Expected exactly one copy of {name}")
                contents = archive.read(name)
            if sha256(contents).hexdigest() != expected:
                raise ValueError(f"Companion checksum mismatch for {name}")
            yield name, contents


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("companions", type=Path,
                        help="Folder of pinned JARs or an operator ZIP with a companions/ directory")
    args = parser.parse_args()

    project = ElementTree.parse(ROOT / "pom.xml").getroot()
    version = project.findtext("{*}version")
    timestamp = project.findtext("{*}properties/{*}project.build.outputTimestamp")
    zip_time = datetime.fromisoformat(timestamp.replace("Z", "+00:00")).timetuple()[:6]
    target = ROOT / "target"
    jar = target / f"MarkAndMantle-{version}.jar"
    distribution = target / f"MarkAndMantle-{version}-distribution.zip"
    subprocess.run([sys.executable, ROOT / "tools/verify-release.py", "--tag", f"release-{version}"],
                   check=True)
    jar_bytes = jar.read_bytes()
    manifest = target / "SHA256SUMS"
    if not manifest.is_file():
        parser.error("Run tools/verify-release.py with --build and --tag before packaging")
    files = [
        "README.md", "INSTALL.md", "LICENSE", "RELEASE_NOTES.md", f"RELEASE-NOTES-{version}.md",
        "assets/icon.png", "assets/header.png", "pom.xml", "tools/README.md", "tools/companion-checksums.txt",
        "docs/Mark-and-Mantle-Getting-Started.pdf", "docs/guild-hall-floor-plans.pdf",
        "docs/LEGACY_UPGRADES.md", "docs/TRADER_EDITOR.md", "docs/GUILD_HALLS.md",
        "docs/BOUNTY_BALANCE.md", "docs/BOUNTY_REWARDS.md", f"assets/releases/mark-mantle-{version}.png",
        "src/main/resources/config.yml", "src/main/resources/equipment-loot.yml",
        "src/main/resources/guild-progression.yml", "src/main/resources/recycling-rates.yml",
        "src/main/resources/guild-trader.yml",
        "companions/licenses/Duskweaver-LICENSE.txt", "companions/licenses/Reapwright-LICENSE.txt",
        "companions/licenses/VanillaPlusSuite-LICENSE.txt", "companions/licenses/WayBridge-LICENSE.txt",
    ]
    # Git can accept different working-tree line endings for the same committed licence.
    # Package bytes from the verified export so every checkout produces the same bundle.
    with ZipFile(target / f"{jar.stem}-source.zip") as source:
        payload = {name: source.read(f"{jar.stem}/{name}") for name in files}
        for path in source.namelist():
            if path.startswith(f"{jar.stem}/docs/halls/") and path.endswith(".png"):
                payload[path.removeprefix(f"{jar.stem}/")] = source.read(path)
    payload[f"plugins/{jar.name}"] = jar_bytes
    payload.update(companions(args.companions, payload["tools/companion-checksums.txt"]))
    payload["SHA256SUMS"] = checksums(payload).encode()

    with TemporaryDirectory(prefix="package-", dir=target) as tmp:
        bundle = Path(tmp) / distribution.name
        with ZipFile(bundle, "w", compression=ZIP_DEFLATED) as archive:
            for name in sorted(payload):
                entry = ZipInfo(name, date_time=zip_time)
                entry.create_system = 3
                entry.external_attr = 0o100644 << 16
                archive.writestr(entry, payload[name], compress_type=ZIP_DEFLATED, compresslevel=9)
        with ZipFile(bundle) as archive:
            if archive.testzip() is not None or any(archive.read(name) != data for name, data in payload.items()):
                raise ValueError("Distribution failed read-back verification")
        checksum = Path(tmp) / (distribution.name + ".sha256")
        checksum.write_bytes(checksums({distribution.name: bundle.read_bytes()}).encode())
        bundle.replace(distribution)
        checksum.replace(target / checksum.name)
    print(f"Packaged {distribution.name} and {checksum.name} in {target}")


if __name__ == "__main__":
    main()
