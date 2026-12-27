"""Run the packaged progression and delivery paths with Minecraft's matching vanilla enchantment data."""
import argparse
import json
import os
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
from xml.etree import ElementTree
from zipfile import ZipFile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
TOOLS = ROOT / "tools"


def enchantments(game):
    def members(kind, value):
        result = set()
        for entry in ([value] if isinstance(value, str) else value):
            if entry.startswith("#"):
                name = entry.removeprefix("#minecraft:")
                tag = json.loads(game.read(f"data/minecraft/tags/{kind}/{name}.json"))
                result.update(members(kind, tag["values"]))
            else:
                result.add(entry.removeprefix("minecraft:"))
        return result

    rows = []
    for file in sorted(n for n in game.namelist() if n.startswith("data/minecraft/enchantment/") and n.endswith(".json")):
        rule = json.loads(game.read(file))
        rows.append("\t".join([Path(file).stem, str(rule["max_level"]), ",".join(sorted(members("item",rule["supported_items"]))),
                                ",".join(sorted(members("enchantment",rule.get("exclusive_set",[]))))]))
    assert rows
    return "\n".join(rows)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--minecraft", type=Path, required=True, help="Minecraft 26.4.1 game JAR with vanilla data")
    parser.add_argument("--previous", type=Path, help="RC7 plugin JAR for milestone upgrade checks")
    parser.add_argument("--configured", type=Path, help="Also inspect each reward from this operator's milestones section")
    parser.add_argument("--loot-recovery-only", action="store_true", help="Run only the equipment configuration startup checks")
    args = parser.parse_args()
    if not args.loot_recovery_only and not args.previous:
        parser.error("--previous is required for milestone upgrade checks")
    version = ElementTree.parse(ROOT/"pom.xml").getroot().findtext("{*}version")
    plugin = ROOT/"target"/f"MarkAndMantle-{version}.jar"
    paper = os.environ.get("PAPER_CP") or (ROOT/"target/protection-classpath").read_text().strip()
    cp = os.pathsep.join([str(plugin.resolve(strict=True)),paper])
    with TemporaryDirectory(prefix="mam-milestones-") as temp:
        work = Path(temp)
        if args.configured:
            (work/"operator.yml").write_bytes(args.configured.read_bytes())
        classes = work/"classes"
        services = classes/"META-INF/services"
        services.mkdir(parents=True)
        (services/"io.papermc.paper.registry.RegistryAccess").write_text("com.iruixos.markandmantle.ProfileRegistries\n")
        if not args.loot_recovery_only:
            with ZipFile(args.previous) as old:
                (work/"rc7.yml").write_bytes(old.read("guild-progression.yml"))
        with ZipFile(args.minecraft) as game:
            assert json.loads(game.read("version.json"))["id"] == "26.4.1"
            (classes/"minecraft-enchantments.tsv").write_text(enchantments(game))
            recipe = json.loads(game.read("data/minecraft/recipe/netherite_upgrade_smithing_template.json"))
            slots = [recipe["key"][symbol] for row in recipe["pattern"] for symbol in row]
            assert sorted(slots)==sorted(["minecraft:diamond"]*7+["minecraft:netherrack", "minecraft:netherite_upgrade_smithing_template"])
            assert recipe["result"]=={"count":2,"id":"minecraft:netherite_upgrade_smithing_template"}
        sources = ["dev22-staging/fixture/JavaPlugin.java","dev22-staging/FixtureServer.java","delivery-check/DeliveryCheck.java",
                   "willowmere-boards/BoardWorld.java","catalogues/fixture/ProfileRegistries.java","milestones/Enchantment.java",
                   "milestones/MilestoneCheck.java","milestones/LootRecoveryCheck.java"]
        subprocess.run(["javac","--release","25","-proc:none","-cp",cp,"-d",classes,*[TOOLS/s for s in sources]],check=True)
        runtime = os.pathsep.join([str(classes),cp])
        recovery = work/"loot-recovery"
        recovery.mkdir()
        subprocess.run(["java","-ea","-cp",runtime,"com.iruixos.markandmantle.LootRecoveryCheck"],
                       cwd=recovery,check=True,timeout=120)
        if args.loot_recovery_only:
            return
        subprocess.run(["java","-ea","-cp",runtime,"com.iruixos.markandmantle.MilestoneCheck"],
                       cwd=work,check=True,timeout=120)


if __name__ == "__main__":
    main()
