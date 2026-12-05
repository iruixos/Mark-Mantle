# Install Mark & Mantle 1.0.2

Use Paper 26.3 build 270 with Java 25. Place the plugin data on a POSIX filesystem that supports hard links, atomic file replacement and directory syncing. The Windows JDK cannot flush the guild data directories on native Windows storage. Players can join with a vanilla client. The standalone plugin is sufficient for a new server.

1. Stop Paper. If upgrading, make one backup of worlds, player data, plugin folders and protection databases. Include hall undo records, pending reward deliveries and any companion grave store.
2. Move the previous MarkAndMantle JAR out of the server’s `plugins/` directory. Copy `MarkAndMantle-1.0.2.jar` into it. In the distribution ZIP, this file is under `plugins/`. Keep the existing `plugins/MarkAndMantle/` folder.
3. If you use compatible companion plugins, check the versions in the table below. Use a single JAR for each plugin name.
4. Start Paper and confirm MarkAndMantle enabled. Check the integration status in the startup log. The tested CoreProtect 24.1-dev+af78ea0 build (API 13) can keep its DuckDB or SQLite database. RC21 staging also used WorldGuard 7.0.21 with WorldEdit 7.4.6, LWC Paper 2.5.0, WayBridge 1.0.11 and Nexora 1.3.4.
5. On a new server, stand at the proposed front steps of your first hall. Run `/mam guildhall preview stonewatch south`, inspect the outline, step outside it and run `/mam guildhall create stonewatch` within two minutes. On an upgrade, visit an existing hall. Use an ordinary player account to open a lectern and the receptionist. [Getting Started (PDF)](docs/Mark-and-Mantle-Getting-Started.pdf) · [Floor plans (PDF)](docs/guild-hall-floor-plans.pdf)

## Upgrading from RC27

Replace the plugin JAR during a normal server restart. Keep the guild data folder and your equipment catalogue. An installation already running RC27 carries its single-target and pack weights forward.

## Upgrading from RC26

On first start, the plugin updates the old stock single-target A-rank weights in `equipment-loot.yml` from 30% Uncommon, 60% Rare and 10% Epic to 15%, 70% and 15%. If you customised those weights, it keeps your split. To rebalance your server, edit `ranks.A` while Paper is stopped. Pack contracts read their own table under `multi-target-ranks.A`.

The guild rolls equipment when it credits the final target defeat. Hunters can collect previously rolled rewards as usual.

## Upgrading from RC25

Stop Paper, replace the MarkAndMantle JAR and restart. Keep the existing CoreProtect configuration and database. A fresh A- or S-rank acceptance will use the revised placement-history check. A history rejection includes a recorded block coordinate for inspection.

## Upgrading from RC23 or RC24

Replace the plugin JAR while Paper is stopped, then restart with the existing configuration and guild data. Accept a fresh A- or S-rank contract to use the revised search. The optional structure debug log records the final centre and a successful placement as `PLACED`. [Structure settings](src/main/resources/config.yml)

## Equipment loot recovery

Install the plugin with your existing `plugins/MarkAndMantle/equipment-loot.yml` and restart Paper. Each time the plugin successfully parses and validates this file, it keeps a copy beside it as `equipment-loot.last-good.yml`.

If the live file contains malformed YAML or an invalid reward definition, the plugin validates the saved copy and uses it for all equipment rewards. If that copy is missing or invalid, it uses the catalogue bundled in the JAR. The live file stays available for editing. The console reports the error and the active fallback. Operators receive a chat warning on join, at startup if already online, and every ten minutes while recovery is active.

Correct the reported setting in `equipment-loot.yml` and restart Paper. Successful validation activates your settings, refreshes the saved copy and clears the warnings. Mark & Mantle applies this recovery to the equipment loot catalogue. Guild records, transaction journals and other configuration files retain their existing validation.

## Upgrading from RC22

Replace the JAR and restart Paper. RC23 uses the existing configuration and saved hunts. The next A- or S-rank structure search uses the updated badlands terrain rules.

## Upgrading from RC21

Replace the JAR and restart Paper. On the first startup with each profile enabled, Mark & Mantle updates matching stock A-rank combat settings and backs up each changed RC21 catalogue as `contracts-<profile>.yml.pre-rc22.bak`. Explicit custom gear and stat values carry forward. Already-issued hunts finish with their original combat settings. Accept a fresh A-rank contract to try the new balance.

## Upgrading from RC20

Install the stable JAR with Paper stopped. Keep the guild registry, player data, terrain journals and reward receipts together. The plugin reports the registry file and field if it finds unreadable guild state. Restore the affected data from a consistent backup before restarting.

## Upgrading from RC19

Replace the MarkAndMantle JAR and restart Paper with the existing configuration and hall records. If a fixture update is deferred, the warning identifies the hall, its anchor and the inclusive range of blocks checked. WayBridge 1.0.11 supports the optional sign coordinate lookup.

## Upgrading from RC18

Replace the MarkAndMantle JAR, keep the existing guild and world data and restart on Paper 26.3 build 270 with Java 25. Active, completed and retired bounty map IDs carry forward. Install only one JAR per plugin.

## Upgrading from RC16

Replace the JAR and restart Paper. Mark & Mantle creates `plugins/MarkAndMantle/guild-trader.yml`. Each registered guild hall receives a stationary Guild Trader when its chunks load. The trader can use a nearby tile in the same area of a remodeled hall. If the whole area is obstructed, the trader appears when a suitable spot opens. [Trader locations](README.md#place-a-guild-hall) · [Configure trader wares](README.md#configure-trader-wares)

If you already have a trader config, Paper keeps using it. To adopt the 36 default offers, copy the bundled file to `plugins/MarkAndMantle/guild-trader.yml` before restarting. [Default trader config](src/main/resources/guild-trader.yml)

The hall visual update also works when replacing an earlier RC17 JAR. Existing receptionists pick up their layout’s librarian clothing as they load. Willowmere’s receptionist turns a quarter turn counterclockwise. Visit the hall after restarting to load both sides of the entrance and its interior. The plugin installs crests at clear mounts with matching supports and patterns the original plain decorative standards. Customized banners keep their designs. Halls previously deferred by CoreProtect retry automatically as their chunks load.

## Upgrading from RC15 or RC14

Replace the plugin JAR and restart Paper with your existing MarkAndMantle data directory. RC16 starts recording contract lockouts as hunts finish. Existing hunts and outstanding rewards carry over. Earlier turn-ins count toward progression as before.

## Upgrading from RC13

Replace the JAR and restart Paper with both existing recycling files in place. The plugin imports your customized rates, empty reward mappings, reputation tables and roll mode into **`plugins/MarkAndMantle/recycling-rates.yml`**. It saves the original files under `plugins/MarkAndMantle/migrations/recycling/` with a `.bak` extension and retires the old `recycling-bonuses.yml`. Subsequent starts use the merged file. Edit it and restart Paper to apply further changes.

The former `gear.per-enchantment` and `gear.max-enchantments` are now `enchantments.distinct.payout` and `enchantments.distinct.cap`. The former `bonuses.per-enchantment-level` and `bonuses.max-enchantment-levels` are now `enchantments.total-levels.payout` and `enchantments.total-levels.cap`. The extra for epic netherite gear is under `gear.epic-netherite`. [Worked pricing example](README.md#set-recycling-payouts) · [Full default file](src/main/resources/recycling-rates.yml)

Existing deposits use the current rates on their next quote. Confirmed and partially collected payouts keep their saved items, owner and original claim deadline. Keep the plugin’s `recycling/` directory in your normal backups.

## Upgrading from RC12

Leave your existing `recycling-rates.yml` in place. The plugin imports its prices and fills in the newer material, distinct-enchantment and surprise-drop settings with their defaults. To run your RC12 economy exactly, set `gear.materials` and `enchantments.distinct.payout` to `{}` and `bonus-loot.enabled` to `false`. Gear marked through RC12 retains its recorded enchantment levels.

## Upgrading from RC11

On first start the plugin creates the complete `recycling-rates.yml`. Restart Paper after customizing its payments or bonus tables. [Operator example](README.md#configure-surprise-recycling-drops)

## Upgrading from RC10

Replace the JAR during a normal server restart. Existing bounty mobs already carry the hunt ID used to recognize their allies. When a loaded mob is targeting a teammate, it finds a nearby eligible hunter or drops the target. Ongoing hunts can continue with their current progress.

## Upgrading the bounty lecterns

To upgrade from RC9, replace the JAR and restart Paper with your existing plugin data folder. At an existing hall, right-click the white D-rank lectern and open one of its contract names. **Back to ledger** returns to the list. With the stock rotation, the red S-rank lectern opens its single brief directly for an eligible hunter. Hunters returning to the issuing lectern see their search, active bounty or reward.

## Upgrading guild milestones

When upgrading from RC8, stop Paper, replace the plugin JAR and keep the existing data folder, including your edited `guild-progression.yml`. Restart Paper and open **Milestones and rewards** at the receptionist to see your configured item stacks and enchantments. The chest menus use the same saved claims, selected titles and pending deliveries.

The old 1,000-reputation reward now appears as **Guild Laureate**. It keeps the original `legendary` claim ID and its netherite ingot. Hunters who claimed it keep their credit. Previously unlocked Legendary Hunter titles can still be worn. The new **Legendary Hunter** finale has a separate claim at 40,000 reputation and earned S rank. An already reserved delivery retains its original items and XP, including an RC7 Champion sword.

On the first startup after an upgrade from RC7 or earlier, the plugin extends recognizable stock sections of `guild-progression.yml`. It retains custom entries, customized reward lists, previously removed stock entries and unrelated settings. Completely custom or empty reward tracks keep their existing contents. The plugin records the upgrade in `milestone-track-version` after validating the new configuration. Keep that key and the milestone IDs when editing the file. Back up the progression settings, `guild-progress/`, `reward-deliveries/` and player data together.

Each milestone accepts item strings such as `DIAMOND_SWORD 1 sharpness=2 unbreaking=1` or `EMERALD 3`. Enchantment levels, allowed equipment and incompatible combinations are validated at startup. A title can reference a milestone by ID to use the same reputation and earned-rank requirements. When removing a milestone, remove or retarget its linked title. To withhold the template while keeping Forgekeeper and its title, change `milestones.forgekeeper.items`. [Stock track and rewards](README.md#guild-milestones)

## Upgrading the recycling stations

Visit Tideglass after restarting. RC7 moves its marked chest, button and status sign from the lectern wall to the spruce post on the adjacent front wall. The station keeps each hunter’s deposits, the remaining payout and its original owner and deadline. A hunter can finish using the old chest before it moves. RC7 also installs the station in new halls and handles earlier RC5 floor stations.

The blackstone button mounts directly above the chest. A waxed sign beside it displays **Gear Recycle** and **Ready**. After confirmation it shows **Claim Payout** and the hunter’s name. Ten minutes later the name changes to **Free to Public**. The sign resets when the last stack is collected.

If the hall has custom furniture, the installer checks three wall sites in the order below. All three Tideglass sites are on the same front wall. An intact old station continues serving while those sites are obstructed. The server logs the affected hall once and retries as the area is loaded. Positions are measured from the hall’s front centre, in blocks **right, inward** as you face the interior. Leave a clear approach, a full floor block and two adjacent wall faces for the button and sign. The installer also checks registered region and lock protections.

| Hall | First choice | Second | Third |
| --- | --- | --- | --- |
| Stonewatch | −5, 16 · rear | 5, 16 · rear | 9, 5 · right |
| Red Mesa Lodge | −4, 4 · front | 4, 4 · front | −12, 6 · left |
| Frostline Hall | 6, 7 · right | −5, 13 · rear | 5, 13 · rear |
| Tideglass Hall | −5, 5 · front spruce post | −3, 5 · front | 5, 5 · front |
| Sunspire Hall | −11, 9 · left | 11, 11 · right | −3, 3 · front |
| Willowmere Hall | −9, 11 · left | 9, 11 · right | −3, 22 · rear |

Include the entire `plugins/MarkAndMantle/recycling/` directory in the same backup as player data, worlds, guild state and `reward-deliveries/`. It contains the server's gear issue key, selected station positions and permanent exchange receipts. Restore those stores from the same backup. Local exchange records and player data hold the contents shown in the chest. Ordinary hoppers and copper golems cannot collect them. If a world editor puts unrelated items into the physical container, a builder in hall maintenance can empty it through the normal chest interface.

Collect an outstanding payout before removing its hall. The owner can collect immediately, and other hunters can collect after ten minutes. Unconfirmed deposits travel with their player. `/mam guild recycling return` also works when a hall is busy or gone.

## Upgrading from RC3

Replace the JAR and restart with the existing plugin data. Two iron golems take up guard duty as each registered hall loads. Tideglass has one post at the front steps and one at the rear wharf. The other layouts have two front posts. Roof lanterns are part of new construction on both fresh and upgraded servers. Previously placed roofs retain their blocks, including lanterns the operator added or removed.

Active bounty maps pick up the bright red circle on restart. For a missing reward chest, use `/mam bounty rewardchest <player>` from an administrator account or the console while the hunter is online. The location appears in chat for both the hunter and the administrator.

## Upgrading from RC2

Replace the plugin JAR and restart with your existing configuration and CoreProtect database. A hall blocked by CoreProtect in RC2 can be previewed again at the same coordinates. The plugin checks the current terrain, occupants, regions, locks and registered structures when you issue create. Previous placements and queue activity do not affect either command.

## Upgrading from RC1

Keep the empty `.encounters-*`, `.ravine-captain-*` and `.balance-*` files in place for the upgrade. Mark & Mantle uses them to recognize updates already applied to your contracts. It saves that history in `plugins/MarkAndMantle/migrations/catalogues.yml` and removes the old empty files automatically. Include the migration record in future backups.

The upgrade removes the development banner and its old `development-hud.diagnostics` setting. Detailed structure messages default to off. If your RC1 config already contains `true`, set `bounties.structures.debug.console` and `bounties.structures.debug.operators` to `false` before starting the server to turn those messages off.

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
