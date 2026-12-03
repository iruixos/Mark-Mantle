"""Exercise the packaged plugin's physical station, menu, access and crash recovery paths."""
import argparse
import os
import subprocess
from pathlib import Path
from tempfile import TemporaryDirectory
from xml.etree import ElementTree

root = Path(__file__).resolve().parents[2]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--previous", type=Path, help="RC12 JAR for a signed gear and receipt upgrade test")
parser.add_argument("--split", type=Path, help="RC13 JAR for the two-file configuration upgrade test")
args = parser.parse_args()
version = ElementTree.parse(root / "pom.xml").getroot().findtext("{*}version")
jar = root / "target" / ("MarkAndMantle-" + version + ".jar")
paper = os.environ.get("PAPER_CP") or (root / "target/protection-classpath").read_text().strip()
cp = os.pathsep.join([str(jar.resolve(strict=True)), *[str(Path(p).resolve(strict=True)) for p in paper.split(os.pathsep)]])
sources = ["dev22-staging/fixture/JavaPlugin.java", "dev22-staging/FixtureServer.java", "willowmere-boards/BoardWorld.java",
           "encounters/fixture/Sound.java", "recycling/fixture/InternalAPIBridge.java", "recycling/RecyclingCheck.java",
           "recycling/Rc12RecyclingSeed.java", "recycling/RecyclingConfigCheck.java"]
with TemporaryDirectory(prefix="mam-recycling-") as work:
    classes = Path(work) / "classes"
    classes.mkdir()
    subprocess.run(["javac", "--release", "25", "-proc:none", "-cp", cp, "-d", classes,
                    *[root / "tools" / s for s in sources]], check=True)
    current = os.pathsep.join([str(classes), cp])
    config_test = "com.iruixos.markandmantle.RecyclingConfigCheck"
    fresh = Path(work) / "fresh-settings"
    fresh.mkdir()
    subprocess.run(["java", "-ea", "-cp", current, config_test, "fresh"], cwd=fresh, check=True)
    if args.split:
        split = Path(work) / "split-settings"
        split.mkdir()
        old = os.pathsep.join([str(classes), str(args.split.resolve(strict=True)), paper])
        subprocess.run(["java", "-ea", "-cp", old, config_test, "seed-rc13"], cwd=split, check=True)
        subprocess.run(["java", "-ea", "-cp", current, config_test, "upgrade"], cwd=split, check=True)
    if args.previous:
        old = os.pathsep.join([str(classes), str(args.previous.resolve(strict=True)), paper])
        subprocess.run(["java", "-ea", "-cp", old, "com.iruixos.markandmantle.Rc12RecyclingSeed"], cwd=work, check=True)
    subprocess.run(["java", "-ea", "-cp", current, "com.iruixos.markandmantle.RecyclingCheck"],
                   cwd=work, check=True, timeout=120)
