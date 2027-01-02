# Install Mark & Mantle 1.2.3

Use **Minecraft Java Edition 26.4.1**, **Paper 26.4.1 build 88 beta** and **Java 25**. The plugin uses Paper’s standard scheduler and a POSIX server filesystem with hard links, atomic file replacement and directory sync. Native Windows server storage and Folia are unsupported. Players can use a vanilla client on any supported client platform. Use Easy, Normal or Hard in the hunt world.

## New installation

1. Stop the server. Put `MarkAndMantle-1.2.3.jar` and its matching `MarkAndMantle-1.2.3.jar.sig` in `plugins/`. The plugin runs on its own. Keep any source ZIP, documentation and unused optional plugins outside this directory.
2. Start Paper. Look for `MarkAndMantle v1.2.3`, the integration status and any startup warnings. Configuration and player records live in `plugins/MarkAndMantle/`.
3. Stand on dry, fairly level ground at the intended front steps. Run `/mam guildhall preview stonewatch south`. South faces **out** of the door. Check the outline, move clear and run `/mam guildhall create stonewatch` within two minutes.
4. Use an ordinary account to open the receptionist’s menu and the white D-rank lectern. Keep two empty slots for a contract book and map. See [your first bounty](README.md#your-first-bounty) and [hall placement](README.md#place-a-guild-hall).

[Getting started (PDF)](docs/Mark-and-Mantle-Getting-Started.pdf) · [Guild hall floor plans](docs/GUILD_HALLS.md) · [Original 1.0.0 floor plans (PDF)](docs/guild-hall-floor-plans.pdf)

## Updating an existing server

**Existing Stonewatch halls** · Leave the books and lecterns in place. Expanded halls get the [new station locations](docs/GUILD_HALLS.md#stonewatch-station-move) automatically. The move leaves exterior work and the terrain archive alone. Check for player storage or other builds at the desks, by the library shelves or at the front window below the map loft. The plugin saves `guild-state.yml.pre-1.2.2.bak` before updating an old Stonewatch registration.

**From 1.2.0** · The plugin also [repairs the upper walkways, rails and exterior trapdoors](docs/GUILD_HALLS.md#repairs-to-expanded-halls) in existing Stonewatch and Tideglass halls. The repair checks only the relevant fittings and their supports for block changes. It does no new excavation. Modified blocks can pause work. Bounty lecterns become usable as soon as work finishes, including in Red Mesa Lodge after an expansion.

**Unexpanded halls** · Stonewatch, Tideglass and Red Mesa Lodge still on their original layout expand at their current anchors when their worlds load. Terrain in the new build is cleared, including the space below Red Mesa. Review the [site requirements and relocation guide](docs/GUILD_HALLS.md) before starting Paper.

1. Stop Paper and take a matched backup of the server JAR, worlds, players, plugin JARs, plugin data and protection databases. Take a copy of the entire `plugins/MarkAndMantle/` folder, including hidden files. Keep the player journals, reward receipts, hall terrain records, wilderness journals, recycling ledger, `recycling/issuer.key` and `migrations/catalogues.yml` together.
2. Rehearse the update on a copy. Upgrade Paper and install one compatible JAR per plugin. Replace the previous MarkAndMantle JAR with `MarkAndMantle-1.2.3.jar` and keep the matching `MarkAndMantle-1.2.3.jar.sig` beside it. Keep your data, configurations and catalogues. Apply the permission changes below before reopening the server.
3. Start the copy. Check the console for migration, protection and recovery notices. Visit a hall as soon as its expansion finishes. Before restarting, open a bounty lectern, read a contract and return to the ledger. Check that restricted accounts still respect rank and permission limits. Check active hunts, the journal, merchant prices and a reward turn-in. Use `/mam guildhall list` and `/mam bounty structures` to inspect any deferred work.
4. If a journal is unreadable, keep it and restore the matching file from backup or repair the reported entry while Paper is stopped. An empty legacy progression file needs attention before import. A malformed list of contract ranks, combat abilities or rewards must be fixed before use. Deleting a payment receipt or replacing the issuer key can break recovery.
5. Review your [trader configuration](docs/TRADER_EDITOR.md) before enabling the optional browser editor. Existing shops use the stock exchange rates if the exchange section is missing. Use `/mam trader reload` to apply validated trader settings. Other configuration changes need a restart.

**After starting 1.2.3**, check `/mam guildhall list` and the console. A hall marked `station move pending`, `expansion pending` or `repair pending` may still be in the queue. Keep all versioned backups of the guild registry and individual terrain records. Let occupancy conflicts clear. For a blocked site, check `/mam guildhall obstructions <id>` and the [full report](docs/GUILD_HALLS.md#read-an-obstruction-report), resolve the reported problem and run `/mam guildhall upgrade <id>`. Inspect lighting and paths after any local remodelling. Roll back only by restoring a matched world and data backup.

**If upgrading from 1.1.2 or earlier**, the 1.1.3 reward migration still runs. Leave `contracts-*.yml` and `migrations/catalogues.yml` in place. On the first start after 1.1.2 the plugin backs up the affected files with a `.pre-1.1.3.bak` suffix and updates unchanged A and S reward lists. Existing claims and edited payouts retain their original items. Compare the files with their backups and check a new offer before reopening. The [reward guide](docs/BOUNTY_REWARDS.md#server-upgrades) covers custom profiles and disabled halls. Servers upgrading from 1.1.1 or earlier also receive the [combat changes](docs/BOUNTY_BALANCE.md#upgrading-a-server).

**BountyGuild installations.** Remove the old BountyGuild JAR before startup. With only `plugins/BountyGuild/` present, Mark & Mantle migrates the folder automatically. If both data folders exist, startup stops so you can reconcile them from a matched backup. See [older upgrade notes](docs/LEGACY_UPGRADES.md) for release candidates, including changed lecterns, equipment tables and recycling stations.

## Permissions

The prefix changed after 1.0.2, starting in 1.0.4-dev.2. Migrate the following user and group rules in LuckPerms or your permissions manager. Preserve **denials**, server and world contexts, and expiration times. An old denial of guild use will no longer override the default access for everyone. A server using only the defaults needs no edits.

| Previous rule | Current rule | Default |
| --- | --- | --- |
| `bountyguild.use` | `markandmantle.use` | Everyone |
| `bountyguild.admin` | `markandmantle.admin` | Operators |
| `bountyguild.hall.bypass` | `markandmantle.hall.bypass` | Operators |

Leave existing item, player, entity and world identifiers intact. The saved `bountyguild:` namespace is still in use. Builders must also switch on `/mam guildhall maintenance on` to edit an active hall. This mode clears when they leave.

## Optional companion compatibility

These versions were checked together on Paper 26.4.1. Each companion has its own data directory. Install only the features your server uses.

| Plugin | Integration |
| --- | --- |
| [WayBridge 1.1.0](https://github.com/iruixos/WayBridge/releases) | Guild edits respect registered warp signs and their supports. |
| [VanillaPlusSuite 1.6.0](https://github.com/iruixos/VanillaPlusSuite/releases) | Private death chests reserve their footprint. Armored Elytra separation preserves guild gear identity. |
| [Reapwright 2.4.3](https://github.com/iruixos/Reapwright/releases) | Harvest and mining checks can recognise generated guild structures. |
| [Duskweaver 1.5.0](https://github.com/iruixos/Duskweaver/releases) | Time and sleep rules coexist with guild hunts. |
| [Nexora 1.4.0](https://github.com/iruixos/Nexora/releases) | Registered gates reserve space in their own world. |
| WorldGuard 7.0.22 with WorldEdit 7.4.7-beta-01 | Guild construction respects region boundaries and global construction restrictions. |
| [LWC Paper 2.5.0](https://modrinth.com/plugin/lwc/version/6noAFWEl) on SQLite | Locks protect their coordinates even when the block is gone. Guild withdrawals check both halves of a double chest. |

When replacing SimpleDeathChest, recover outstanding graves using that plugin and disable it before enabling the VanillaPlusSuite death chest module. The new module starts with new deaths.

CoreProtect supplies **optional** historical evidence during new wilderness surveys. The API 13 adapter recognises 24.1 on SQLite, DuckDB and MySQL, and the tested local build `25.0+local.060d4da.mc26.4.1` on SQLite and DuckDB. The 26.4.1 server checks used the latter. MySQL was not exercised in this release. Other builds and database engines need separate validation. If the lookup is unavailable or still running when a survey finishes, current protections and terrain decide the site. Hall upkeep, chest recovery and cleanup use current conditions. Back up the full database separately before changing CoreProtect versions.

If you use LWC, check a private lock and a donation chest on the staging server with a non-operator account. A hunter may be able to look inside without permission to withdraw. If the lock service is unavailable, guild edits and withdrawals can be deferred. Review the integration log before granting access.

## Equipment loot recovery

Install the plugin with your existing `plugins/MarkAndMantle/equipment-loot.yml` and restart Paper. Each time the plugin successfully parses and validates this file, it keeps a copy beside it as `equipment-loot.last-good.yml`.

If the live file contains malformed YAML or an invalid reward definition, the plugin validates the saved copy and uses it for all equipment rewards. If that copy is missing or invalid, it uses the catalogue bundled in the JAR. The live file stays available for editing. The console reports the error and the active fallback. Operators receive a chat warning on join, at startup if already online, and every ten minutes while recovery is active.

Correct the reported setting in `equipment-loot.yml` and restart Paper. Successful validation activates your settings, refreshes the saved copy and clears the warnings. Mark & Mantle applies this recovery to the equipment loot catalogue. Guild records, transaction journals and other configuration files retain their existing validation.

## Verification and rollback

Verify the downloaded files against the matching release checksums before installation. With all listed files together, run `sha256sum -c SHA256SUMS`. A local source build can also be checked with [the release verifier](tools/README.md).

To roll back after the new server has written data, stop it. Restore the previous Paper version, plugin versions, worlds, players, plugin data and databases from the same stopped backup. Verify one hall, a previously completed hunt and an active hunt before reopening the server.
