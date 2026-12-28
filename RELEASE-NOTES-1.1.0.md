# Mark & Mantle 1.1.0

![Mark & Mantle 1.1.0 Release](https://raw.githubusercontent.com/iruixos/Mark-Mantle/04f0aaf3590bedf1dad1b067adb5a56799097bbc/assets/releases/mark-mantle-1.1.0.png)

Hunt solo or with friends across six guild halls and 348 contracts. This main-branch update brings the guild to **Minecraft Java Edition 26.4.1**, tested on **Paper 26.4.1 build 88 beta** with **Java 25**. Vanilla clients can join.

## Before upgrading from 1.0.2

- Stop the server and back up worlds, player data, plugin folders and protection databases together. Include the recycling issuer key, reward receipts and hall restoration records. Keep the previous server and plugin JARs for rollback.
- **Move custom permission grants and denials** from `bountyguild.use`, `bountyguild.admin` and `bountyguild.hall.bypass` to `markandmantle.use`, `markandmantle.admin` and `markandmantle.hall.bypass`. Preserve group and world restrictions. Without a new denial, guild use defaults to everyone. Leave existing world and item identifiers untouched.
- Install one `MarkAndMantle-1.1.0.jar` in `plugins/` on a POSIX server filesystem with hard links, atomic replacement and directory syncing. Keep `plugins/MarkAndMantle/`. Restart Paper and check the integration log. Folia and native Windows server storage are unsupported.

## What changed

- The Guild Trader supports mixed emerald and diamond prices, two-way exchange, reviewed shop imports and `/mam trader reload`. Browser editing is optional and starts disabled. A delayed reload cannot replace newer offers.
- Reward receipts, progression and guild saves use an ordered writer. Inventory and XP stay tied to the player’s saved receipt. Repeated claims and interrupted writes can resume without granting a second payout.
- Party lookups use an index. Hunt updates follow online participants, including a guest whose leader is offline. Attack warnings share a scheduler task, and delayed attacks recheck the encounter before acting.
- Hall construction and restoration run in smaller steps. Sunspire daylight detectors now restore when their light level changes. Edited signs and occupied blocks stay protected. A queued hall removal blocks new recycling sales and preserves pending payouts.
- Wilderness surveys retain up to 64 distinct site hints across restarts and repeat their safety checks. Cache recovery skips unrelated block entities. The placement-history adapter recognises the tested local CoreProtect 25.0 build on SQLite and DuckDB.
- Migration backups keep distinct files. The plugin checks contract lists, progression and reward records for invalid entries before using them. Use a UUID for an offline hunter whose name is absent from the server cache.

## Checks

On isolated Paper servers, all 50 archived builds carried a paid bounty and a pending reward into 1.1.0. Each pending reward paid once. Inventory, XP and journal history matched after restarting again. The six hall designs restored their terrain in all four orientations. Separate recovery checks interrupted both creation and removal.

A seeded comparison against 1.0.4-dev.3 covered all 348 contracts and produced the same equipment, titles, lore and enchantments. Gameplay checks used server-side players. Review your own permissions, protection rules and shop prices on a staging copy before reopening your server.

[Installation and rollback](https://github.com/iruixos/Mark-Mantle/blob/main/INSTALL.md) · [Trader guide](https://github.com/iruixos/Mark-Mantle/blob/main/docs/TRADER_EDITOR.md)
