# Bounty combat in 1.1.3

The damage and armour tables from 1.1.2 still apply. For the current turn-in amounts and equipment chances, see [Bounty rewards in 1.1.3](BOUNTY_REWARDS.md).

[Playing Mark & Mantle](../README.md#your-first-bounty) · [Enemy counts](#enemy-counts) · [Armour tests](#heavy-strike-and-armour) · [Server upgrade](#upgrading-a-server)

## Approaching a bounty

Idle bounty targets look for the nearest eligible hunter they can see within `bounties.aggro-range`. The default is **48 blocks**. Server owners can set it from 8 to 128. Mark & Mantle removes the random vanilla follow-range bonus on its targets so different spawns use the same setting. A target already chasing someone keeps its quarry. The 14-block check for special attacks is separate.

**Watchtowers.** An S pack’s leader starts inside. Its companions try safe posts around the outside, leaving the exit clear. If those positions are blocked, they use the usual nearby spawn search. A defender behind the wall can walk towards a clear point on the hunter’s side of the tower. It needs a sight line to pick up the hunter. The route depends on the terrain and loaded chunks.

When the bounty falls, groups of bricks break away in different places on each tower. The remaining masonry stays connected to the base, with support for the ladder and hanging lanterns. The same hunt keeps its layout during cleanup retries. The plugin still checks the recorded blocks before making changes.

## Reading a fight

**Heavy Strike is exclusive to S rank.** On a contract that lists it, watch for a blue flame ring and listen for the anvil cue half a second before impact. The ring locks onto a hunter’s position. Leave the three-block radius or get solid cover between you and the caster. A four-block sidestep from the centre works. Standing exactly on the edge still counts as a hit.

A pack can use only one scripted attack at a time. Taking out its caster during the warning cancels the attack. Hunters who missed the original warning cannot be hit by stepping in late. Normal melee, projectiles and other native mob behaviour can still hurt you while a special is charging.

| Attack | A rank | S rank | How to react |
| --- | --- | --- | --- |
| Heavy Strike | None | 30 HP on 20 single targets, 32 HP on six five-target pack leaders | Blue flames. Move or break line of sight before 40 ticks. |
| Ground Slam | 14 HP | 16 HP on single targets, 18 HP on six-target pack leaders | Orange flames. Leave the ring before 30 ticks. Cover alone will not stop it. |
| Charge | 11 HP | 13 HP on single targets or a named guard, 14 HP on pack leaders | Sidestep the marked lane. After 30 ticks the caster lunges, then checks sight and a 2½-block reach eight ticks later. |

These are base values for the stock contracts that have each attack. A second lasts 20 ticks at normal server speed. A pack shares one cooldown across its members. A-rank specials typically recur every 12–13 seconds, S-rank specials every 11–12 seconds. A target with a choice of abilities can heal or shield instead of attacking.

**The Warden’s Host** in the Frontier is the only default contract with a bounty Evoker. Its Court Hexer requires at least two hunters on the roster at issue. Only one hunt can reserve a bounty Evoker across all worlds, even before spawning or while its chunk is unloaded. The reservation lasts through restarts until the caster is defeated or the hunt ends. A Witch fills that same slot for a solo hunter or when another hunt has the reservation. The game checks availability again at issue. The pack still has six targets and the same payout. Marked Evokers can cast fangs but cannot summon Vexes or change sheep colours. Ordinary Evokers are unaffected.

**Frostbites** use their native repeated throw. The `ICE_BALL` in the main hand is reusable. They can keep firing without an ammunition counter, artificial volley or refill timer. A damaging Ice Ball hit from an active bounty Frostbite applies **Freezing I for 60 ticks** (three seconds at 20 TPS). This adds no extra impact damage. A miss, solid cover, a fully blocked hit or cancelled damage prevents the effect. Bystander protections still apply. Ordinary Frostbites and their projectiles keep their vanilla behaviour.

On Paper 26.4.1 the same marked Winter Warden fired repeatedly before and after a restart with one ice ball still in hand.

## Enemy counts

Each of the six stock profiles has 58 contracts. The counts below include every required escort, expanding `count`, across all **348 contracts**. They exclude the separate 50-entry starter template and optional reinforcements. These are roster counts. Rotation and player choices determine how often a species actually appears.

| Enemy | D | C | B | A | S | 1.1.2 | 1.1.1 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Pillager | 6 | 21 | 24 | 22 | 13 | 86 | 46 |
| Husk | 15 | 10 | 19 | 17 | 15 | 76 | 80 |
| Vindicator | 0 | 0 | 29 | 23 | 17 | 69 | 52 |
| Skeleton | 16 | 25 | 4 | 7 | 13 | 65 | 86 |
| Zombie | 18 | 9 | 8 | 4 | 6 | 45 | 142 |
| Piglin Brute | 0 | 0 | 0 | 12 | 16 | 28 | 0 |
| Parched | 0 | 3 | 6 | 8 | 8 | 25 | 0 |
| Wither Skeleton | 0 | 0 | 0 | 6 | 16 | 22 | 40 |
| Wolf | 2 | 19 | 0 | 0 | 0 | 21 | 20 |
| Stray | 3 | 7 | 3 | 4 | 2 | 19 | 32 |
| Bogged | 0 | 0 | 6 | 6 | 4 | 16 | 0 |
| Frostbite | 0 | 2 | 3 | 4 | 7 | 16 | 0 |
| Witch | 0 | 0 | 0 | 1 | 8 | 9 | 0 |
| Evoker | 0 | 0 | 0 | 0 | 1 | 1 | 0 |
| **Total** | **60** | **96** | **102** | **114** | **126** | **498** | **498** |

The number of regular Zombies and Wither Skeletons combined fell from 182 to 67. They previously occupied 73 of 126 S-rank slots and now occupy 22. At A rank the count fell from 32 to 10. D rank introduces no new spellcasters or freezing attacks. Parched and Frostbites start at C, Bogged at B and Piglin Brutes at A. The table includes the eligible Evoker slot. In a solo run of every contract it becomes a tenth Witch.

## Difficulty and rewards

A and S both used to lean on the same melee fights. A single S target paid double an A target’s XP with only about 30% more health, and the old 9 HP Heavy Strike removed less than half a heart through full Protection IV netherite on Normal. The patch adds pressure through new combinations, stronger attacks and larger health pools. Breaking sight, clearing ranged escorts and moving out of telegraphs now matter more.

| Rank and required targets | Contracts | Mean total HP in 1.1.1 | Mean total HP in 1.1.2 | XP | Turn-in items in 1.1.2 |
| --- | ---: | ---: | ---: | ---: | --- |
| A · 1 | 60 | 69.7 | 76.7 | 280 | 5 diamonds, 20 emeralds |
| A · 4 | 6 | 148 | 164 | 560 | 4 diamonds, 32 emeralds |
| A · 5 | 6 | 197 | 217 | 700 | 5 diamonds, 40 emeralds |
| S · 1 | 60 | 90.7 | 105.5 | 560 | 10 diamonds, 32 emeralds, 2 echo shards |
| S · 5 | 6 | 227 | 256 | 1,400 | 8 diamonds, 48 emeralds |
| S · 6 | 6 | 307 | 342 | 1,680 | 10 diamonds, 56 emeralds |

Totals count required targets before party scaling, healing or armour. D through B retain their previous health totals. The 55 A-rank single targets that call an iron-equipped wave at half health still do so. Defeating those helpers is optional. A-rank packs grant two gear rolls. S-rank packs grant two with a 50% chance of a third. The [loot weights](../src/main/resources/equipment-loot.yml), payouts, promotion requirements and contract IDs are unchanged.

## Heavy Strike and armour

Every cell shows **HP lost to a single S target / HP lost to an S pack leader** with one hunter. **Bold** means lethal from full health. A standard player has 20 HP or 10 hearts. Each column applies the same level of Protection to all four pieces. There is no shield, absorption, Resistance or other enchantment.

### Normal

| Armour | None | I | II | III | IV |
| --- | ---: | ---: | ---: | ---: | ---: |
| Leather | **28.32** / **30.21** | **23.79** / **25.37** | 19.26 / **20.54** | 14.73 / 15.71 | 10.20 / 10.87 |
| Copper | **27.60** / **29.44** | **23.18** / **24.73** | 18.77 / **20.02** | 14.35 / 15.31 | 9.94 / 10.60 |
| Iron | **26.40** / **28.16** | **22.18** / **23.65** | 17.95 / 19.15 | 13.73 / 14.64 | 9.50 / 10.14 |
| Gold | **27.36** / **29.18** | **22.98** / **24.51** | 18.60 / 19.85 | 14.23 / 15.18 | 9.85 / 10.51 |
| Diamond | 15.00 / 16.64 | 12.60 / 13.98 | 10.20 / 11.32 | 7.80 / 8.65 | 5.40 / 5.99 |
| Netherite | 13.20 / 14.59 | 11.09 / 12.26 | 8.98 / 9.92 | 6.86 / 7.59 | 4.75 / 5.25 |

### Hard

| Armour | None | I | II | III | IV |
| --- | ---: | ---: | ---: | ---: | ---: |
| Leather | **42.48** / **45.31** | **35.68** / **38.06** | **28.89** / **30.81** | **22.09** / **23.56** | 15.29 / 16.31 |
| Copper | **41.40** / **44.16** | **34.78** / **37.09** | **28.15** / **30.03** | **21.53** / **22.96** | 14.90 / 15.90 |
| Iron | **39.60** / **42.24** | **33.26** / **35.48** | **26.93** / **28.72** | **20.59** / **21.96** | 14.26 / 15.21 |
| Gold | **41.04** / **43.78** | **34.47** / **36.77** | **27.91** / **29.77** | **21.34** / **22.76** | 14.77 / 15.76 |
| Diamond | **29.25** / **32.64** | **24.57** / **27.42** | 19.89 / **22.20** | 15.21 / 16.97 | 10.53 / 11.75 |
| Netherite | **25.20** / **28.03** | **21.17** / **23.55** | 17.14 / 19.06 | 13.10 / 14.58 | 9.07 / 10.09 |

### Easy

| Armour | None | I | II | III | IV |
| --- | ---: | ---: | ---: | ---: | ---: |
| Leather | 15.10 / 16.05 | 12.69 / 13.48 | 10.27 / 10.91 | 7.85 / 8.35 | 5.44 / 5.78 |
| Copper | 14.72 / 15.64 | 12.36 / 13.14 | 10.01 / 10.64 | 7.65 / 8.13 | 5.30 / 5.63 |
| Iron | 11.52 / 12.58 | 9.68 / 10.57 | 7.83 / 8.55 | 5.99 / 6.54 | 4.15 / 4.53 |
| Gold | 14.08 / 15.30 | 11.83 / 12.85 | 9.57 / 10.40 | 7.32 / 7.96 | 5.07 / 5.51 |
| Diamond | 5.76 / 6.29 | 4.84 / 5.28 | 3.92 / 4.28 | 3.00 / 3.27 | 2.07 / 2.26 |
| Netherite | 5.25 / 5.71 | 4.41 / 4.80 | 3.57 / 3.88 | 2.73 / 2.97 | 1.89 / 2.06 |

<details>
<summary>How the numbers were measured</summary>

Paper 26.4.1 build 88 beta, Java 25. A controlled Survival client received a single mob-sourced damage event per trial. We equipped a fresh, full set, cleared damage immunity and measured health loss against the event’s final damage. The test player had additional maximum health to reveal damage over 20 HP. We repeated this with 30 armour and Protection combinations, an unarmoured control, two strikes, four default party multipliers and three world difficulties for 744 measurements.

Separately, a marked Dreadwood Marshal in a live test world hit a stationary player in unenchanted diamond for 15 HP on Normal after 40 ticks. Moving four blocks out of the ring or putting stone between caster and player prevented all damage. The warning and impact were tested on server ticks. Network latency, player reactions and other combat plugins can affect a real hunt.

</details>

Party size is fixed at issue. With default settings, each additional hunter adds 50% to health and 10% to damage. For a four-hunter party the two base hits become 39 and 41.6 HP. On Hard, the latter can take **18.51 HP** from a hunter in full Protection IV diamond or **15.71 HP** in full Protection IV netherite. Avoid the hit even in the best gear.

## Upgrading a server

1. Stop Paper and [back up the full server](../INSTALL.md#updating-an-existing-server). Test the upgrade on a copy. Keep `config.yml`, `contracts-*.yml`, `guild-state.yml` and `migrations/catalogues.yml` together.
2. Install the signed 1.1.2 JAR and its signature. At startup the plugin compares the installed entries with the bundled 1.1.1 defaults and validates all active catalogues before writing any changes. Affected files receive a backup such as `contracts-frontier.yml.pre-1.1.2.bak`. If that name exists, the next backup uses a number. An upgrade spanning earlier releases may use the earlier migration’s suffix.
3. Review the console and compare each changed profile with its backup. Only settings that still match the previous defaults are eligible. A value set intentionally to the exact old default is indistinguishable from a stock value. Reapply any such preference after startup. The ledger key `bounty-balance-1-1-2` prevents a second pass over the same profile.
4. Inspect a new offer and an existing hunt. Issued contracts retain their saved enemies and damage settings. The updated attack warnings and safety checks apply immediately. To roll back, stop Paper and restore the matched backup, including worlds, plugin state, configuration and the previous JAR and signature.

The patch changes 217 stock contracts and 26 entries in the starter template. It preserves custom IDs, removed entries, rewards and non-default fields. A custom species takes precedence. An edited or removed weapon can prevent a species swap, and splitting an escort group requires the original group to match. A changed ability list or Heavy Strike setting keeps its attack selection. Profile files may be reformatted on save. The backup holds their original bytes.

## Tuning individual targets

Edit the appropriate `contracts-<profile>.yml` while Paper is stopped and restart after checking the file. These examples show only the relevant fields of an existing entry. Keep the rest of the contract, including rewards, intact.

```yaml
# S-rank Heavy Strike with no named abilities
combat:
  heavy-attack-damage: 30
  ability-cooldown-seconds: 11
```

```yaml
# Named abilities on a different target
combat:
  abilities: [GROUND_SLAM, CHARGE]
  ground-slam-damage: 16
  charge-damage: 13
  ability-cooldown-seconds: 11
```

Use finite damage values from 0 to 1024. Zero disables damage for that attack. Omitting `heavy-attack-damage` on an S-rank loadout without named abilities retains the legacy 9 HP default. A named ability list takes precedence over Heavy Strike. Missing `ground-slam-damage` uses 1.25 times attack damage and missing `charge-damage` uses attack damage. The cooldown accepts whole seconds from 5 to 120 and defaults to 12.

Only an S-rank pack may specify an Evoker, and only as a single escort across all expanded counts. Give a Frostbite an `ICE_BALL` in its main hand. Supplying an incompatible custom weapon can disable its native ranged attack.
