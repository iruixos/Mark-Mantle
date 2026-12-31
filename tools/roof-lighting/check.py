"""Check routes, nighttime lighting, all mount sites and six edited pre-RC17 halls."""
import argparse
import os
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parents[2]
TOOLS = ROOT / "tools"
HERE = Path(__file__).resolve().parent
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--legacy", "--rc3", type=Path, required=True, help="packaged RC3 or RC16 plugin")
parser.add_argument("--game-classpath", type=Path, required=True,
                    help="text file containing the Minecraft 26.4.1 game JAR and its runtime classpath")
args = parser.parse_args()
old = args.legacy.resolve(strict=True)
version = ElementTree.parse(ROOT / "pom.xml").getroot().findtext("{*}version")
plugin = (ROOT / "target" / f"MarkAndMantle-{version}.jar").resolve(strict=True)


def classpath(entries):
    return os.pathsep.join(str(Path(entry).resolve(strict=True)) for entry in entries)


paper = classpath((os.environ.get("PAPER_CP") or (ROOT / "target/protection-classpath").read_text()).strip().split(os.pathsep))
game = classpath(args.game_classpath.read_text().strip().split(os.pathsep))
with TemporaryDirectory(prefix="mam-roof-") as temp:
    work = Path(temp)
    fixture = work / "fixture"
    native = work / "native"
    plans = work / "plans"
    mounts = work / "mounts"
    for folder in (fixture, native, plans, mounts):
        folder.mkdir()
    sources = [TOOLS / name for name in ("dev22-staging/fixture/JavaPlugin.java", "dev22-staging/FixtureServer.java",
                                         "catalogues/fixture/ProfileRegistries.java",
                                         "willowmere-boards/BoardWorld.java", "willowmere-boards/WillowmereCheck.java")]
    services = fixture / "META-INF/services"
    services.mkdir(parents=True)
    (services / "io.papermc.paper.registry.RegistryAccess").write_text("com.iruixos.markandmantle.ProfileRegistries\n")
    subprocess.run(["javac", "--release", "25", "-proc:none", "-cp", str(plugin) + os.pathsep + paper, "-d", fixture,
                    *sources, HERE / "RoofPlans.java", HERE / "RoofUpgradeCheck.java", TOOLS / "recycling/RecyclingHallUpgrade.java"], check=True)
    subprocess.run(["javac", "--release", "25", "-proc:none", "-cp", game, "-d", native, HERE / "RoofLightCheck.java"], check=True)

    def run_fixture(jar, main, *parameters):
        cp = os.pathsep.join([str(fixture), str(jar), paper])
        subprocess.run(["java", "-Xmx768m", "-cp", cp, "com.iruixos.markandmantle." + main, *parameters],
                       check=True, cwd=work, timeout=120)

    run_fixture(plugin, "RoofPlans", plans, mounts)
    halls = ("stonewatch", "red-mesa", "frostline", "tideglass", "sunspire", "willowmere")
    facings = ("NORTH", "EAST", "SOUTH", "WEST")
    assert {p.name for p in plans.glob("*.tsv")} == {f"{hall}_{facing}.tsv" for hall in halls for facing in facings}
    subprocess.run([sys.executable, "-B", HERE / "routes.py", plans], check=True)
    subprocess.run(["java", "-Xmx640m", "--enable-native-access=ALL-UNNAMED", "-cp", str(native) + os.pathsep + game,
                    "RoofLightCheck", plans, mounts], check=True, cwd=work, timeout=120)
    run_fixture(old, "RoofUpgradeCheck", "old")
    records = {p: p.read_bytes() for p in (work / "hall-blocks").glob("old-*.dat.gz")}
    registry = work / "roof-guild.yml"
    before = registry.read_bytes()
    run_fixture(plugin, "RoofUpgradeCheck", "reload")
    assert registry.read_bytes() == before, "startup rewrote the saved hall registry"
    run_fixture(plugin, "RoofUpgradeCheck", "extend")
    assert len(records) == 6 and all(p.read_bytes() == content for p, content in records.items()), "older terrain records changed"
    print(f"PASS {old.name} byte-identical registry on reload and all six old terrain records after new construction")
