"""Build the operator distribution from the Maven JAR and pinned companion files."""
import argparse
from datetime import datetime
from hashlib import sha256
from pathlib import Path
from tempfile import TemporaryDirectory
from xml.etree import ElementTree
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo


ROOT = Path(__file__).resolve().parents[1]


def checksums(payload):
    return "".join(f"{sha256(payload[name]).hexdigest()}  {name}\n" for name in sorted(payload))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("companion_distribution", type=Path,
                        help="Existing distribution ZIP containing the pinned optional companions")
    parser.add_argument("--suite-jar", type=Path,
                        help="VanillaPlusSuite 1.5.8 JAR when upgrading an older companion distribution")
    args = parser.parse_args()

    project = ElementTree.parse(ROOT / "pom.xml").getroot()
    version = project.findtext("{*}version")
    timestamp = project.findtext("{*}properties/{*}project.build.outputTimestamp")
    zip_time = datetime.fromisoformat(timestamp.replace("Z", "+00:00")).timetuple()[:6]
    target = ROOT / "target"
    jar = target / f"MarkAndMantle-{version}.jar"
    distribution = target / f"MarkAndMantle-{version}-distribution.zip"
    jar_bytes = jar.read_bytes()
    files = [
        "README.md", "INSTALL.md", "LICENSE", "RELEASE_NOTES.md", "assets/header.png",
        "docs/Mark-and-Mantle-Getting-Started.pdf", "docs/guild-hall-floor-plans.pdf",
        "src/main/resources/config.yml",
        "src/main/resources/equipment-loot.yml", "src/main/resources/guild-progression.yml",
        "src/main/resources/recycling-rates.yml", "src/main/resources/guild-trader.yml",
        "companions/licenses/Duskweaver-LICENSE.txt", "companions/licenses/Reapwright-LICENSE.txt",
        "companions/licenses/VanillaPlusSuite-LICENSE.txt", "companions/licenses/WayBridge-LICENSE.txt",
    ]
    payload = {name: (ROOT / name).read_bytes() for name in files}
    payload[f"plugins/{jar.name}"] = jar_bytes

    with ZipFile(args.companion_distribution) as source:
        for line in (ROOT / "tools/companion-checksums.txt").read_text().splitlines():
            expected, name = line.split(maxsplit=1)
            if name == "companions/VanillaPlusSuite-1.5.8.jar" and name not in source.namelist():
                if args.suite_jar is None:
                    parser.error("Supply --suite-jar with the VanillaPlusSuite 1.5.8 build")
                contents = args.suite_jar.read_bytes()
            else:
                contents = source.read(name)
            if sha256(contents).hexdigest() != expected:
                raise ValueError(f"Companion checksum mismatch for {name}")
            payload[name] = contents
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
        manifest = Path(tmp) / "SHA256SUMS"
        manifest.write_text(checksums({jar.name: jar_bytes, distribution.name: bundle.read_bytes()}),
                            encoding="utf-8")
        bundle.replace(distribution)
        manifest.replace(target / manifest.name)
    print(f"Packaged {distribution.name} and SHA256SUMS in {target}")


if __name__ == "__main__":
    main()
