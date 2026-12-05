# Install Mark & Mantle 1.0.1

Use Paper 26.3 build 270 with Java 25. Place the plugin data on a POSIX filesystem that supports hard links, atomic file replacement and directory syncing. The Windows JDK cannot flush the guild data directories on native Windows storage. Players can join with a vanilla client. The standalone plugin is sufficient for a new server.

1. Stop Paper. If upgrading, make one backup of worlds, player data, plugin folders and protection databases. Include hall undo records, pending reward deliveries and any companion grave store.
2. Move the previous MarkAndMantle JAR out of the server’s `plugins/` directory. Copy `MarkAndMantle-1.0.1.jar` into it. In the distribution ZIP, this file is under `plugins/`. Keep the existing `plugins/MarkAndMantle/` folder.
3. If you use compatible companion plugins, check the versions in the table below. Use a single JAR for each plugin name.
4. Start Paper and confirm MarkAndMantle enabled. Check the integration status in the startup log. The tested CoreProtect 24.1-dev+af78ea0 build (API 13) can keep its DuckDB or SQLite database. RC21 staging also used WorldGuard 7.0.21 with WorldEdit 7.4.6, LWC Paper 2.5.0, WayBridge 1.0.11 and Nexora 1.3.4.
5. On a new server, stand at the proposed front steps of your first hall. Run `/mam guildhall preview stonewatch south`, inspect the outline, step outside it and run `/mam guildhall create stonewatch` within two minutes. On an upgrade, visit an existing hall. Use an ordinary player account to open a lectern and the receptionist. [Getting Started (PDF)](docs/Mark-and-Mantle-Getting-Started.pdf) · [Floor plans (PDF)](docs/guild-hall-floor-plans.pdf)

## Optional companions in the distribution

The `companions/` directory holds compatibility builds for servers that already run these plugins. Each one uses its original plugin name and data folder. Choose the build that matches your installed version. A release of your companion with the same changes already integrated can be used in its place.

| Plugin line | What the compatibility build does |
| --- | --- |
| WayBridge 1.0.9 | Supplies an indexed lookup for registered signs and respects protected coordinates during sign changes. |
| VanillaPlusSuite 1.5.8 | Places private copper death chests and Welcome Book lights outside guild sites. Guild editors also respect private death chest sites. |
| Reapwright 2.2.0 or 2.3.0-dev.1 | Respects guild structures when harvesting or granting mining bonuses. Select **one** Reapwright from the two builds. |
| Duskweaver 1.4.5 | Preserves marked Nightmare entities during transformations and corrects strict-majority sleep voting. |

When replacing SimpleDeathChest, recover outstanding graves using the previous plugin and disable it before enabling the VanillaPlusSuite death chest module. The new module starts with new deaths.

## Verification and rollback

From the directory containing the downloaded JAR, ZIP and `SHA256SUMS`, run `sha256sum -c SHA256SUMS`. The extracted ZIP has a second `SHA256SUMS` for its contents.

CoreProtect supplies historical placement information during new wilderness bounty site searches. Hall upgrades, reward chests and restoration can run while CoreProtect is busy or offline. Use `/mam bounty structures` to inspect current terrain, occupancy or protection issues affecting restoration.

To roll back after the server has written data, stop it, restore the previous plugin versions and restore their matching world, player and plugin backup together.
