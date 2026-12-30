# Bounty rewards in 1.1.3

[First bounty](../README.md#your-first-bounty) · [Turn-in amounts](#turn-in-amounts) · [Gear drops](#gear-drops) · [Server upgrades](#server-upgrades) · [Combat and armour](BOUNTY_BALANCE.md)

Read **Reward** at the lectern before you accept. It lists the items and raw XP you earn at turn-in. **Gear drops** shows how many personal equipment pieces you can earn and the odds for each piece. You can check these details again while the hunt is active.

**Each credited hunter earns the full payment and their own equipment.** The number of marked enemies determines which contract you’re reading. A solo hunter who clears a pack earns that pack’s full rewards. Inviting friends to hunt a single mark keeps the single-target rewards. Party members must contribute to earn a share.

## Turn-in amounts

These are the defaults across all six halls. Currency columns show **1.1.2 → 1.1.3**. The last two columns show the full 1.1.3 amounts. All listed prizes are guaranteed.

| Rank | Targets | Diamonds | Emeralds | Echo Shards | Other items | Raw XP |
| --- | ---: | ---: | ---: | ---: | --- | ---: |
| A | 1 | 5 → 6 | 20 → 24 | 0 | — | 280 |
| A | 4 | 4 → 8 | 32 → 40 | 0 | — | 560 |
| A | 5 | 5 → 10 | 40 → 48 | 0 | — | 700 |
| S | 1 | 10 → 12 | 32 → 40 | 2 → 2 | 1 Breeze Rod | 560 |
| S | 5 | 8 → 16 | 48 → 56 | 0 → 2 | 1 Netherite Scrap | 1,400 |
| S | 6 | 10 → 18 | 56 → 64 | 0 → 3 | 1 Netherite Scrap and 1 Totem of Undying | 1,680 |

The [1.1.2 combat update](BOUNTY_BALANCE.md) raised the health and damage of A and S targets. A four-target A pack previously paid fewer diamonds than a single mark. Both S packs paid no Echo Shards. The increases put the largest rewards on the longest hunts. D through B payments, XP, reputation, cooldowns, trader prices and gear rolls stay the same.

**The Frozen Legion** in Frostline Hall has five targets. Each credited hunter can collect 56 emeralds, 16 diamonds, 2 Echo Shards and 1 Netherite Scrap at the lectern, plus 1,400 raw XP at the default server rate. The personal chest has two guaranteed Epic pieces and a 50% chance of a third. Each piece has a 25% chance to be Netherite. Claiming the chest early leaves the full turn-in payment available. Unclaimed equipment comes with that payment if you have enough inventory space.

## Gear drops

These are the [bundled gear settings](../src/main/resources/equipment-loot.yml). The bonus column gives the chance of **one additional piece**. Rarity percentages apply to each piece, including a bonus. D packs are configurable, though the six bundled D boards offer single targets only.

| Rank | Hunt | Guaranteed | Bonus | Common | Uncommon | Rare | Epic |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| D | Single | 1 | — | 90% | 10% | — | — |
| D | Pack | 1 | 10% | 70% | 30% | — | — |
| C | Single | 1 | — | 65% | 35% | — | — |
| C | Pack | 1 | 25% | 35% | 60% | 5% | — |
| B | Single | 1 | — | 20% | 60% | 20% | — |
| B | Pack | 1 | 50% | — | 55% | 45% | — |
| A | Single | 1 | — | — | 15% | 70% | 15% |
| A | Pack | 2 | — | — | — | 65% | 35% |
| S | Single | 1 | — | — | — | 65% | 35% |
| S | Pack | 2 | 50% | — | — | — | 100% |

**Rarity and material are two descriptions of the same piece.** On an S single, the two Epic pools contribute 29.75% Diamond and 5.25% Netherite. The Rare pool contributes 65% Diamond. The brief therefore shows 35% Epic overall and a material split of 94.75% Diamond and 5.25% Netherite. On an S pack, every piece is Epic and the material split is 75% Diamond and 25% Netherite.

The brief combines pool weights with item weights. With repeats disabled, a picked entry leaves the pool. If later chances can change, the affected line says **on first drop**. A small custom catalogue can cap the number of distinct pieces. Where multiple bonus rolls are configured, each roll gets its own chance. Browsing never selects gear. Once the hunt ends, the lectern refers to the saved equipment instead of advertising more rolls.

## Server upgrades

1. Stop Paper and [back up the server](../INSTALL.md#verification-and-rollback). Keep the existing `contracts-*.yml` files and `migrations/catalogues.yml`. Start a test copy with 1.1.3.
2. Mark & Mantle validates every active profile before writing. On a stock 1.1.2 server it saves the six affected catalogues and the migration ledger. Look for files such as `contracts-frost.yml.pre-1.1.3.bak` and `migrations/catalogues.yml.pre-1.1.3.bak`. A different existing backup gets a numbered sibling such as `.pre-1.1.3.1.bak`. An identical backup can be reused. Older upgrades may use the earlier migration’s suffix.
3. Compare the updated `rewards` lists with the backups. Only known A and S contracts with a matching rank, primary mob, target count and complete [1.1.2 payout list](../src/main/resources/migrations/1.1.2-rewards.yml) qualify. A changed amount, order, addition or removal preserves the entire custom list. Custom and deleted IDs stay as they were. A profile with no qualifying changes keeps its file intact.
4. Check an existing bounty and a new offer. Issued and unpaid bounties keep the original items. New offers use the updated lists. The `bounty-rewards-1-1-3` record prevents repeat edits. A disabled profile is checked when re-enabled. If you deliberately used the exact old defaults, reapply those lists after the first upgrade.

The update covers 144 of the 348 regional contracts and 20 entries in the [starter template](../src/main/resources/contracts-starter-template.yml). The template also seeds new profiles. Existing gear and XP configuration needs no change for this patch.

To tune an offer, edit `rewards` in its `contracts-<profile>.yml` while Paper is stopped. Use one to nine entries, each within the item’s stack limit. For XP, the plugin multiplies `bounties.turn-in-xp.<rank>` in `config.yml` by the contract’s `xp-multiplier` and rounds the result. For gear, use `equipment-loot.yml` or a contract’s `equipment-rolls` override. The preview follows the loaded settings, including a [recovered loot configuration](../INSTALL.md) if the live one fails validation.
