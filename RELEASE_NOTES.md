# Mark & Mantle 1.2.3

[Release notes](RELEASE-NOTES-1.2.3.md) · [Installation](INSTALL.md#updating-an-existing-server)

Guild permissions, hidden player visibility, protected sites and validation of stored items and trader imports.

# Mark & Mantle 1.2.2

[Release notes](RELEASE-NOTES-1.2.2.md) · [Stonewatch floor plans](docs/GUILD_HALLS.md#stonewatch) · [Installation](INSTALL.md#updating-an-existing-server)

Stonewatch’s five bounty desks now span three floors. Look for D and C near the trader, B at the library landing, A by the front window and S in the map loft. Expanded halls move their books in place, leaving exterior changes and existing terrain records intact.

# Mark & Mantle 1.2.1

[Release notes](RELEASE-NOTES-1.2.1.md) · [Installation](INSTALL.md#updating-an-existing-server)

Bounty lecterns now work as soon as Stonewatch, Tideglass and Red Mesa Lodge finish expanding, including after a resumed upgrade. Existing Stonewatch and Tideglass halls receive [targeted repairs](docs/GUILD_HALLS.md#repairs-to-expanded-halls) to the upstairs paths, gallery railings and exterior trapdoors. Loading a hall also checks marked lanterns and wall torches for stale light readings after an interrupted save.

# Mark & Mantle 1.2.0

[Release notes](RELEASE-NOTES-1.2.0.md) · [Floor plans and relocation](docs/GUILD_HALLS.md)

Stonewatch, Tideglass and Red Mesa Lodge expand in place on startup. The three halls gain new levels, permanent lights and outdoor spaces. All six layouts receive protection against ambient hostile spawns around their approaches. Back up the worlds and plugin data before the first start.

# Mark & Mantle 1.1.3

[Release notes](RELEASE-NOTES-1.1.3.md) · [Bounty rewards and gear chances](docs/BOUNTY_REWARDS.md)

Every bounty now shows guaranteed gear, bonus chances, rarities and materials before acceptance. A and S bounties pay more at turn-in. Existing servers receive backups and a one-time update for stock payout lists.

Bounty Frostbites inflict Freezing on damaging Ice Ball hits. Watchtower packs spread out and engage visible hunters at the configured range. Towers show different damage after each hunt. Guild Guards walk home after combat and occasionally greet passersby.

# Mark & Mantle 1.1.2

[Release notes](RELEASE-NOTES-1.1.2.md) · [Bounty roster and damage tables](docs/BOUNTY_BALANCE.md)

Tougher A and S bounties, six new enemy types, clearer attack warnings and a one-time update for unchanged contract defaults. Existing hunts retain their issued combat settings.

# Mark & Mantle 1.1.1

[Signed release](RELEASE-NOTES-1.1.1.md) with the same gameplay and settings as 1.1.0.

# Mark & Mantle 1.1.0

[Read the 1.1.0 release notes](RELEASE-NOTES-1.1.0.md) for Paper 26.4.1, the Guild Trader editor, reward and hall recovery changes, and [permission migration](INSTALL.md#permissions).

# Mark & Mantle 1.0.2

Fixed extra Guild Guard iron golems at guild halls. Mark & Mantle now reconciles its hall-tagged guards with the two guard posts as the area loads. Only golems carrying the plugin’s Guild Guard tag are eligible for cleanup. Golems in unloaded chunks are checked when those chunks load.

To upgrade from 1.0.1, stop Paper, replace the old plugin JAR with `MarkAndMantle-1.0.2.jar`, and restart using the existing plugin data. Visit affected halls to load their chunks.

# Mark & Mantle 1.0.1

Fixed duplicate Guild Traders at hall trading posts, first reported in Red Mesa Lodge. During the normal two-second hall check, the plugin removes extra wandering traders carrying that hall’s Guild Trader tag from the post and its fallback tiles. A healthy registered trader stays in place, so an open shop can continue to use the same trader.

To upgrade from 1.0.0, stop Paper, replace the MarkAndMantle JAR with `MarkAndMantle-1.0.1.jar`, and restart with the existing plugin data. Visit the lodge to load its trading post.

# Mark & Mantle 1.0.0

Mark & Mantle brings a bounty hunters' guild to Paper 26.3. The six stock guild halls offer 348 contracts across five ranks. Hunters can track a single target or a pack by map, earn promotions, hunt with a party and claim their rewards at the hall.

## Equipment and progression

A single-target A-rank bounty awards one piece of equipment by default. The stock split is 15% Uncommon, 70% Rare and 15% Epic. The separate A-rank pack table awards two pieces, with each pool selection weighted 65% Rare and 35% Epic. The guild rolls equipment at the final credited defeat. Players can turn in saved rewards after an upgrade.

The receptionist tracks guild progression, milestones, titles and hunt journals. The Guild Trader sells supplies for emeralds, and guild recycling stations exchange marked gear for rewards.

## Camps and watchtowers

A-rank camps and S-rank watchtowers can appear at suitable wilderness sites. The terrain survey recognises the coloured terracotta layers found in badlands and consults available protection integrations. The stock configuration uses timed cleanup with a 30-minute delay. To keep ruins and let them overgrow, set `bounties.structures.cleanup-mode` to `never` and enable `bounties.structures.overgrowth.enabled`.

When upgrading from RC27, queued wilderness searches now inspect the current terrain when their turn starts. The survey log distinguishes reaching the time limit from exhausting every candidate. Block edits during an active survey still trigger a new site check.

## Installation and upgrades

Use Paper 26.3 build 270 with Java 25 on a server filesystem that supports POSIX directory syncing, hard links and atomic replacement. Stop Paper, replace the MarkAndMantle JAR and keep the plugin data directory. Existing RC27 installations retain their equipment settings. On older installations, the plugin recognises the previous stock single-target A-rank weights of 30% Uncommon, 60% Rare and 10% Epic and upgrades them automatically. Custom splits carry forward. [Installation and upgrade guide](INSTALL.md)
