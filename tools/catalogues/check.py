"""Exercise catalogue upgrades and debug defaults against packaged JARs (Python 3 and PyYAML)."""
import argparse
from collections import Counter
from copy import deepcopy
import os
from pathlib import Path
from shutil import copytree
import subprocess
from tempfile import TemporaryDirectory
from xml.etree import ElementTree
from zipfile import ZipFile

import yaml


ROOT = Path(__file__).resolve().parents[2]
HERE = Path(__file__).resolve().parent
VERSION = ElementTree.parse(ROOT / "pom.xml").getroot().findtext("{*}version")
CURRENT = ROOT / "target" / f"MarkAndMantle-{VERSION}.jar"


def read(path):
    return yaml.safe_load(path.read_text())


def write(path, data):
    path.write_text(yaml.safe_dump(data, sort_keys=False))


def install_config(jar, directory):
    directory.mkdir(exist_ok=True)
    with ZipFile(jar) as archive:
        (directory / "config.yml").write_bytes(archive.read("config.yml"))


def files(directory):
    return {p.relative_to(directory): (p.read_bytes(), p.stat().st_mtime_ns)
            for p in directory.rglob("*") if p.is_file() and not p.is_symlink()}


# Independent expectations for fixed items only. A pack's required targets, not party size,
# select the bundled payout. The server continues to read the actual list from each contract.
REWARDS = {
    "A-1": ["DIAMOND 6", "EMERALD 24"],
    "A-4": ["EMERALD 40", "DIAMOND 8"],
    "A-5": ["EMERALD 48", "DIAMOND 10"],
    "S-1": ["DIAMOND 12", "EMERALD 40", "ECHO_SHARD 2", "BREEZE_ROD 1"],
    "S-5": ["EMERALD 56", "DIAMOND 16", "ECHO_SHARD 2", "NETHERITE_SCRAP 1"],
    "S-6": ["EMERALD 64", "DIAMOND 18", "ECHO_SHARD 3", "NETHERITE_SCRAP 1", "TOTEM_OF_UNDYING 1"],
}


def tier(entry):
    count = 1 + sum(m.get("count", 1) for m in entry.get("companions", {}).values())
    return f"{entry['rank']}-{count}"


def check_release(work, rc1, rc2, rc21, v111, previous):
    classes = work / "classes"
    classes.mkdir()
    paper = os.environ.get("PAPER_CP") or (ROOT / "target/protection-classpath").read_text().strip()
    staging = ROOT / "tools/dev22-staging"
    sources = [staging / "FixtureServer.java", staging / "fixture/JavaPlugin.java", *sorted(HERE.rglob("*.java"))]
    subprocess.run(["javac", "--release", "25", "-proc:none", "-cp", str(CURRENT) + os.pathsep + paper,
                    "-d", classes, *sources], check=True)
    services = classes / "META-INF/services"
    services.mkdir(parents=True)
    (services / "io.papermc.paper.registry.RegistryAccess").write_text("com.iruixos.markandmantle.ProfileRegistries\n")

    def start(directory, jar=CURRENT, *args, failure=None):
        cp = os.pathsep.join([str(classes), str(jar), paper])
        result = subprocess.run(["java", "-cp", cp, "com.iruixos.markandmantle.CatalogueCheck", *args],
                                cwd=directory, text=True, capture_output=True, timeout=45)
        if failure is not None:
            assert result.returncode != 0 and failure in result.stderr, result.stderr
        elif result.returncode != 0:
            raise AssertionError(result.stderr)
        return result.stdout

    subprocess.run(["java", "-cp", os.pathsep.join([str(classes), str(CURRENT), paper]),
                    "com.iruixos.markandmantle.MapRingCheck"], cwd=work, check=True, timeout=45)
    fresh = work / "fresh"
    install_config(CURRENT, fresh)
    default = read(fresh / "config.yml")
    assert default["bounties"]["structures"]["debug"] == {"console": False, "operators": False}
    assert default["bounties"]["structures"]["show-progress-bar"] and "development-hud" not in default
    with ZipFile(CURRENT) as archive:
        assert not any(name.endswith("/DevelopmentHud.class") for name in archive.namelist())
    assert "348 contracts" in start(fresh)
    payouts = Counter()
    for path in fresh.glob("contracts-*.yml"):
        for contract_id, entry in read(path).items():
            if entry["rank"] in ("A", "S"):
                assert entry["rewards"] == REWARDS[tier(entry)], contract_id
                payouts[tier(entry)] += 1
    assert payouts == {"A-1": 60, "A-4": 6, "A-5": 6, "S-1": 60, "S-5": 6, "S-6": 6}
    print("PASS all 144 A/S turn-in lists in six halls, including 24 packs")
    with ZipFile(CURRENT) as archive:
        old_rewards = yaml.safe_load(archive.read("migrations/1.1.2-rewards.yml"))
    balance = start(fresh, CURRENT, "balance")
    assert "72 A-rank contracts" in balance and "498 required enemies" in balance
    print(balance.strip())
    assert not list(fresh.glob(".*"))
    before = files(fresh)
    start(fresh)
    assert files(fresh) == before
    damaged = work / "damaged-record"
    copytree(fresh, damaged)
    record = damaged / "migrations/catalogues.yml"
    incomplete = read(record)
    del incomplete["encounter-packs"]
    write(record, incomplete)
    (damaged / ".encounters-dev5-frontier").touch()
    before = files(damaged)
    start(damaged, failure="Expected a profile list")
    assert files(damaged) == before
    (fresh / "contracts-frontier.yml").unlink()
    assert "348 contracts" in start(fresh)
    assert not list(fresh.rglob("*.pre-1.1.3*.bak"))
    print("PASS fresh install, no dotfiles, all 348 contracts, stable restart and regenerated catalogue")
    debug = work / "debug"
    debug.mkdir()
    print(start(debug, CURRENT, "debug").strip())

    def check_older_catalogue(path, content, suffix="rc22"):
        before, after = yaml.safe_load(content), read(path)
        assert before.keys() == after.keys()
        for contract_id, old_entry in before.items():
            new_entry = after[contract_id]
            if old_entry["rewards"] != new_entry["rewards"]:
                assert old_entry["rewards"] == old_rewards[tier(old_entry)], contract_id
                assert new_entry["rewards"] == REWARDS[tier(new_entry)], contract_id
            immutable = lambda e: {k: v for k, v in e.items()
                                   if k not in ("combat", "companions", "mob", "clue", "rewards")}
            size = lambda e: sum(m.get("count", 1) for m in e.get("companions", {}).values())
            assert immutable(old_entry) == immutable(new_entry) and size(new_entry) == size(old_entry), contract_id
            if old_entry["rank"] in ("B", "C", "D"):
                assert old_entry["combat"]["health"] == new_entry["combat"]["health"], contract_id
        assert Path(str(path) + f".pre-{suffix}.bak").read_bytes() == content

    if previous is not None:
        with ZipFile(previous) as old, ZipFile(CURRENT) as new:
            for name in ("config.yml", "equipment-loot.yml", "guild-progression.yml",
                         "recycling-rates.yml", "guild-trader.yml"):
                assert old.read(name) == new.read(name), name
        original, reference = work / "v112", work / "reference112"
        for directory, jar in ((original, previous), (reference, CURRENT)):
            install_config(jar, directory)
            config = read(directory / "config.yml")
            config["profiles"]["custom"] = {}
            write(directory / "config.yml", config)
            assert "398 contracts" in start(directory, jar)
        edited = work / "edits112"
        copytree(original, edited)
        # Interrupt the last backup, then model a restart with only one new catalogue in place.
        retry = work / "retry112"
        copytree(original, retry)
        originals = {p: p.read_bytes() for p in retry.rglob("*.yml")}
        last = retry / "contracts-custom.yml"
        blocked = Path(str(last) + ".pre-1.1.3.bak")
        blocked.write_bytes(originals[last])
        blocked.chmod(0)
        try:
            if not os.access(blocked, os.R_OK):  # Root can read mode 000.
                start(retry, failure=blocked.name)
                assert all(path.read_bytes() == raw for path, raw in originals.items())
                assert (retry / "contracts-frontier.yml.pre-1.1.3.bak").exists()
                print("PASS failed final backup leaves all live reward lists and the ledger intact")
        finally:
            blocked.chmod(0o600)
        frontier = retry / "contracts-frontier.yml"
        Path(str(frontier) + ".pre-1.1.3.bak").write_bytes(originals[frontier])
        frontier.write_bytes((reference / frontier.name).read_bytes())
        start(retry)
        for path in retry.glob("contracts-*.yml"):
            assert read(path) == read(reference / path.name)
            assert Path(str(path) + ".pre-1.1.3.bak").read_bytes() == originals[path]
            assert len(list(retry.glob(path.name + ".pre-1.1.3*.bak"))) == 1
        print("PASS interrupted 1.1.3 upgrade finishes on retry without duplicate or overwritten backups")
        before = files(original)
        assert "398 contracts" in start(original)
        changed = 0
        for path in original.glob("contracts-*.yml"):
            raw = before[Path(path.name)][0]
            assert Path(str(path) + ".pre-1.1.3.bak").read_bytes() == raw
            expected = yaml.safe_load(raw)
            for entry in expected.values():
                key = tier(entry)
                if key in REWARDS:
                    assert entry["rewards"] == old_rewards[key]
                    entry["rewards"] = REWARDS[key]
                    changed += 1
            assert read(path) == expected == read(reference / path.name), path
        assert changed == 164
        ledger = Path("migrations/catalogues.yml")
        saved = original / "migrations/catalogues.yml.pre-1.1.3.bak"
        assert saved.read_bytes() == before[ledger][0]
        assert read(original / ledger)["bounty-rewards-1-1-3"] == sorted(config["profiles"])
        assert not list(original.glob("config.yml.pre-*.bak"))
        assert before[Path("config.yml")][0] == (original / "config.yml").read_bytes()
        before = files(original)
        start(original)
        assert before == files(original)
        print("PASS 1.1.2 to 1.1.3, 398 entries, 164 stock lists updated, earlier payouts backed up, gear and XP unchanged")

        path = edited / "contracts-frontier.yml"
        rows = read(path)
        singles = [key for key, row in rows.items() if tier(row) == "S-1"]
        rows[singles[0]]["rewards"][0] = "DIAMOND 11"
        rows[singles[1]]["rewards"].append("GOLD_INGOT 4")
        rows[singles[2]]["rewards"].pop()
        rows[singles[3]]["rewards"].reverse()
        rows[singles[4]]["equipment-rolls"] = {"guaranteed": 4}
        rows[singles[4]]["xp-multiplier"] = 1.25
        rows["local-contract"] = deepcopy(rows[singles[5]])
        del rows[singles[6]]
        rows["dev9-elite-host"]["rewards"] = ["EMERALD 13"]
        rows["dev9-banner-company"]["companions"].popitem()
        write(path, rows)
        raw = b"# Guild rewards\n" + path.read_bytes()
        path.write_bytes(raw)
        backup = Path(str(path) + ".pre-1.1.3.bak")
        backup.write_bytes(b"existing backup")
        untouched = edited / "contracts-frost.yml"
        frozen = read(untouched)
        for row in frozen.values():
            if tier(row) in REWARDS:
                row["rewards"] = ["EMERALD 1"]
        write(untouched, frozen)
        untouched_bytes = untouched.read_bytes()
        bad = work / "invalid112"
        copytree(edited, bad)
        entries = read(bad / "contracts-custom.yml")
        next(iter(entries.values()))["rewards"] = ["TOTEM_OF_UNDYING 2"]
        write(bad / "contracts-custom.yml", entries)
        snapshot = files(bad)
        start(bad, failure="Invalid bounty reward")
        assert snapshot == files(bad)
        saved = edited / "migrations/catalogues.yml.pre-1.1.3.bak"
        saved.write_bytes(b"operator ledger backup")
        old_ledger = (edited / ledger).read_bytes()
        start(edited)
        assert saved.read_bytes() == b"operator ledger backup"
        assert (edited / "migrations/catalogues.yml.pre-1.1.3.1.bak").read_bytes() == old_ledger
        result = read(path)
        assert path.read_bytes().startswith(b"# Guild rewards")
        assert backup.read_bytes() == b"existing backup"
        assert Path(str(path) + ".pre-1.1.3.1.bak").read_bytes() == raw
        assert untouched.read_bytes() == untouched_bytes and not list(edited.glob("contracts-frost.yml.pre-*"))
        assert rows.keys() == result.keys()
        for key in [*singles[:4], "local-contract", "dev9-elite-host", "dev9-banner-company"]:
            assert rows[key] == result[key], key
        assert result[singles[4]] == {**rows[singles[4]], "rewards": REWARDS["S-1"]}
        result[singles[5]]["rewards"] = old_rewards["S-1"]
        write(path, result)
        snapshot = files(edited)
        start(edited)
        assert snapshot == files(edited)
        print("PASS custom payouts, added and removed items, reordered lists, IDs, counts, XP and gear overrides, validation and restart")

    if v111 is not None:
        baseline, reference = work / "v111", work / "reference"
        for directory, jar in ((baseline, v111), (reference, CURRENT)):
            install_config(jar, directory)
            config = read(directory / "config.yml")
            config["profiles"]["custom"] = {}
            write(directory / "config.yml", config)
            assert "398 contracts" in start(directory, jar)
        custom = work / "admin"
        copytree(baseline, custom)
        old = {p.name: p.read_bytes() for p in baseline.glob("contracts-*.yml")}
        assert "398 contracts" in start(baseline)
        for name, content in old.items():
            path = baseline / name
            expected, actual = read(reference / name), read(path)
            for key in expected:
                assert actual[key] == expected[key], (name, key, actual[key], expected[key])
            check_older_catalogue(path, content, "1.1.2")
        before = files(baseline)
        start(baseline)
        assert files(baseline) == before
        print("PASS 1.1.1 to 1.1.3, 398 contracts equal to fresh, original backups, rewards and repeat startup")

        path = custom / "contracts-frontier.yml"
        entries = read(path)
        entries["ravine-captain"]["combat"]["health"] = 61
        entries["ravine-captain"]["rewards"] = ["GOLD_INGOT 1"]
        entries["ashen-marshal"]["combat"]["heavy-attack-damage"] = 21
        entries["ashen-marshal"]["clue"] = "My old clue"
        entries["hollow-king"]["combat"]["ability-cooldown-seconds"] = 24
        entries["hollowpath-commander"]["combat"]["equipment"]["main-hand"] = {"material": "IRON_AXE"}
        del entries["greenmantle-breaker"]["combat"]["equipment"]["main-hand"]
        entries["blackwood-huntmaster"]["mob"] = "STRAY"
        entries["dev9-elite-host"]["companions"]["melee"]["count"] = 1
        del entries["dev9-banner-company"]["companions"]["ranged"]
        entries["my-own"] = entries.pop("old-watch-revenant")
        del entries["watch-breaker"]
        write(path, entries)
        content = b"# My custom header\n" + path.read_bytes().replace(b"health: 61\n", b"health: 61  # Boss tuning\n")
        path.write_bytes(content)
        backup = Path(str(path) + ".pre-1.1.2.bak")
        backup.write_bytes(b"prior backup")
        cfg = custom / "config.yml"
        settings = read(cfg)
        settings["bounties"]["parties"]["scaling"]["damage-per-member"] = 0.25
        write(cfg, settings)
        original_config = cfg.read_bytes()
        extras = custom / "contracts-coast.yml"
        named = read(extras)
        named["the-gannet-articles"]["companions"]["mossel-pike"]["combat"]["health"] = 29
        write(extras, named)
        start(custom)
        edited = read(path)
        assert backup.read_bytes() == b"prior backup" and Path(str(path) + ".pre-1.1.2.1.bak").read_bytes() == content
        assert cfg.read_bytes() == original_config and "# My custom header" in path.read_text() and "# Boss tuning" in path.read_text()
        assert edited["ravine-captain"]["rewards"] == ["GOLD_INGOT 1"]
        combat = edited["ravine-captain"]["combat"]
        assert combat["health"] == 61 and combat["attack-damage"] == 9
        marshal = edited["ashen-marshal"]
        assert marshal["combat"]["heavy-attack-damage"] == 21 and "abilities" not in marshal["combat"]
        assert marshal["clue"] == "My old clue" and marshal["combat"]["health"] == 105
        assert edited["hollow-king"]["combat"]["ability-cooldown-seconds"] == 24
        assert edited["hollow-king"]["combat"]["ground-slam-damage"] == 16
        assert edited["blackwood-huntmaster"] == entries["blackwood-huntmaster"]
        assert edited["my-own"] == entries["my-own"] and "old-watch-revenant" not in edited and "watch-breaker" not in edited
        for key in ("greenmantle-breaker", "hollowpath-commander"):
            assert edited[key]["mob"] == "ZOMBIE"
            assert edited[key]["combat"]["equipment"] == entries[key]["combat"]["equipment"]
        for key in ("dev9-elite-host", "dev9-banner-company"):
            assert edited[key]["companions"] == entries[key]["companions"]
            assert edited[key]["clue"] == entries[key]["clue"]
        escort = read(extras)["the-gannet-articles"]["companions"]["mossel-pike"]["combat"]
        assert escort["health"] == 29 and escort["ground-slam-damage"] == 14
        edited["ravine-captain"]["combat"]["health"] = 69
        write(path, edited)
        before = files(custom)
        start(custom)
        assert files(custom) == before
        print("PASS per-field overrides, custom species and equipment, new/deleted entries, pack edits, comments, old backups and idempotence")

    if rc21 is not None:
        stock, reference = work / "rc21", work / "rc22-reference"
        for directory, jar in ((stock, rc21), (reference, CURRENT)):
            install_config(jar, directory)
            config = read(directory / "config.yml")
            config["profiles"]["custom"] = {}
            write(directory / "config.yml", config)
            assert "398 contracts" in start(directory, jar)
        edited_dir = work / "rc21-edited"
        copytree(stock, edited_dir)
        original = {p.name:p.read_bytes() for p in stock.glob("contracts-*.yml")}
        assert "398 contracts" in start(stock)
        for name, content in original.items():
            path = stock / name
            assert read(path) == read(reference / name), name
            check_older_catalogue(path, content)
        before = files(stock)
        start(stock)
        assert files(stock) == before

        path = edited_dir / "contracts-frontier.yml"
        entries = read(path)
        captain = entries["ravine-captain"]
        captain["combat"]["health"] = 61
        custom_chest = {"material":"IRON_CHESTPLATE","enchantments":{"minecraft:protection":2}}
        captain["combat"]["equipment"]["chestplate"] = custom_chest
        captain["combat"]["equipment"]["off-hand"] = {"material":"SHIELD"}
        del captain["combat"]["equipment"]["boots"]
        pack = next(id for id, e in entries.items() if e["rank"] == "A" and "ranged" in e.get("companions", {}))
        entries[pack]["companions"]["ranged"]["combat"]["ranged-damage"] = 4
        del entries["watch-breaker"]
        write(path, entries)
        start(edited_dir)
        edited = read(path)
        combat = edited["ravine-captain"]["combat"]
        assert combat["health"] == 61 and combat["attack-damage"] == 9
        assert combat["equipment"]["chestplate"] == custom_chest and combat["equipment"]["off-hand"] == {"material":"SHIELD"}
        assert "boots" not in combat["equipment"] and combat["equipment"]["main-hand"]["material"] == "DIAMOND_AXE"
        escort = edited[pack]["companions"]["ranged"]["combat"]
        assert escort["health"] == 30 and escort["ranged-damage"] == 4 and "watch-breaker" not in edited
        combat["attack-damage"] = 8
        write(path, edited)
        before = files(edited_dir)
        start(edited_dir)
        assert files(edited_dir) == before
        print("PASS actual RC21 upgrade matches fresh 1.1.3 in six stock and one starter catalogue, custom stats, slots, companions and deletions survive")
    if rc2 is not None:
        upgrade = work / "rc2"
        install_config(rc2, upgrade)
        assert "348 contracts" in start(upgrade, rc2)
        catalogue = upgrade / "contracts-frontier.yml"
        edited = read(catalogue)
        edited["ravine-captain"]["mob"] = "VINDICATOR"
        write(catalogue, edited)
        before = files(upgrade)
        assert "348 contracts" in start(upgrade)
        assert (upgrade / "config.yml").read_bytes() == before[Path("config.yml")][0]
        assert read(catalogue)["ravine-captain"] == edited["ravine-captain"]
        for path in upgrade.glob("contracts-*.yml"):
            check_older_catalogue(path, before[Path(path.name)][0])
        after = files(upgrade)
        start(upgrade)
        assert files(upgrade) == after
        print("PASS direct RC2 upgrade preserves config and edited species and applies stock A-rank balance once")
    if rc1 is None:
        return

    old = work / "rc1"
    install_config(rc1, old)
    assert "348 contracts" in start(old, rc1)
    markers = sorted(p.name for p in old.glob(".*"))
    assert len(markers) == 11 and all((old / name).stat().st_size == 0 for name in markers)
    disabled = "frost"
    config = read(old / "config.yml")
    del config["profiles"][disabled]
    config["development-hud"]["diagnostics"] = True
    config["bounties"]["structures"]["debug"]["operators"] = False
    config["bounties"]["min-distance"] = 701
    write(old / "config.yml", config)
    for profile in ("frontier", disabled):
        path = old / f"contracts-{profile}.yml"
        catalogue = read(path)
        del catalogue[next(key for key in catalogue if key.startswith("dev5-"))]
        catalogue["ravine-captain"]["mob"] = "VINDICATOR"
        catalogue["ravine-captain"]["combat"]["equipment"]["chestplate"]["material"] = "IRON_CHESTPLATE"
        write(path, catalogue)
    expected = {p.name: (p.read_bytes(), p.stat().st_mtime_ns) for p in old.glob("contracts-*.yml")}

    partial = work / "partial"
    copytree(old, partial)
    (partial / ".encounters-dev9-badlands").unlink()
    path = partial / "contracts-badlands.yml"
    edited = read(path)
    missing = next(key for key in edited if key.startswith("dev9-"))
    del edited[missing]
    write(path, edited)
    original = path.read_bytes()
    first = Path(str(path) + ".pre-dev9.bak")
    first.write_bytes(b"an earlier operator backup")
    start(partial)
    assert missing in read(path) and first.read_bytes() == b"an earlier operator backup"
    assert Path(str(path) + ".pre-dev9.1.bak").read_bytes() == original
    before = files(partial)
    start(partial)
    assert before == files(partial)

    invalid = work / "invalid"
    copytree(old, invalid)
    (invalid / "contracts-coast.yml").write_text("broken: 7\n")
    before = files(invalid)
    start(invalid, failure="contracts-coast.yml")
    assert files(invalid) == before
    for field in ("rank", "abilities"):
        mixed = work / ("mixed-" + field)
        copytree(old, mixed)
        path = mixed / "contracts-coast.yml"
        contents = read(path)
        entry = next(iter(contents.values()))
        if field == "rank":
            entry["rank"] = [entry["rank"], {"unexpected": "key"}]
        else:
            entry.setdefault("combat", {})["abilities"] = ["charge", {"unexpected": "key"}]
        write(path, contents)
        before = files(mixed)
        start(mixed, failure=field + " must be a list")
        assert files(mixed) == before
    print("PASS backup collision preserved both originals and invalid rank or ability lists left every file untouched")
    blocked = work / "blocked"
    copytree(old, blocked)
    (blocked / "migrations").write_text("operator file")
    start(blocked, failure="migrations")
    assert all((blocked / name).exists() for name in markers)
    (blocked / "migrations").unlink()
    start(blocked)
    assert not any((blocked / name).exists() for name in markers)

    (old / ".operator-file").touch()
    (old / ".balance-dev18-notes").write_text("keep contents")
    (old / ".balance-dev18-link").symlink_to(".operator-file")
    (old / ".encounters-dev5-unknown").touch()
    start(old)
    assert not any((old / name).exists() for name in markers)
    assert (old / ".operator-file").is_file() and (old / ".balance-dev18-link").is_symlink()
    assert (old / ".balance-dev18-notes").read_text() == "keep contents" and (old / ".encounters-dev5-unknown").exists()
    updated = read(old / "config.yml")
    assert "development-hud" not in updated and updated["bounties"]["min-distance"] == 701
    assert updated["bounties"]["structures"]["debug"] == {"console": True, "operators": False}
    for name, (content, mtime) in expected.items():
        path = old / name
        if name == f"contracts-{disabled}.yml":
            assert path.read_bytes() == content and path.stat().st_mtime_ns == mtime
        else:
            check_older_catalogue(path, content)
    assert read(old / "contracts-frontier.yml")["ravine-captain"] == yaml.safe_load(expected["contracts-frontier.yml"][0])["ravine-captain"]
    enabled_bytes = {name:(old / name).read_bytes() for name in expected if name != f"contracts-{disabled}.yml"}
    # Model a stop after the ledger was published and before the last old file was retired.
    (old / markers[0]).touch()
    start(old)
    assert not (old / markers[0]).exists()
    install_config(CURRENT, old)
    start(old)
    assert all((old / name).read_bytes() == content for name, content in enabled_bytes.items())
    check_older_catalogue(old / f"contracts-{disabled}.yml", expected[f"contracts-{disabled}.yml"][0])
    before = files(old)
    start(old)
    assert files(old) == before
    print("PASS actual RC1 markers, edited and disabled profiles, partial migration, failed validation, failed state publication, restart and config replacement")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--rc1", type=Path, help="also build and upgrade a data directory with the RC1 plugin JAR")
    parser.add_argument("--rc2", type=Path, help="also upgrade an RC2 installation with edited contracts")
    parser.add_argument("--rc21", type=Path, help="also verify fresh and customised RC21 catalogue upgrades")
    parser.add_argument("--v111", type=Path, help="also test the 1.1.1 combat and rewards upgrade")
    parser.add_argument("--previous", type=Path, help="also test the 1.1.2 stock and edited payouts")
    args = parser.parse_args()
    with TemporaryDirectory(prefix="mam-catalogues-") as tmp:
        check_release(Path(tmp), args.rc1.resolve(strict=True) if args.rc1 else None,
                      args.rc2.resolve(strict=True) if args.rc2 else None, args.rc21.resolve(strict=True) if args.rc21 else None,
                      args.v111.resolve(strict=True) if args.v111 else None,
                      args.previous.resolve(strict=True) if args.previous else None)
