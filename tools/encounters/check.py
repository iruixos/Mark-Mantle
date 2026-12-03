#!/usr/bin/env python3
"""Run the bounty, party, delivery and cache fixtures against the built release JAR."""
import argparse
import os
import subprocess
from pathlib import Path
from tempfile import TemporaryDirectory
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parents[2]
TOOLS = ROOT / "tools"
VERSION = ElementTree.parse(ROOT / "pom.xml").getroot().findtext("{*}version")
JAR = ROOT / "target" / f"MarkAndMantle-{VERSION}.jar"
sources = [
    "dev22-staging/fixture/JavaPlugin.java", "dev22-staging/FixtureServer.java",
    "dev22-staging/SearchCheck.java", "willowmere-boards/BoardWorld.java", "encounters/fixture/Sound.java",
    "catalogues/fixture/Enchantment.java", "catalogues/fixture/ProfileRegistries.java",
    "encounters/HallGuardCheck.java", "encounters/EncounterCheck.java", "encounters/PartyCombatCheck.java",
    "lectern/fixture/InternalAPIBridge.java", "encounters/BadlandsTerrainCheck.java", "encounters/PlacementSearchCheck.java",
    "delivery-check/DeliveryCheck.java", "delivery-check/CacheCheck.java",
]
paper = os.environ.get("PAPER_CP") or (ROOT / "target/protection-classpath").read_text().strip()
classpath = os.pathsep.join([str(JAR.resolve(strict=True)), *[str(Path(p).resolve(strict=True)) for p in paper.split(os.pathsep)]])
cases = ("SearchCheck", "BadlandsTerrainCheck", "PlacementSearchCheck", "EncounterCheck", "PartyCombatCheck", "DeliveryCheck", "CacheCheck", "HallGuardCheck")
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("case", nargs="?", choices=cases, help="run only the selected fixture")
case_name = parser.parse_args().case
with TemporaryDirectory(prefix="mam-release-check-") as tmp:
    work = Path(tmp)
    classes = work / "classes"
    classes.mkdir()
    services = classes / "META-INF/services"
    services.mkdir(parents=True)
    (services / "io.papermc.paper.registry.RegistryAccess").write_text("com.iruixos.markandmantle.ProfileRegistries\n")
    subprocess.run(["javac", "--release", "25", "-proc:none", "-cp", classpath,
                    "-d", classes, *[TOOLS / p for p in sources]], cwd=work, check=True)
    runtime = os.pathsep.join([str(classes), classpath])
    for name in ((case_name,) if case_name else cases):
        case = work / name
        case.mkdir()
        args = []
        if name == "DeliveryCheck":
            state = case / "records"
            state.mkdir()
            args.append(state)
        subprocess.run(["java", "-ea", "-cp", runtime, "com.iruixos.markandmantle." + name, *args],
                       cwd=case, check=True, timeout=120)
