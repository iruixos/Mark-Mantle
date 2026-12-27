"""Check the trader against the packaged plugin, generated hall plans and native Paper item stacks."""
import argparse
import os
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
from xml.etree import ElementTree

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--classpath", type=Path, required=True, help="File with the Paper 26.4.1 runtime and Mockito test classpath")
parser.add_argument("--mockito-agent", type=Path, required=True, help="Mockito core 5.20 Java agent JAR")
args = parser.parse_args()
version = ElementTree.parse(ROOT / "pom.xml").getroot().findtext("{*}version")
jar = (ROOT / "target" / f"MarkAndMantle-{version}.jar").resolve(strict=True)
api = (ROOT / "target/protection-classpath").read_text().strip()
paper = args.classpath.read_text().strip()
with TemporaryDirectory(prefix="mam-trader-") as temp:
    work = Path(temp)
    for folder, cp, sources, main, options in [
        ("layouts", api, [ROOT / "tools" / name for name in ("dev22-staging/fixture/JavaPlugin.java",
          "dev22-staging/FixtureServer.java", "willowmere-boards/BoardWorld.java")] + [HERE / "TraderFloors.java"],
         "TraderFloors", []),
        ("shop", paper, [HERE / "TraderCheck.java"], "TraderCheck",
         ["--enable-native-access=ALL-UNNAMED", "-Xshare:off", "-javaagent:" + str(args.mockito_agent.resolve(strict=True))]),
    ]:
        classes = work / folder
        classes.mkdir()
        cp = os.pathsep.join([str(jar), cp])
        subprocess.run(["javac", "--release", "25", "-proc:none", "-cp", cp, "-d", classes, *sources], check=True)
        subprocess.run(["java", "-ea", *options, "-cp", os.pathsep.join([str(classes), cp]),
                        "com.iruixos.markandmantle." + main], cwd=work, timeout=150, check=True)
