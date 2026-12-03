"""Run the CoreProtect regression against packaged MAM and real vendor JDBC JARs."""
import argparse
import os
from pathlib import Path
import subprocess
from xml.etree import ElementTree
from tempfile import TemporaryDirectory

ROOT = Path(__file__).resolve().parents[2]
TOOLS = ROOT / "tools"
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--coreprotect", required=True, type=Path)
parser.add_argument("--duckdb", type=Path, help="DuckDB JDBC JAR, runs the DuckDB cases")
parser.add_argument("--sqlite", type=Path, help="SQLite JDBC JAR, runs the SQLite cases")
parser.add_argument("--rc16", type=Path, help="also upgrade six real RC16 hall records under each backend")
parser.add_argument("--baseline", type=Path, help="also reproduce the deferral using the beta.1 JAR")
parser.add_argument("--previous", type=Path, help="also replay the console spam using the beta.1.1 JAR")
parser.add_argument("--history-only", action="store_true", help="exercise wilderness placement history on the selected backends")
args = parser.parse_args()
drivers = {name: path for name, path in (("DUCKDB", args.duckdb), ("SQLITE", args.sqlite)) if path}
if not drivers or (args.baseline and not args.duckdb):
    parser.error("Supply a JDBC driver. The historical --baseline case also requires --duckdb.")

version = ElementTree.parse(ROOT / "pom.xml").getroot().findtext("{*}version")
hotfix = ROOT / "target" / f"MarkAndMantle-{version}.jar"
paper = os.environ.get("PAPER_CP") or (ROOT / "target/protection-classpath").read_text().strip()
libraries = [p.resolve(strict=True) for p in (args.coreprotect, *drivers.values())]
libraries.extend(Path(p).resolve(strict=True) for p in paper.split(os.pathsep))
sources = [
    TOOLS / "dev22-staging/fixture/JavaPlugin.java",
    TOOLS / "dev22-staging/FixtureServer.java",
    TOOLS / "catalogues/fixture/ProfileRegistries.java",
    TOOLS / "willowmere-boards/BoardWorld.java",
    TOOLS / "willowmere-boards/WillowmereCheck.java",
    TOOLS / "roof-lighting/RoofUpgradeCheck.java",
    TOOLS / "recycling/RecyclingHallUpgrade.java",
    TOOLS / "coreprotect/CoreProtectCheck.java",
    TOOLS / "coreprotect/HallHistoryCheck.java",
    TOOLS / "coreprotect/HallPreviewCheck.java",
    TOOLS / "coreprotect/RetryLogCheck.java",
    TOOLS / "coreprotect/HallNoticeCheck.java",
]

with TemporaryDirectory(prefix="mam-coreprotect-") as temp:
    work = Path(temp)
    classes = work / "classes"
    classes.mkdir()
    services = classes / "META-INF/services"
    services.mkdir(parents=True)
    (services / "io.papermc.paper.registry.RegistryAccess").write_text("com.iruixos.markandmantle.ProfileRegistries\n")
    cp = os.pathsep.join(map(str, [hotfix, *libraries]))
    subprocess.run(["javac", "--release", "25", "-proc:none", "-cp", cp, "-d", classes, *sources], check=True)
    cases = [(hotfix, "RetryLogCheck", []), (hotfix, "HallNoticeCheck", []),
             *((hotfix, "CoreProtectCheck", [name]) for name in drivers)]
    if args.history_only:
        cases = [(hotfix, "CoreProtectCheck", [name, "history-only"]) for name in drivers]
    if args.baseline:
        cases.insert(0, (args.baseline.resolve(strict=True), "CoreProtectCheck", ["DUCKDB", "baseline"]))
    if args.previous:
        cases.insert(0, (args.previous.resolve(strict=True), "RetryLogCheck", ["previous"]))
    for plugin, main, command in cases:
        case = work / "-".join([main, *command])
        case.mkdir()
        if args.rc16 and plugin == hotfix and main == "CoreProtectCheck":
            writer = os.pathsep.join(map(str, [classes, args.rc16.resolve(strict=True), *libraries]))
            subprocess.run(["java", "-Xmx768m", "-cp", writer, "com.iruixos.markandmantle.RoofUpgradeCheck", "old"],
                           cwd=case, timeout=90, check=True)
        runtime = os.pathsep.join(map(str, [classes, plugin, *libraries]))
        subprocess.run(["java", "--enable-native-access=ALL-UNNAMED", "-cp", runtime,
                        "com.iruixos.markandmantle." + main, *command], cwd=case, timeout=90, check=True)
