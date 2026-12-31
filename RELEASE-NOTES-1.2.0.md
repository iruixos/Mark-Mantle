# Mark & Mantle 1.2.0

![Mark & Mantle 1.2.0 Release](assets/releases/mark-mantle-1.2.0.png)

## Three guild halls grow

- **Stonewatch** gains a sheltered balcony, an open gallery with a library and three bunks, and a map loft above the great hall.
- **Tideglass** has a broader quay with two moorings, a workshop and a crane. Follow the turning stair from the signal deck to the lighthouse lantern.
- **Red Mesa Lodge** gains a cistern below the lodge, a dining terrace, two guest suites and a bell loft. The lodge now sleeps eight.

The boards, reception, Guild Trader and recycling station keep their familiar locations. [See the floor plans and dimensions](docs/GUILD_HALLS.md).

## Safer nights

Permanent lights cover the six stock layouts, including roofs, stairs, terraces and underground rooms. With hall protection enabled, the guild also blocks ambient hostile spawns inside the hall and eight blocks around it. This covers uneven ground and water where lamps alone cannot guarantee a safe approach. Enemies can still walk in, and raids and spawners still work.

## Before upgrading

**Stop Paper and back up the worlds and all plugin data together.** The first start automatically expands existing Stonewatch, Tideglass and Red Mesa halls in place as their worlds load. The work clears terrain in the new rooms and foundations. Rehearse on a copy before reopening your server.

Use `/mam guildhall list` to check progress. For a paused expansion, use `/mam guildhall obstructions <id>` to list the blocking materials and world coordinates. Append `scan` to refresh the list. Read the full report in `hall-blocks/<id>.obstructions.txt`. Resolve conflicts before running `/mam guildhall upgrade <id>`. Keep the files in `hall-blocks/`, including the `.pre-1.2.0.bak` copies.

To move a hall, let hunters finish, empty storage and collect recycling payouts. Run `/mam guildhall remove <id>` and wait for the restoration report before previewing and creating the hall at a new site. Removal cancels unfinished hunts. [Read the removal and recovery instructions](docs/GUILD_HALLS.md#move-a-hall).


## Installation

For **Paper 26.4.1** on **Java 25**. Back up your server and stop Paper before a manual update. Replace the previous JAR with `MarkAndMantle-1.2.0.jar` and keep `MarkAndMantle-1.2.0.jar.sig` beside it in `plugins/`. Keep your existing data and configuration. Start Paper and check `/version MarkAndMantle`.

The detached signature covers the exact JAR. The release includes the public key `MarkAndMantle.pem` and `SHA256SUMS`. Keep the public key, source ZIP and checksum file outside the plugin directory.

## Verify the download

Compare the public key’s SHA-256 fingerprint in DER format with a [trusted copy of the Mark & Mantle public key](https://github.com/iruixos/Courier/blob/9c3acd9e72a48994c1e4bde52da1ad06f9e169a1/src/main/resources/com/iruixos/courier/keys/MarkAndMantle.pem). The expected fingerprint is `d94e6cdf07cbcceab7fb0270068cc6a189eb80ac9f10cca0f5da15069d2bd33b`.

```sh
openssl pkey -pubin -in MarkAndMantle.pem -outform DER | openssl dgst -sha256
openssl pkeyutl -verify -rawin -pubin -inkey MarkAndMantle.pem -sigfile MarkAndMantle-1.2.0.jar.sig -in MarkAndMantle-1.2.0.jar
```
