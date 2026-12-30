# Mark & Mantle 1.1.3

![Mark & Mantle 1.1.3 Release](assets/releases/mark-mantle-1.1.3.png)

## Bounty rewards

Read the **Gear drops** section before accepting a bounty at any rank. It shows the guaranteed number of pieces, the chance of extra drops and the odds for each rarity and material. The lectern uses your server’s equipment settings. Gear rolls and XP are unchanged.

A and S bounties now pay more at turn-in, with the largest increases for packs. Each credited hunter receives the full payment.

| Rank | Targets | Diamonds | Emeralds | Echo Shards | Extra items |
| --- | ---: | ---: | ---: | ---: | --- |
| A | 1 | 6 | 24 | — | — |
| A | 4 | 8 | 40 | — | — |
| A | 5 | 10 | 48 | — | — |
| S | 1 | 12 | 40 | 2 | 1 Breeze Rod |
| S | 5 | 16 | 56 | 2 | 1 Netherite Scrap |
| S | 6 | 18 | 64 | 3 | 1 Netherite Scrap and 1 Totem of Undying |

[Compare all gear chances and the previous payouts](docs/BOUNTY_REWARDS.md).

## Bounty encounters

- Ice Balls from bounty Frostbites inflict **Freezing I for three seconds** on damaging hits. Shields and solid cover help. Ordinary Frostbites are unchanged.
- Idle targets check for visible hunters within your configured range, 48 blocks by default. S packs spread out around the watchtower. Defenders behind the wall can move around it to gain sight of a hunter.
- Defeated watchtowers lose irregular clusters of stone bricks. The damage pattern varies by hunt.

## Guild Guards

Guards can finish a chase beyond the hall patrol area. Once the danger passes, each guard walks back to its own post. Idle guards also return after wandering 20 blocks. Keep an eye out for a rare greeting as you walk past.

## Existing servers

Keep `contracts-*.yml` and `migrations/catalogues.yml` in place. When upgrading from 1.1.2, the plugin backs up affected catalogues and the migration record before replacing matching default reward lists. Check the `.pre-1.1.3.bak` files after startup. Custom payouts and items promised on existing hunts stay intact.

## Installation

For **Paper 26.4.1** on **Java 25**. Back up your server and stop Paper before a manual update. Replace the previous JAR with `MarkAndMantle-1.1.3.jar` and keep `MarkAndMantle-1.1.3.jar.sig` beside it in `plugins/`. Keep your existing data and configuration. Start Paper and check `/version MarkAndMantle`.

The detached signature covers the exact JAR. The release includes the public key `MarkAndMantle.pem` and `SHA256SUMS`. Keep the public key, source ZIP and checksum file outside the plugin directory.

## Verify the download

Compare the public key’s SHA-256 fingerprint in DER format with a [trusted copy of the Mark & Mantle public key](https://github.com/iruixos/Courier/blob/9c3acd9e72a48994c1e4bde52da1ad06f9e169a1/src/main/resources/com/iruixos/courier/keys/MarkAndMantle.pem). The expected fingerprint is `d94e6cdf07cbcceab7fb0270068cc6a189eb80ac9f10cca0f5da15069d2bd33b`.

```sh
openssl pkey -pubin -in MarkAndMantle.pem -outform DER | openssl dgst -sha256
openssl pkeyutl -verify -rawin -pubin -inkey MarkAndMantle.pem -sigfile MarkAndMantle-1.1.3.jar.sig -in MarkAndMantle-1.1.3.jar
```
