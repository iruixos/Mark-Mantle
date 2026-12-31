# Building and checking Mark & Mantle

Use JDK 25, Maven and Python 3.10 or newer. Run commands from the project root on a POSIX filesystem. The Maven build includes JUnit tests for guild and hall persistence, progression, migration backups, restoration, special attack damage and saved party scaling.

```sh
mvn -B -ntp clean verify
python3 tools/verify-release.py
```

The verifier checks the version, README, artwork, release notes, plugin descriptor, Maven metadata, licence, packaged resources and Java class set. It can also run from an extracted source archive. A local build outputs `target/MarkAndMantle-1.2.2.jar`.

## Hall layouts

The three text drawings under `src/main/resources/halls/` are sparse, south-facing layers. A palette code selects block data, `..` leaves the cell alone and `--` requires air. Each `@` sets the height from the entry floor. The row number is the distance inward from the entrance. Preview, construction and expansion use the same rotated cells. Treat a shipped drawing as recovery data. Give any future structural changes their own version so a paused build can still verify its recorded edits.

The `roof-lighting/check.py` command below also exercises all six stock layouts in all four directions without skylight. It verifies lamp supports, a minimum of eight on spawnable floors and roofs and nonzero block light through three blocks of flat surrounding ground. `routes.py` checks stair direction, headroom, beds, guard posts, service access and connections to the new rooms. It verifies the five Stonewatch lectern positions, the direction of each book, a reachable place to stand directly in front, the two library lamps, the paired map tables and level approaches to the three carpets. It also requires three clear lanes through the Tideglass seating area in every orientation. The [hall guide](../docs/GUILD_HALLS.md) covers practical placement.

## Prepare a main release

Commit the reviewed changes on `main`. Then run the following commands.

```sh
python3 tools/verify-release.py --tag release-1.2.2 --build
(cd target && sha256sum -c SHA256SUMS)
```

This requires a clean checkout. If a local release tag already exists it must point at HEAD. The script exports the commit with Git, builds it from the ZIP in a temporary directory, verifies the resulting JAR and writes the JAR, source ZIP and checksums under `target/`. It never tags, pushes or publishes. Run the server checks against that JAR. Sign and verify the final JAR before distribution. Keep the matching `.jar.sig` alongside the JAR and include both in the release checksums. See the [upgrade checklist](../INSTALL.md).

## Packaged regression checks

The eight check scripts compile fixtures in temporary directories against the built JAR. These scripts use ordinary Python and the Java tools on PATH. Keep old server builds, test databases and optional dependencies outside the checkout. Use archived copies of plugins you trust. The checks run their code.

First generate the Paper API classpath. Run this step again after `mvn clean`.

```sh
mvn -B -ntp org.apache.maven.plugins:maven-dependency-plugin:3.9.0:build-classpath \
  -DincludeScope=compile -Dmdep.outputFile=target/protection-classpath
python3 tools/catalogues/check.py
python3 tools/encounters/check.py
python3 tools/lectern/check.py
python3 tools/recycling/check.py
```

These exercise contract parsing, defaults and migrations, wilderness searches, group combat, inventory and cache payouts, hall guards, board interactions and recycling. Run `python3 tools/encounters/check.py PartyCombatCheck` for the configured aggro boundary, sight, event cancellation and Frostbite projectile ownership checks. Use `HallGuardCheck` for guard patrol and return behaviour. The tower tests in `mvn verify` check a fixed set of hunt IDs for varied, repeatable damage and connected masonry.

### Historical and runtime checks

Set the variables below to absolute paths to your own test inputs. RC and beta variables refer to the corresponding archived MarkAndMantle 1.0.0 builds.

- `PREVIOUS` points to the original 1.1.2 JAR and `V111` to 1.1.1. These tests compare upgraded and fresh profiles, including the starter template. They check the turn-in lists, preservation of edited payouts and deleted contracts, validation failures, backup contents and repeat starts. The lectern fixture checks all ten rank and target combinations against the packaged gear weights. It indexes stations from a separate copy of the expanded hall, opens a ledger and a brief, and checks that replacing a hall invalidates the previous offers even at the same site.
- `PAPER_GAME` is the patched Paper 26.4.1 game JAR containing vanilla data.
- `GAME_CP` points to a text file with a colon-separated classpath of the unmodified Minecraft 26.4.1 server and its runtime libraries. Use absolute paths. The lighting fixture uses the vanilla lighting engine.
- `TRADER_CP` points to a second classpath file for Paper 26.4.1 and its libraries, Mockito Core 5.20.0 and its dependencies. Set `MOCKITO` to that Mockito Core JAR.
- `CORE`, `DUCK` and `SQLITE` are the CoreProtect plugin and corresponding DuckDB and SQLite JDBC JARs. The 26.4.1 test used the local `25.0+local.060d4da.mc26.4.1` build with DuckDB 2.0.1.0 and SQLite 3.49.1.0. The separate historical test used CoreProtect 24.1 and DuckDB 1.4.5.0.

```sh
python3 tools/catalogues/check.py --rc1 "$RC1" --rc2 "$RC2" --rc21 "$RC21" --v111 "$V111" --previous "$PREVIOUS"
python3 tools/milestones/check.py --minecraft "$PAPER_GAME" --previous "$RC7"
python3 tools/recycling/check.py --previous "$RC12" --split "$RC13"
python3 tools/roof-lighting/check.py --legacy "$RC16" --game-classpath "$GAME_CP"
python3 tools/guild-trader/check.py --classpath "$TRADER_CP" --mockito-agent "$MOCKITO"
python3 tools/coreprotect/check.py --coreprotect "$CORE" --duckdb "$DUCK" --sqlite "$SQLITE" --rc16 "$RC16"
python3 tools/coreprotect/check.py --coreprotect "$CORE24" --duckdb "$DUCK24" --sqlite "$SQLITE" \
  --rc16 "$RC16" --baseline "$BETA1" --previous "$BETA1_1"
```

Test on a separate Paper server before rollout. Include a restricted player, one existing hall, a pack hunt, a shop reload, a reward claim and a restart. Never run staging probes on a production world. For [the 1.1.2 combat checks](../docs/BOUNTY_BALANCE.md), verify a stationary hit, a sidestep and a line-of-sight break. Check repeated Frostbite fire after a restart and competing offers for the Court Hexer.

## Optional operator bundle

After the main release build, `python3 tools/package-release.py /path/to/companion-jars` prepares a separate distribution ZIP and a `.sha256` file. Supply the four JARs listed in [companion-checksums.txt](companion-checksums.txt) directly in that directory. An existing ZIP with those exact `companions/` entries also works. Missing files, duplicate ZIP entries or mismatched builds stop packaging. The script does not fetch plugins.

Extract the distribution into an empty directory, verify its internal `SHA256SUMS` and read `INSTALL.md`. The archive keeps the guild JAR in `plugins/` and the optional plugins and licences in `companions/`. Install the features you need individually. Keep the operator bundle separate from the standalone public JAR.
