<p align="center">
  <img src="assets/icon.png" alt="Mark &amp; Mantle guild crest with a sealed contract" width="180" height="180" />
</p>

<h1 align="center">Mark &amp; Mantle</h1>

<p align="center">
  <strong>Choose a bounty, track your mark and earn your place in the guild.</strong>
</p>

<p align="center">
  <a href="https://iruixos.com/#plugins/markandmantle"><img src="https://flat.badgen.net/badge/website/iruixos.com/00a884" alt="Visit Mark &amp; Mantle on iruixos.com" /></a>
  <a href="https://github.com/iruixos/Mark-Mantle/releases/latest"><img src="https://flat.badgen.net/github/release/iruixos/Mark-Mantle/latest?color=00a884&amp;label=release" alt="Latest published release" /></a>
  <a href="LICENSE"><img src="https://flat.badgen.net/github/license/iruixos/Mark-Mantle?color=f07832" alt="MIT license" /></a>
  <a href="https://github.com/iruixos/Mark-Mantle/releases"><img src="https://flat.badgen.net/github/assets-dl/iruixos/Mark-Mantle/total?color=00a884&amp;label=downloads" alt="GitHub release asset downloads" /></a>
</p>

<p align="center">
  <img src="assets/header.png" alt="Four hunters approach a torchlit guild hall in the snowy mountains beneath the Mark &amp; Mantle crest." width="100%" />
</p>

Pick up a contract at one of six guild halls and follow your map to a lone mark or a pack. Hunt solo or invite friends, earn promotions from D to S and record your kills in the guild journal. The 348 contracts include A-rank camps and S-rank watchtowers. Back at the hall, trade with the Guild Trader, recycle spare gear and claim milestone rewards.

**Mark & Mantle 1.2.3** on `main` runs on **Paper 26.4.1** with **Java 25**. Tested on build 88 beta. Players can join with a vanilla **Minecraft Java Edition 26.4.1** client.

[Published downloads](https://github.com/iruixos/Mark-Mantle/releases) · [Installation](INSTALL.md) · [First bounty](#your-first-bounty) · [Bounty balance](docs/BOUNTY_BALANCE.md) · [Rewards](docs/BOUNTY_REWARDS.md) · [Commands](#commands-and-permissions) · [Release notes](RELEASE-NOTES-1.2.3.md)

**Security update.** Guild menus check player access again before a transaction. Invitations require both players to be able to see each other. Operators need `markandmantle.admin` to receive staff notices.

**Stonewatch’s bounty books now lead you up through the hall.** Start with D and C in the stone bays beside the trader. Find B in the library corner, A by the front window at the foot of the loft stairs and S between the two map tables upstairs. [See the floor plans and in-game views](docs/GUILD_HALLS.md#stonewatch).

**Before you upgrade**, back up your worlds and plugin data together. In expanded Stonewatch halls, the station move stays inside. Changes to the roof, windows and porch can stay in place. Any Stonewatch, Tideglass or Red Mesa Lodge still on its original layout expands in place when its world loads. The expansion clears terrain for the new rooms. [Review the floor plans, site requirements and removal steps](docs/GUILD_HALLS.md).

**Upgrading from 1.0.2 or earlier?** Before restarting, move custom permission grants and denials from `bountyguild.*` to the [corresponding `markandmantle.*` nodes](INSTALL.md#permissions). An old denial alone now leaves guild access open by default.

<img src="assets/section-divider.svg" alt="" width="100%" />

## Your first bounty

1. **Find a guild hall.** Right-click the **Guild Receptionist** to see your rank and reputation. New hunters start at D. Find the white banner above the D-rank lectern and right-click the lectern. Choose a contract name to open its brief. A board with one offer opens the brief directly.
2. **Read the brief.** Check the clue, targets and party minimum. **Reward** lists your turn-in items and XP. **Gear drops** shows guaranteed pieces, bonus chances, rarities and materials. Choose **Back to ledger** to inspect another offer or **Accept bounty** to start this one. Keep two inventory slots free and stay within six blocks of the lectern until you receive your book and map. The waiting area is unmarked at D, C and B. At A and S, a green particle ring around the lectern marks its edge.
3. **Follow the bright red ring on your map.** The book gives approximate X and Z coordinates. Explore the surface inside the ring in the issuing hall’s world. Defeat the named target or every marked member of a pack. An A-rank site can have a two-tent camp, and an S-rank site can have a stone watchtower.
4. **Return for payment.** Open your copper reward chest if one appears. At the same hall and rank lectern, choose **Claim reward** for the contract items, raw XP and any unclaimed gear. If your inventory is full, make room and claim again. The issuing lectern also offers **Replace book or map** during an active hunt.

Watch the ground as well as the target. **Heavy Strike** is the S-rank attack with a blue ring. Step more than three blocks from its centre or get behind solid cover within two seconds. A direct hit can kill a fully armoured hunter. An orange ring signals **Ground Slam**. Leave it within 1½ seconds. Dodge a **Charge** by moving sideways across its approach.

The six halls draw on 14 enemy types. A bounty Frostbite can keep throwing Ice Balls. Each damaging hit applies **Freezing I for three seconds**. A shield or solid cover can protect you. Piglin Brutes retain their axes in the Overworld, and Bogged, Parched and Witches make ranged work more dangerous. Most A-rank marks wear diamond armour. Extra husks called at half health wear iron. On the S-rank *Warden’s Host*, a party may encounter one Evoker. Solo hunters face a Witch in its place. See [the roster, damage tables and server settings](docs/BOUNTY_BALANCE.md).

**A and S bounties pay more at turn-in.** S singles include a Breeze Rod. Five-target S packs include Netherite Scrap. Six-target S packs include both scrap and a Totem of Undying. Each credited hunter earns the full payment, even when the group clears a pack together.

The gear odds stay the same. An A-rank pack guarantees two pieces with a 65% chance of Rare and 35% chance of Epic per piece. An S pack guarantees two Epic pieces with a 50% chance of a third. Each piece has a 75% chance of Diamond and 25% chance of Netherite. [Compare every rank and payout](docs/BOUNTY_REWARDS.md).

You can hold one bounty at a time. **Cancel search** is free while the guild prepares the map. Once the bounty is issued, **Forfeit bounty** can cost XP and locks all ranks for 15 minutes by default. The lectern shows the cost before you confirm.

When you finish a contract solo, the ledger marks it **Completed this rotation**. You can take another listed contract once your rank cooldown clears. To play the completed contract again before the refresh, join a friend who can lead it. You get one such party replay.

<img src="assets/subsection-divider.svg" alt="" width="100%" />

### Rank, reputation and the receptionist

Turn in bounties to earn reputation and promotion credit. By default, a promotion requires both the contracts and the marked targets shown below, earned at the preceding rank. Cooldowns start when the guild issues a contract. The table gives base XP in experience points. Individual contracts can apply a multiplier.

| Rank | Banner | Contracts / targets to unlock | Cooldown | Turn-in XP | Base reputation |
| --- | --- | --- | --- | --- | --- |
| D | White | Starting rank | 5 min | 35 | 5 |
| C | Green | 5 / 5 at D | 10 min | 70 | 10 |
| B | Blue | 10 / 15 at C | 15 min | 140 | 20 |
| A | Yellow | 15 / 25 at B | 30 min | 280 | 50 |
| S | Red | 20 / 40 at A | 60 min | 560 | 100 |

Visit the receptionist to check **Rank progression**, claim **Milestones and rewards**, equip **Titles** or browse your **Journal** of hunts and contract collections. The default *First Steps* milestone pays three emeralds and 50 XP at 25 reputation. Under **Paperwork**, keep your book and map as souvenirs, return both at turn-in for two extra reputation, or archive the papers you are carrying. All three choices keep the journal entry.

<img src="assets/subsection-divider.svg" alt="" width="100%" />

### Guild Trader

Right-click the **Guild Trader** and choose **Browse wares**, **Diamonds → Emeralds** or **Emeralds → Diamonds**. One diamond gives three emeralds. Four emeralds buy one diamond. The same trades are available in blocks, so a block trade is worth nine single trades.

Choose **Browse wares** to see the same shop in every hall. A page holds up to 45 offers. Left-click an item to see the bundle in the middle of the confirmation chest and its price underneath. Choose the red dye on the left to return to the wares, or the lime dye on the right to pay and collect the item.

When a purchase goes through, the trader says yes, a short jingle plays, and green particles appear around his head. Clicking the red Cancel dye makes him say no. Nearby players can hear the trader and see the particles.

The trader accepts ordinary emeralds, diamonds and their blocks from your inventory, hotbar and offhand. Mixed prices require both currencies. Each block counts as nine of its own currency. Named and modified currency stays in your inventory. For a 27-emerald price, three emerald blocks pay in full. A single block pays for six emeralds’ worth of golden carrots and returns three loose emeralds. If you need more currency or space for the goods and change, the trader tells you before taking payment.

<img src="assets/subsection-divider.svg" alt="" width="100%" />

### Guild milestones

At the **Guild Receptionist**, open **Milestones and rewards**. Left-click any tier, including a locked or claimed one, to inspect its reward chest. Hover over individual stacks for their enchantments. The experience bottle shows the XP and requirements, and the name tag lists linked titles. When the tier is available, choose **Claim reward** to receive the items and XP once. **Back to milestones** returns to the page you were browsing.

Open **Titles** to see your collection. Hover over a title for its rarity, unlock requirements and your progress. Left-click an available title to equip it, or choose **Hide title** in the bottom row. A milestone title unlocks when you meet its requirements, even if you claim the items later.

The default track has **25 milestones**. **Forgekeeper** grants one vanilla Netherite Upgrade Smithing Template at **18,000 reputation and earned S rank**. Bring your own diamond equipment and netherite ingot to the smithing table. If you want to keep the template, copy it first with seven diamonds and one netherrack. **Legendary Hunter** is the final milestone at **40,000 reputation and earned S rank**. [Minecraft smithing rules](https://feedback.minecraft.net/hc/en-us/articles/16499677456781-Minecraft-Java-Edition-1-20-Trails-Tales)

<details>
<summary>All 25 milestone rewards</summary>

| Milestone | Reputation | Earned rank | Items | XP |
| --- | ---: | :---: | --- | ---: |
| First Steps | 25 | D | 3 × emerald | 50 |
| Trailhand | 60 | D | 16 × arrow and 4 × cooked beef | 65 |
| Seasoned Adventurer | 100 | D | 8 × emerald | 150 |
| Wayfarer | 175 | D | iron helmet (Projectile Protection II) | 110 |
| Veteran Hunter | 250 | D | 2 × diamond | 300 |
| Outrider | 375 | D | bow (Power II) and 16 × arrow | 175 |
| Guild Champion | 500 | D | 4 × diamond and diamond sword (Sharpness II, Unbreaking I) | 500 |
| Pathfinder | 750 | D | iron boots (Feather Falling II, Unbreaking II) | 250 |
| Guild Laureate | 1,000 | D | netherite ingot | 1,000 |
| Trail Warden | 1,500 | C | diamond axe (Efficiency II) | 300 |
| Watch Captain | 2,100 | B | crossbow (Quick Charge II, Unbreaking I) | 340 |
| Ironwarden | 3,000 | B | iron chestplate (Protection III, Unbreaking II) | 380 |
| Deep Delver | 4,000 | B | diamond pickaxe (Efficiency III, Unbreaking II) | 420 |
| Eagle Eye | 5,250 | A | bow (Power III, Punch I) | 460 |
| Shieldbearer | 6,750 | A | shield (Unbreaking III) | 500 |
| Night Warden | 8,500 | A | diamond helmet (Protection III, Respiration II) | 550 |
| Master Tracker | 10,500 | A | diamond boots (Feather Falling III, Unbreaking II) | 600 |
| Rift Sentinel | 13,000 | A | diamond axe (Sharpness IV, Unbreaking II) | 650 |
| Guild Marshal | 15,500 | S | diamond leggings (Protection III, Unbreaking III) | 700 |
| Forgekeeper | 18,000 | S | Netherite Upgrade Smithing Template | 750 |
| Stormshot | 21,500 | S | crossbow (Quick Charge III, Piercing III) | 850 |
| Citadel Warden | 25,500 | S | diamond chestplate (Protection IV, Unbreaking III) | 950 |
| Master-at-Arms | 30,000 | S | bow (Power IV, Flame I, Unbreaking III) | 1,050 |
| Guild Paragon | 35,000 | S | diamond boots (Feather Falling IV, Depth Strider III, Unbreaking III) | 1,200 |
| Legendary Hunter | 40,000 | S | diamond sword (Sharpness V, Looting III, Unbreaking III) | 1,600 |

</details>

The guild offers **31 titles** with the stock catalogue. Adventurer is available when you join, 25 titles follow the milestones, and five recognize specialist achievements such as completing a regional collection. The receptionist shows your progress toward each title.

<img src="assets/subsection-divider.svg" alt="" width="100%" />

### Hunt with friends

Open **Guild party** at the receptionist or a bounty lectern, find your friend and choose **Invite**. They can click **Accept** or **Decline** in chat or answer at the desk. A party holds four hunters including the leader, and an invitation lasts two minutes by default.

The leader accepts the contract. Everyone needs the rank unlocked, their previous reward claimed and their cooldown cleared. Stay online in the same world and within 32 blocks of the leader until issuance. The roster locks during the search and hunt. After issuance, another member can continue the hunt if the leader disconnects. Between hunts the leader can remove a member or disband, and members can leave.

Damage the marked targets and have a party member land the finishing blow. Each credited hunter receives a personal gear roll and claims their **full** payout at the issuing lectern. A bystander has no share in a party bounty. Completed personal claims survive leaving the party.

Finishing a party contract locks it for everyone on that hunt’s roster, including members who earned no payout. Switching leaders, leaving the party or visiting another hall with the same profile keeps that lock. The rank’s next scheduled or manual refresh clears it, even if the same contract appears again immediately. A hunt that spans a refresh counts in the rotation when the last required target falls.

<img src="assets/subsection-divider.svg" alt="" width="100%" />

### Recycle guild gear

1. Find the **Gear Recycle** sign on an interior wall. When it shows **Ready** in light green, open the oxidized copper chest. Click unwanted guild equipment in your inventory to deposit it. Click a deposited item to take it back. Your 27 deposit slots are private and follow you between halls.
2. Close the chest and press the **blackstone button above it** to see your guaranteed payment. Press it again within **15 seconds** to trade in the gear. If you win bonus items, a gold chat message names them and a short bell jingle plays for you. Letting the timer run out leaves every deposit in place. Changing the deposit requires a fresh quote.
3. Open the **waxed copper chest** and click payout stacks to collect them. For payouts over 27 stacks, empty the current page and reopen the chest for the next one. The sign shows **Claim Payout** in gold with your name underneath. You have **10 minutes** of exclusive access from confirmation. When the sign reads **Free to Public**, any hunter with guild access can collect the remaining stacks. The last withdrawal turns the chest back to oxidized copper. A stack you clicked just before a disconnect follows you as a saved delivery.

Nearby players can see and hear the copper lid open and close. It stays open until the last viewer leaves. A three-note chime plays at the station when the guild accepts an exchange.

| Original gear rarity | Default base payout per item |
| --- | --- |
| Common | 2 gold nuggets |
| Uncommon | 6 gold nuggets |
| Rare | 1 emerald |
| Epic | 1 diamond |
| Epic netherite | 1 diamond and 1 netherite scrap |

The default rates add **1, 2, 4 or 6 gold nuggets** for leather, iron, diamond or netherite equipment, respectively. Each distinct original enchantment adds **1 nugget** and each original enchantment level adds **2 nuggets**, with each count capped at 12. An epic netherite axe issued with Efficiency III and Unbreaking II guarantees **1 diamond, 1 netherite scrap and 18 gold nuggets**. Empty stored items and unload charged crossbows before depositing them.

**Already own bounty gear from an earlier build?** Put it straight into the chest. The guild recognizes the markings on older catalogue equipment, including the Scout’s Leather Cap. A piece with its original styled catalogue name can also be recognized by its name and material if its lore is missing. For equipment from a retired catalogue entry it recognizes the rarity prefix together with the matching guild lore, such as `Rare Bounty Loot`. Older text colours and straight or curly apostrophes are accepted. The first successful deposit records the piece’s current enchantment levels and gives it a permanent issue mark.

New catalogue gear, fixed equipment rewards and equipment issued in new guild supply barrels carry that mark from the start. It records the rarity tier, enchantment count and levels at issue, so renames, repairs and later enchanting keep the original quote basis. Gear marked through RC12 records the level total only. A positive total earns one distinct-enchantment payment plus the recorded level payments. Each marked piece can be redeemed once. The station pays ordinary items, including when a server chooses tools or armour as its currency.

You can leave a deposit, disconnect or use another hall while a station holds someone else's payout. Use an idle station to retrieve individual items, or use `/mam guild recycling return` to return your whole deposit when it fits in your inventory.

<img src="assets/section-divider.svg" alt="" width="100%" />

## Requirements and installation

This release includes a detached Ed25519 signature. For a manual install, keep `MarkAndMantle-1.2.3.jar.sig` beside `MarkAndMantle-1.2.3.jar` in `plugins/` for VanillaPlusSuite’s verified plugin list. [iruixos Courier](https://github.com/iruixos/Courier) verifies and retains the signature when it stages an update.

The standalone JAR includes all six halls. With VanillaPlusSuite 1.6.0 installed, guild construction respects private death chests. Halls, bounty sites and guild reward chests check their footprints before editing, and companion plugins can see the same reservations through the guild protection API.

- Paper **26.4.1 build 88 beta** and **Java 25**. The project targets `26.4.1.build.88-beta` and uses Paper's mob persistence API and standard scheduler. Folia is unsupported.
- Players can use a vanilla client. Set the hunt world to Easy, Normal or Hard.
- Use a POSIX server filesystem that supports hard links, atomic file replacement and directory syncing for the guild data. Native Windows server storage is unsupported. This requirement applies to the Paper host. Players can join from Windows.

1. Stop the server. On an upgrade, back up worlds, player data, plugin data and protection databases together. Include the Mark & Mantle journals, pending rewards and hall restoration records.
2. Check the [permission migration](INSTALL.md#permissions). Put `MarkAndMantle-1.2.3.jar` in `plugins/`. Replace the previous MarkAndMantle JAR and keep `plugins/MarkAndMantle/` and the current CoreProtect database.
3. Start Paper and check its startup log for MarkAndMantle and the detected protection integrations. On a fresh server, place a guild hall using the commands below.

**Upgrading from BountyGuild.** Remove the old BountyGuild JAR before startup. If only `plugins/BountyGuild/` exists, Mark & Mantle migrates it automatically. If both data folders exist, startup stops so the operator can reconcile the saved data. Update custom grants and denials as described under [commands and permissions](#commands-and-permissions). For optional companion compatibility and the rollback procedure, see the [installation guide](INSTALL.md).

<img src="assets/subsection-divider.svg" alt="" width="100%" />

### Place a guild hall

An administrator places each guild hall by hand. Stand on dry, fairly level ground where the centre of the front steps should go. The facing is the direction a player looks when walking **out** of the front doors. Run the preview, inspect the outline and grading markers, then step outside the outline and create the hall within two minutes.

```text
/mam guildhall preview stonewatch south
/mam guildhall create stonewatch
```

Preview and create work independently of CoreProtect. Creation rechecks the terrain shown in the preview, the world border, occupants, protected regions, locks and registered infrastructure. If someone changes the terrain, run the preview again to see the new plan. Starting a new preview, changing worlds or logging out clears the previous preview.

| Hall | Layout ID | Default contract profile | Receptionist | Guild Trader |
| --- | --- | --- | --- | --- |
| Stonewatch | `stonewatch` | `frontier` | Taiga librarian | By the outfitter’s workbench |
| Red Mesa Lodge | `red-mesa` | `badlands` | Desert librarian directly behind the front counter | In front of the Meeting Room’s back window, facing its door |
| Frostline Hall | `frostline` | `frost` | Snowy librarian | Downstairs in Private Room II |
| Tideglass Hall | `tideglass` | `coast` | Jungle librarian | On the upper deck beside the lighthouse |
| Sunspire Hall | `sunspire` | `savannah` | Savanna librarian | Beside the right-hand potted acacia as you enter |
| Willowmere Hall | `willowmere` | `mangrove-swamp` | Swamp librarian | On the entrance porch opposite reception |

Each hall flies its crest outside the entrance and inside the building. When an older hall loads, its plain Stonewatch bookshelf standards, Sunspire reception banners or Red Mesa room banners also receive the hall’s pattern. Customized banners keep their designs. Look for a white ice diamond at Frostline, a sail at Tideglass and a green flower at Willowmere. Bounty lecterns use solid rank colours. The receptionist’s clothing follows the hall layout wherever you build it. Willowmere’s receptionist faces across the porch toward arriving hunters.

Stonewatch now has a library gallery, a sheltered balcony and a map loft. The Tideglass quay runs past a workshop to twin moorings, with stairs up to the lantern room. Red Mesa Lodge adds a cistern, a dining terrace, two guest suites and a bell loft. [Explore the new halls](docs/GUILD_HALLS.md).

Permanent fixtures light the floors and roofs of all six designs. With `hall-protection.enabled` on by default, ambient hostile spawns are also blocked within each hall and eight blocks around it. Enemies can still approach from farther away. Spawners, raids and scripted encounters continue to work.

Two invulnerable iron golems guard each hall while the area is loaded. They look for hostile mobs within 24 blocks of the hall centre and strike for 100 base damage, including against creepers. Guards can chase a visible enemy beyond that radius. When the enemy dies or breaks line of sight, a guard with no other threat walks back to its own post. A new threat takes priority. Players and passive animals are safe around them, even when a player hits a guard.

On startup the plugin checks loaded golems for its Guild Guard tag. When another chunk loads, it checks the guards arriving with that chunk. This clears extra guards left by earlier versions, including guards that have wandered away from a hall.

At Tideglass, one guard starts near the front steps and one at the rear wharf. At other halls, both guards start near the front steps. A guard that wanders 20 blocks from its starting position while idle also walks back. Keep a clear path to the post.

<details>
<summary>A rare greeting from the Guild Guards</summary>

Walk within four blocks of an idle guard in clear view. Each approach has a 1 in 20 chance of a private poppy offer. Standing still near the guards gives no extra rolls. Right-click the offering guard within ten seconds for one real poppy. If your inventory is full, you can make room and try again while the offer lasts. Walking away or a new threat ends the offer.

Each player can receive one poppy per Minecraft day across all halls and dimensions. The next day starts at dawn in the server’s main world. The limit survives reconnects and server restarts.

</details>

Choose a separate hall ID, layout and profile to reuse a design with a different catalogue. For example, `/mam guildhall preview harbor east --layout tideglass --profile frontier` previews a Tideglass hall with frontier contracts. The six stock profiles supply 58 contracts each, 348 in total. Visitors can use the service desks, ordinary chests, barrels, blast furnaces and other public workstations. Hall beds follow the world’s sleep rules. [Original guild hall floor plans (1.0.0 PDF)](docs/guild-hall-floor-plans.pdf)

<img src="assets/section-divider.svg" alt="" width="100%" />

## Commands and permissions

`/mam` and `/markandmantle` are interchangeable. Square brackets indicate optional input. Most players can do everything they need through the receptionist, lecterns and clickable invitations.

| Player command | What it does |
| --- | --- |
| `/mam`, `/mam help` | Show help for your permissions. |
| `/mam bounty [status]` | Show the active objective, search coordinates or where to return. |
| `/mam bounty board` | Reopen the last lectern’s ledger or your bounty status while the board visit is valid and you are within reach. |
| `/mam bounty forfeit`, `/mam bounty abandon` | Immediately forfeit an active bounty. The leader controls a shared hunt. Use the lectern to see a confirmation first. |
| `/mam bounty claim` | Retry a pending delivery or collect a completed bounty after its hall was removed. Normal turn-ins use the issuing lectern. |
| `/mam guild [menu]`, `/mam guild progress` | Open guild services or view promotion progress. |
| `/mam guild journal [page]`, `/mam guild milestones [page]` | Browse hunts or milestone rewards. |
| `/mam guild reward <milestone-id> [page]` | Claim an eligible milestone reward and return to the specified milestone page. |
| `/mam guild titles [page]`, `/mam guild title <id>` | Browse or equip titles. Use `none` as the ID to hide yours. |
| `/mam guild recycling return` | Return your unexchanged recycling deposits to your inventory. |
| `/mam guild paperwork [choice]` | View or set your preference. Choices are `KEEP`, `RETURN` and `ARCHIVE`. |
| `/mam party [menu]`, `/mam party status` | Open party management or show the roster. |
| `/mam party invite <player>` | Invite an online player by name or UUID. |
| `/mam party accept <invite-id>`, `/mam party decline <invite-id>` | Answer an invitation. The chat buttons supply its ID. |
| `/mam party leave`, `/mam party disband`, `/mam party kick <member-uuid>` | Leave a party, or as leader, disband or remove a member. |

| Operator or builder command | What it does |
| --- | --- |
| `/mam guildhall preview <id> <facing> [x z] [--layout <id>] [--profile <id>] [--floor-y <y>]` | Preview in your current world, facing north, east, south or west. |
| `/mam editor` | Open the configured Guild Shop Editor with the current trader file. |
| `/mam trader import <code>` | Stage a share code or numbered command for review. |
| `/mam trader review [page]`, `confirm <id>`, `cancel` | Inspect, save or discard the current proposal. |
| `/mam trader reload` | Validate and apply only the trader file, including changes made on disk. |
| `/mam guildhall create <id>` | Build from your matching, unexpired preview. Preview and creation require an in-game player. |
| `/mam guildhall list` | Show hall IDs, layouts, profiles, locations, facings and pending expansions. |
| `/mam guildhall obstructions <id> [page\|scan]` | [Review blocking blocks](docs/GUILD_HALLS.md#read-an-obstruction-report) with exact world coordinates. Use `scan` to refresh without starting an upgrade. |
| `/mam guildhall upgrade <id>` | Retry a paused expansion after you resolve the reported conflict. |
| `/mam guildhall remove <id>` | Remove a hall, cancel unfinished hunts there and restore matching recorded terrain. [Moving a hall](docs/GUILD_HALLS.md#move-a-hall) |
| `/mam guildhall maintenance <mode>` | Use `on`, `off` or `status` for your personal hall maintenance mode. It resets on logout or restart. |
| `/mam bountycooldown reset <player> <rank>` | Clear one rank’s cooldown, or use `all`. Contract lockouts follow the ledger rotation. |
| `/mam bounty rotate <profile> <rank>` | Refresh the offers and clear contract lockouts for that profile and rank, or use `all` for every rank. This also works with automatic rotation disabled. |
| `/mam bounty structures [page]` | Inspect tracked structures, cleanup progress and the latest reason a site is deferred. |
| `/mam bounty inspect <player>`, `/mam bounty recover <player>` | Inspect a search, hunt or pending delivery, or reset the remaining targets of a stuck hunt. Recovery preserves credited kills and participation. |
| `/mam bounty rewardchest <player>` | Locate or restore a copper chest for an online hunter’s completed bounty. A replacement opens only for that hunter and delivers their saved equipment. |
| `/mam rank info <player>`, `/mam rank override <player> <access>` | Inspect earned rank or change access. Choose `D`, `C`, `B`, `A`, `S`, `all` or `reset`. Earned progress is recorded separately. |

Use an exact online name or a UUID. Commands that support offline players also accept names in Paper’s profile cache. Use the UUID if the name has expired from that cache. Restoring a reward chest requires an online hunter.

A `Deferred hall operation` warning names the world and each hall involved, with its ID, layout and anchor from `/mam guildhall list`. The two `checked blocks` positions are inclusive XYZ corners. For `fixtures/<chunk X>/<chunk Z>`, the next fixture has its own block coordinates. A WayBridge warning lists matching registered signs found in loaded chunks. Signs can be one block outside the checked bounds. Look at a sign and use `/waybridge inspect` to see its registration.

**Upgrading permissions.** If you use LuckPerms or another permissions plugin, replace the `bountyguild` prefix on user and group rules with `markandmantle`. Preserve explicit denials, contexts and expiry times. The plugin checks only the new nodes. Servers using the defaults need no permission changes.

| Permission | Default | Grants |
| --- | --- | --- |
| `markandmantle.use` | Everyone | Bounty boards and claims, gear recycling, guild services and party management. |
| `markandmantle.admin` | Operators | Guild Trader editing and reloads, hall creation and removal, rotations, cooldowns, inspection, reward chest recovery and rank overrides. |
| `markandmantle.hall.bypass` | Operators | Opt into personal maintenance for protected hall blocks. Lecterns and personal reward caches retain their interaction rules. |

<img src="assets/section-divider.svg" alt="" width="100%" />

## Configuration

On first startup, the plugin creates its editable files under `plugins/MarkAndMantle/`. Use `/mam trader reload` for trader wares and exchange rates. Stop and restart Paper to apply other configuration changes. The checked-in defaults describe individual settings. [Main configuration](src/main/resources/config.yml) · [Guild progression](src/main/resources/guild-progression.yml) · [Equipment loot](src/main/resources/equipment-loot.yml) · [Recycling rates](src/main/resources/recycling-rates.yml)

| File or setting | What to change |
| --- | --- |
| `config.yml` → `bounty-rotation` | The default `GLOBAL` board is shared per profile. Choose `PER_HALL` or `PER_PLAYER` for independent offers. D through S display 5, 4, 3, 2 and 1 offers and rotate every 15, 20, 30, 45 and 60 real minutes. |
| `config.yml` → `bounties` | Tune search distance, radius, cooldowns, forfeiture and turn-in XP. Ordinary searches default to 500–1,200 blocks from the hall with a 100-block search radius. |
| `config.yml` → `bounties.parties` | Set party size, invite lifetime, contribution and encounter scaling. Each additional member adds 50% health and 10% damage by default, fixed at issuance. |
| `config.yml` → `bounties.structures` | Configure A/S sites and protections. The default safety buffer is 64 blocks. Cleanup defaults to `timed`, with a 30-minute delay. Choose `turn-in` to restore after turn-in or `never` to retain the ruins. With `never` and `overgrowth.enabled: true`, eligible ruins can overgrow in three stages, one per real-world day by default. |
| `config.yml` → `bounties.structures.debug` | `console` and `operators` independently enable detailed survey messages. Both default to `false`. Existing explicit choices are preserved on upgrade. |
| `config.yml` → `placement` and `hall-protection` | Set hall grading, protection and visitor storage access. New foundations allow three blocks of grading by default. Designed rooms and pier footings can go deeper. |
| `guild-progression.yml` | Adjust promotions, reputation, milestone items and enchantments, linked titles and the default paperwork choice. |
| `contracts-<profile>.yml` | Edit names, targets, clues, combat settings and item payouts. Register new lowercase profile IDs under `profiles` in `config.yml`. Startup creates missing custom catalogues from a template. Keep IDs stable for saved hunts and collections. |
| `equipment-loot.yml` | Set the equipment pools and drop probabilities for credited kills. |
| `guild-trader.yml` | Set exchange rates, wares, bundle quantities and displayed prices for every Guild Trader. |
| `recycling-rates.yml` | Set rarity and material payments, both enchantment payments and their caps, and reputation-based surprise drops. |

In a contract, keep `rank` and `rewards` at the top level and put `abilities` under `combat`. For instance, `abilities: [CHARGE, SHIELD]` gives the target two abilities. The cooldown defaults to 12 seconds. If you set `combat.ability-cooldown-seconds`, use a whole number from 5 to 120.

**The 1.1.3 reward migration** automatically backs up affected `contracts-*.yml` files and the existing migration ledger. The plugin replaces matching stock A and S payout lists once per profile. Edited lists, custom contracts and previously issued rewards stay intact. [Review the backup names and upgrade checks](docs/BOUNTY_REWARDS.md#server-upgrades).

Mark & Mantle records completed catalogue updates in `migrations/catalogues.yml` under its data folder. Keep this file with your contract catalogues when backing up or moving the server. On upgrade, Mark & Mantle imports the old empty marker files automatically.

For a custom equipment rarity, set `rarities.<id>.recycling-tier` in `equipment-loot.yml` to `common`, `uncommon`, `rare` or `epic`. A custom ID with no tier uses common. For fixed equipment supplied outside those pools, diamond gear uses rare, netherite uses epic, iron, golden and chainmail gear use uncommon, and other equipment uses common.

<img src="assets/subsection-divider.svg" alt="" width="100%" />

### Configure trader wares

Edit `plugins/MarkAndMantle/guild-trader.yml` and run `/mam trader reload`. For browser submissions, setup and rollback, see the [operator guide](docs/TRADER_EDITOR.md). Each entry under `wares` defines one repeatable purchase. The order of the entries is the order shown in the chest. A plain number charges emeralds. A mapping can combine `blocks` (emerald blocks), `emeralds`, `diamond-blocks` and `diamonds`. Use nonnegative integers and require at least one unit. A price can fill up to 37 stacks of blocks, counting the two currencies separately. For one currency this allows up to 21,312 units.

Every listed currency is required. The sponge below costs 19 emeralds **and** 12 diamonds. Paying with three emerald blocks and two diamond blocks returns eight emeralds and six diamonds. The trader checks the entire transaction before charging the player.

The confirmation chest shows the purchase bundle at the top center. A price of 96 blocks and 5 emeralds appears below as 64 blocks, 32 blocks and 5 loose emeralds in adjacent slots. Larger prices use extra rows and, when needed, arrows to turn the price page.

```yaml
currency-exchange:
  enabled: true
  diamond-to-emerald: {diamonds: 1, emeralds: 3}
  emerald-to-diamond: {emeralds: 4, diamonds: 1}
wares:
  dry-sponge:
    item: SPONGE 1
    price: {blocks: 2, emeralds: 1, diamond-blocks: 1, diamonds: 3}
  golden-carrots:
    item: GOLDEN_CARROT 8
    price: 6
  nautilus-shell:
    item: NAUTILUS_SHELL 1
    price: {blocks: 2, emeralds: 3}
```

An omitted `currency-exchange` section uses the enabled defaults above. Set `enabled: false` to go straight to wares. Use quantities from 1 to 64 per exchange. The selling rate must return fewer emeralds per diamond than the buying rate costs. A ware that pays out currency cannot bypass those limits. Invalid exchange settings disable conversions at startup. See [currency settings and examples](docs/TRADER_EDITOR.md#trader-prices-and-currency-exchange).

Each bundle can contain up to one stack. For enchanted stock use the same syntax as milestone items, for example `DIAMOND_AXE 1 efficiency=3`. Startup skips invalid offers and logs their IDs. Import and trader reload reject the entire replacement if any offer fails. [Default trader wares](src/main/resources/guild-trader.yml)

<img src="assets/subsection-divider.svg" alt="" width="100%" />

### Set recycling payouts

Edit `plugins/MarkAndMantle/recycling-rates.yml`. Each tier lists the Minecraft item materials and positive whole quantities paid for one piece. For example, to pay four iron ingots and two emeralds per rare piece, edit just the `rare` entry under `tiers`. Keep the other three tiers in the file.

```yaml
  rare:
    IRON_INGOT: 4
    EMERALD: 2
```

All recycling settings are in the same file. Under `gear.materials`, use a family such as `iron` or an exact item such as `BOW`. A piece can match one entry. `gear.epic-netherite` adds its listed items to the price of each epic netherite piece.

The two guaranteed enchantment payments are calculated independently for **each piece**. For an axe issued with Efficiency III and Unbreaking II, the stock settings work out as follows.

| Rule in `enchantments` | What counts | Default payout | Added to this axe |
| --- | --- | --- | --- |
| `distinct` | Each different enchantment once | 1 gold nugget each | 2 nuggets for Efficiency and Unbreaking |
| `total-levels` | The sum of the original enchantment levels | 2 gold nuggets per level | 10 nuggets for 3 + 2 levels |

Both payments add to the quote, so those enchantments contribute **12 gold nuggets**. Each rule has a `payout` item mapping and its own `cap` from 0 to 12. With only `total-levels.cap` lowered to 3, the same axe earns **8 nuggets** from its enchantments. Setting a rule’s cap to 0 or its payout to `{}` turns off that payment. These caps control recycling prices. A piece signed through RC12 recorded only its total levels, so a positive total earns one distinct-enchantment payment.

<img src="assets/subsection-divider.svg" alt="" width="100%" />

### Configure surprise recycling drops

Choose `bonus-loot.roll-mode` in `recycling-rates.yml`. With **`PER_PIECE`** (default), five pieces give each configured drop five independent chances. Under the same settings and reputation bracket, grouping or splitting those pieces gives the same bonus. With **`PER_EXCHANGE`**, each drop rolls once for the entire confirmed tray. In that mode, five separate exchanges give five chances.

The player’s personal guild reputation at confirmation selects the table with the highest qualifying `min-reputation`. Give each table a unique threshold. List every item available in that bracket. Below the lowest threshold, the player receives the guaranteed payment. The example below gives players with 1,000 or more reputation a 4.5% chance at one to three emeralds and an independent 1% chance at one diamond per exchange.

```yaml
bonus-loot:
  enabled: true
  roll-mode: PER_EXCHANGE
  tables:
    guild-laureate:
      min-reputation: 1000
      drops:
        EMERALD: {chance: 4.5, min: 1, max: 3}
        DIAMOND: {chance: 1, min: 1, max: 1}
```

Use ordinary Minecraft item names. Percentages range from 0 to 100 and quantities are positive whole numbers. Each win draws uniformly from `min` through `max`, inclusive. A single drop can award up to 27 normal stacks of its material. Add any number of drops to a table. Set `bonus-loot.enabled` to `false` to turn off random rewards.

Restart Paper to apply your edits. A fresh quote uses the new settings. Confirmed exchanges keep their saved guaranteed and bonus items, original claim deadline and collected stacks through restarts and rate changes. [Annotated recycling settings](src/main/resources/recycling-rates.yml)

<img src="assets/section-divider.svg" alt="" width="100%" />

## Protection and recovery

A- and S-rank wilderness structures can use the six coloured, unglazed terracotta layers that form in badlands, even where a layer crosses into a different biome. Identical player-placed terracotta counts as terrain in the material check. Other dyes, glazed terracotta and constructed blocks still flag a possible build. Waterlogged sea pickles can occur in the surrounding safety buffer. [Structure settings](src/main/resources/config.yml)

CoreProtect supplies optional block-placement history during searches for new wilderness bounty sites. A matching placement sends the survey to the next candidate and the rejection includes the recorded block coordinates. The query excludes seven recognised environmental actors with no UUID (water, lava, vine growth, amethyst growth, gravity, fire and endermen). Named players, other actors and missing actor records still count anywhere in the configured horizontal buffer, at any height. If the lookup is unavailable or still running when the survey finishes, the current terrain and protection checks decide the site. With the local CoreProtect 25.0 build (`25.0+local.060d4da.mc26.4.1`, API 13), placement history is supported on DuckDB and SQLite. The existing 24.1 adapter remains available. Other builds and database types require separate validation.

Guild hall upkeep, terrain restoration and reward chest placement and cleanup use current blocks, ownership records and active protections. WorldGuard regions, LWC locks, Nexora gates and WayBridge infrastructure still apply. Use `/mam bounty structures` to inspect an active restoration blocker.

If a reward chest goes missing, the hunter can still claim their gear at the issuing lectern. To give them a chest, an administrator or the console can run `/mam bounty rewardchest <player>` using their online name or UUID. The command reports the location of an existing loaded chest or places a personal one on clear ground near them. The player’s completed bounty determines the rank and contents. A claimed reward, a reserved delivery or an empty equipment roll cannot generate a second payout.

If a hunt stalls, check the world, difficulty and surface inside the map ring, then use `/mam bounty inspect <player>` before considering recovery. For a full inventory, free space and retry the original claim. For rollback, restore the matching worlds, player data and plugin data together.

<img src="assets/section-divider.svg" alt="" width="100%" />

## Build and project information

Use JDK 25 and Maven from the directory containing [pom.xml](pom.xml). The build targets Paper API `26.4.1.build.88-beta`.

```sh
mvn clean verify
python3 tools/verify-release.py
```

Install `target/MarkAndMantle-1.2.3.jar` on the server. To reproduce the release from a clean `main` checkout, run `python3 tools/verify-release.py --tag release-1.2.3 --build`. This builds the exact Git source archive locally. See [build and regression checks](tools/README.md) for the optional integrations.

Maintained by **iruixos** · [MIT licence](LICENSE) · [Release history](RELEASE_NOTES.md)
