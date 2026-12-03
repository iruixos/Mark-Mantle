#!/usr/bin/env python3
"""Exercise the lectern interaction and the commands emitted by its Paper dialogs."""
import os
import subprocess
from pathlib import Path
from tempfile import TemporaryDirectory
from xml.etree import ElementTree

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
version = ElementTree.parse(ROOT / "pom.xml").getroot().findtext("{*}version")
plugin = ROOT / "target" / f"MarkAndMantle-{version}.jar"
paper = os.environ.get("PAPER_CP") or (ROOT / "target/protection-classpath").read_text().strip()
classpath = os.pathsep.join([str(plugin.resolve(strict=True)), paper])
tools = ROOT / "tools"
with TemporaryDirectory(prefix="mam-ledger-") as temp:
    work = Path(temp)
    classes = work / "classes"
    classes.mkdir()
    sources = [tools / name for name in ("dev22-staging/fixture/JavaPlugin.java", "dev22-staging/FixtureServer.java",
                                         "willowmere-boards/BoardWorld.java")]
    subprocess.run(["javac", "--release", "25", "-proc:none", "-cp", classpath, "-d", classes,
                    *sources, *sorted(HERE.rglob("*.java"))], check=True)
    subprocess.run(["java", "-ea", "-cp", os.pathsep.join([str(classes), classpath]),
                    "com.iruixos.markandmantle.LedgerCheck"], cwd=work, check=True, timeout=90)
