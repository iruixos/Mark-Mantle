# Guild halls in 1.2

[Floor plans](#floor-plans) · [Lighting](#lighting) · [Existing worlds](#existing-worlds) · [Obstructions](#what-can-block-an-upgrade) · [Move a hall](#move-a-hall) · [Recovery](#recovery)

**Back up the worlds and plugin data before starting Paper.** Stonewatch, Tideglass and Red Mesa Lodge halls still on their original layouts expand automatically in their current locations. Halls that already expanded on 1.2.0 receive only the [repairs described below](#repairs-to-expanded-halls). A hill in the way of a balcony or a seam of ore under the new cistern can be cut away. Test the upgrade on a copy of the server first.

## Floor plans

One square is one block. The entrance is at the bottom of each drawing. Heights are relative to its floor. The facing in `/mam guildhall list` points **out** of the front door. D, C, B, A and S mark the five boards. R marks reception, T the trader and G the usual recycling station. The plans show the room layout. Small fittings and light positions can differ in game.

| Layout | Width × depth | Lowest to highest | Walkable levels |
| --- | --- | --- | --- |
| Stonewatch (`stonewatch`) | 25 × 25 | −1 to +19 | 0, +5, +10 |
| Tideglass (`tideglass`) | 37 × 30 | −4 to +28 | 0, +6, +18 |
| Red Mesa Lodge (`red-mesa`) | 29 × 26 | −6 to +17 | −5, 0, +5, +10 |

These spans include the roof, banners, crane and piers. Allow space for the entrance steps and for grading under foundations. Hall ID, profile, entrance, facing, desks and boards stay in place when an existing building expands.

### Stonewatch

[Great hall](halls/Stonewatch-great-hall.png) · [Gallery and balcony](halls/Stonewatch-gallery.png) · [Map loft](halls/Stonewatch-map-loft.png)

The first stair rises to a fenced gallery overlooking the great hall. Turn past the cartography table to reach the library carpet. Browse the library, find three bunks or step outside onto the sheltered balcony. A second stair climbs to the map loft. Allow five blocks in front of the original entrance and six more above the old roof.

### Tideglass

[Exchange and quay](halls/Tideglass-exchange-quay.png) · [Signal deck](halls/Tideglass-signal-deck.png) · [Watch gallery](halls/Tideglass-watch-gallery.png)

The ground-floor exchange opens onto the workshop quay, crane and two moorings. On the signal deck, the three-block opening between the two seats leads towards the trader. Follow twelve turning steps up to the lighthouse lantern. The footprint is asymmetric. Looking **in**, leave 19 blocks on the left and 17 on the right of the entrance centre, with 28 blocks behind the door. Place the original exchange on dry ground. The new pier supports can stand in open water and the spaces between them stay wet.

### Red Mesa Lodge

[Cistern](halls/Red-Mesa-Lodge-cistern-cellar.png) · [Reception](halls/Red-Mesa-Lodge-lodge-reception.png) · [Terrace and suites](halls/Red-Mesa-Lodge-roof-terrace.png) · [Bell loft](halls/Red-Mesa-Lodge-bell-loft.png)

The cistern stairs lead down to a pool with a solid liner six blocks below the entry floor. Upstairs, the Dawn and Sunset suites add four beds beside the outdoor dining terrace. The ground-floor rooms keep their four beds. Climb the ladder for the bell loft.

## Lighting

All six stock layouts use permanent lights. The nighttime test uses only block light. Across four facings, the lowest reading was **8** at a potential two-block-tall monster spawn position within the buildings, including roofs. On level ground through three blocks outside the footprint the lowest reading was **2**. Terrain, custom roofs and changes to lights can alter these readings. Existing Frostline, Sunspire and Willowmere halls keep their structures and receive lights on eligible stock mounts as their chunks load.

After an interrupted save, a lamp can be present while its light reading is too low. When a marked stock lantern or wall torch loads, version 1.2.1 checks its block light and asks Paper to refresh a dim source. This leaves the block and any customised mounts alone.

With `hall-protection.enabled: true` (the default), ambient enemy spawns are blocked throughout the hall and **eight blocks past its edges**, including the approaches, banks and water. The area reaches eight blocks above the roof and at least eight below the lowest room, covering the foundations. The extra perimeter adds no building restrictions. The check covers natural and chunk-generation spawns, patrols, village invasions, jockeys and reinforcements. Disabling hall protection also turns off this check.

Animals, spawners, spawn eggs, raids, commands and custom encounters keep their normal behaviour. This does not remove existing mobs or stop a creature from walking or flying in. Check the local terrain at night, especially if you use custom spawning plugins, add annexes or move the lights.

## Existing worlds

1. With the server stopped, take a [matched backup](../INSTALL.md#updating-an-existing-server). Rehearse on a copy, including every world with a hall.
2. Start Paper. Halls upgrade one at a time when their worlds are available. Run `/mam guildhall list` to find the ID, layout, profile, position and facing. The list distinguishes queued and active work, automatic retries and conflicts that need attention. Check the console for details.
3. A player or another entity occupying a changed block delays work. Move clear and the plugin retries. A world limit, protected site, missing record, custom block or container can prevent the upgrade. Inspect the reported position and the original backup. After making the site safe, use `/mam guildhall upgrade <id>`. Repeating it on a finished hall leaves the building alone.
4. Inspect all levels, both guard posts and the area around each hall before letting players back in. Open a rank lectern and select an offer.

**Unresponsive lecterns on 1.2.0** · If the expansion has finished and the book is visible but right-clicking does nothing, a full Paper restart restores the lectern registrations. Version 1.2.1 fixes the registration during expansion and recovery. Keep the books and hall in place. If a hall is still suspended, resolve its pending operation first.

Excavation follows the construction drawing. The plugin records the blocks it changes, including air, terrain and permitted water. The normal cut and fill limit applies to grading a new site. Purpose-built foundations, rooms and clearances have their own depths. Dirt, stone, natural vegetation, ore and other allowed terrain materials can be indistinguishable from landscaping made of the same blocks. Move anything valuable first. Lava, persistent leaves and unexpected block entities can stop work. CoreProtect history is used separately for wilderness searches.

### Repairs to expanded halls

Version 1.2.1 automatically checks a small set of positions in halls built or expanded on 1.2.0. Existing rooms and terrain outside these repairs stay in place. New builds and first-time expansions include the corrections from the start.

| Layout | Positions checked for changes | What to look for |
| --- | ---: | --- |
| Stonewatch | 23 | A clear turn from the first stair to the library carpet, five missing railing sections, joined corners, two timber supports and eight exterior trapdoors. |
| Tideglass | 13 | Three clear spaces between two facing seats by the trader and eight exterior trapdoors. The barrel and cartography table stay put. |
| Red Mesa Lodge and the three original halls | 0 | No changes to the floor plan. |

The repair accepts a fitting that already matches the new plan, including a seat that you have already removed from a walkway. A solid fitting can be replaced only when it matches both the old design and the saved installation record. A new post or support needs an empty space. The repair keeps each trapdoor’s open and powered states.

**If a repair pauses**, read [the obstruction report](#read-an-obstruction-report) for the exact world coordinates. A block that would count as ordinary terrain during construction can be a player edit inside a completed hall. Dirt and stone in a repair position both stop the repair. `SOLID SUPPORT` means a railing needs a floor or a trapdoor needs a solid face behind it. The report gives the support position and the fitting it serves. Restore an appropriate support or move the obstruction, then run `/mam guildhall upgrade <id>`. Back up any custom work first.

## What can block an upgrade?

For example, Stonewatch needs a lantern above the new roof. An armour stand occupying that space delays work. A chest there pauses the expansion for review. A dirt bank there is recorded and cleared. A chest beside the work, outside any changed block, can stay where it is unless a lock or claim protects the site.

| What the survey finds | What happens |
| --- | --- |
| During the original expansion, air, a matching part of the old hall, or allowed terrain in a required space | Build the new room or clear the passage. A cell already matching the design is left alone. |
| A player, pet, dropped item, armour stand, mob or other entity with a hitbox crossing a changed cell | Wait and retry after 5 seconds, then 10, 20, 40 and at most 60 seconds between attempts at 20 ticks per second. The plugin withdraws its own guards. |
| A temporary light block in the way | Wait for the light to clear and retry. |
| An unexpected block entity, even an empty container, or a new wall of planks, glass, bricks or logs | Pause. Inspect the coordinates, move or protect the build, then retry or relocate the hall. |
| Lava, waterlogged blocks, persistent leaves or water outside the quay exception | Pause and review the site. A solid Tideglass support at or below floor level can displace ordinary water. |
| A claim, lock, protected death chest, registered portal or warp inside the checked volume | Defer while the protection applies. The site's protection checks cover the expanded bounds, including spaces between individual edits. |
| An overlapping guild structure, an invalid height, a world border or a missing required terrain record | Do not build. Resolve the conflict, restore the matching record or choose another location. |

During the original expansion, the allowed ground includes grass blocks, dirt, coarse and rooted dirt, podzol, mycelium, moss, mud, clay, sand, red sand, gravel, both sandstones, snow, ice, packed and blue ice, stone, granite, diorite, andesite, tuff, dripstone blocks and deepslate. It also includes uncoloured, white, orange, yellow, brown, red and light grey terracotta, and the regular and deepslate variants of coal, copper, iron, gold, redstone, lapis, emerald and diamond ores. Non-persistent leaves, saplings, flowers, grasses, ferns and dead bushes can be cleared. The material check cannot distinguish logs in a tree from identical logs in a house, so both are kept unless they are part of the recorded or stock hall.

### Read an obstruction report

Operators can inspect the last expansion or repair survey in game or in the server console. Each page holds six entries. Players can click **Previous**, **Next** and **Rescan**. For a hall with ID `harbor`, use the following commands.

```text
/mam guildhall obstructions harbor
/mam guildhall obstructions harbor 2
/mam guildhall obstructions harbor scan
```

The full tab-separated report is in `plugins/MarkAndMantle/hall-blocks/harbor.obstructions.txt`. It identifies the hall, layout, world name and UUID, survey time, exact **world X, Y, Z**, material found, planned material, reason, whether it is temporary and the current block state. A block entity’s inventory and text stay private. For an entity, the coordinates identify one changed block its hitbox intersects. Entries needing review come first.

For example, `CHEST at (43, 0, 50) → STONE_BRICKS` means the new design needs space occupied by a chest. Check the world and coordinates and move the contents safely before deciding whether to move the chest or the hall. `AIR` in the plan means the space needs to be clear. A change during construction can require the original recorded state to be restored before work resumes.

**Scan** refreshes the snapshot without starting construction. A clear scan retires the report. Existing automatic retries are independent. For a paused upgrade use `/mam guildhall upgrade harbor` when ready. It checks the site again. A successful upgrade or removal clears the report. World limits, overlapping structures, protected areas and missing records can stop a survey before it can inspect individual blocks. In that case, use the reason in `/mam guildhall list` and the server log.

## Move a hall

The commands below move an example hall with ID `harbor`, layout `tideglass` and profile `coast`. Substitute the values from `/mam guildhall list`. You need `markandmantle.admin`. Use an in-game player for preview and creation.

1. **Finish active hunts**, empty storage, collect recycling payouts and move everyone off the site. Removal cancels unfinished hunts for that hall. Hunters can still collect completed rewards using `/mam bounty claim`.
2. Run `/mam guildhall remove harbor`. Wait for the report of reverted and skipped blocks. Check the original site. Matching hall blocks return to their earliest recorded terrain, including ground displaced by the expansion. The plugin leaves changed blocks and stocked containers behind. It retires the guild’s own rank books from the lecterns. A replacement book stays on its lectern. Check for unsupported decorations and exposed storage.
3. At a different site, stand at the new entrance and run `/mam guildhall preview harbor east --layout tideglass --profile coast`. Inspect the outline, walkway and foundation. Choose a different facing if needed.
4. Move outside the outline and run `/mam guildhall create harbor` within two minutes. Confirm the new location with `/mam guildhall list`.

## Recovery

Keep `plugins/MarkAndMantle/guild-state.yml` together with the `hall-blocks/` folder. Keep the original backups. The active `<id>.dat.gz` records the original terrain and each subsequent set of changes. Different previous backups receive numbered suffixes.

- The first read of an unversioned registry containing expandable halls saves `guild-state.yml.pre-1.2.0.bak`. Before extending a saved original terrain record, the plugin keeps `hall-blocks/<id>.dat.gz.pre-1.2.0.bak`.
- With existing 1.2.0 Stonewatch or Tideglass halls awaiting repair, the plugin saves `guild-state.yml.pre-1.2.1.bak`. Before changing each affected terrain record, it keeps `hall-blocks/<id>.dat.gz.pre-1.2.1.bak`. An interrupted 1.2.0 expansion with its original drawing already recorded finishes that drawing first, then schedules the smaller repair.

If construction stops partway through, keep the `.pending` file and restart with the same version. The plugin checks both the recorded source and the intended result before resuming. Resolve any reported conflict before retrying. If you prefer to relocate, the removal command can also restore a suspended expansion. A very old hall explicitly saved without original terrain can only use template matching for its original building. No plugin can reconstruct unrecorded terrain.

For a missing required record, mismatched registry or corrupt journal, stop Paper and restore a consistent backup. To roll back to an older plugin, restore the worlds, plugin versions and data from the same point in time. Replacing the JAR alone leaves incompatible terrain records behind.
