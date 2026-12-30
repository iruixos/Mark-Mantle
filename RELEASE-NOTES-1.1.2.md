# Mark & Mantle 1.1.2

![Mark & Mantle 1.1.2 Release](assets/releases/mark-mantle-1.1.2.png)

## Bounty rebalance

The six guild halls now field 14 enemy types. A and S targets have more health, and packs mix melee, ranged and spellcasting roles. The 348 contracts keep their rewards, XP and party requirements.

- Frostbites can keep throwing ice balls. Expect Piglin Brutes, Bogged, Parched and Witches in the new lineups.
- Only a party taking the S-rank *Warden’s Host* can draw the Court Hexer as an Evoker. One bounty Evoker can be assigned across the server. A Witch fills that slot for solo hunts or while another hunt has it. The Evoker can cast fangs and cannot summon Vexes.
- **Heavy Strike** can kill in one hit. Leave the blue ring or take cover behind a solid wall within two seconds. Its base damage is 30 HP for single S targets and 32 HP for S pack leaders that use it. Party size and difficulty matter.
- **Ground Slam** has an orange ring. Move out of it. **Charge** shows its approach so you can dodge sideways. Packs share a special attack cooldown.

[See the enemy counts, armour comparisons and tuning options](docs/BOUNTY_BALANCE.md).

## Existing servers

Leave your contract files and `migrations/catalogues.yml` in place. The plugin backs up affected catalogues before writing changes. It applies new values where the previous defaults still match, keeps server-specific edits and leaves issued hunts on their saved loadouts. Review the backup and updated files on a test copy before rollout.

## Installation

For **Paper 26.4.1** on **Java 25**. Back up your server and stop Paper before a manual update. Replace the previous JAR with `MarkAndMantle-1.1.2.jar` and keep `MarkAndMantle-1.1.2.jar.sig` beside it in `plugins/`. Keep your existing data and configuration. Start Paper and check `/version MarkAndMantle`.

The detached signature covers the exact JAR. The release includes the public key `MarkAndMantle.pem` and `SHA256SUMS`. Keep the public key, source ZIP and checksum file outside the plugin directory.

## Verify the download

Compare the public key’s SHA-256 fingerprint in DER format with a [trusted copy of the Mark & Mantle public key](https://github.com/iruixos/Courier/blob/9c3acd9e72a48994c1e4bde52da1ad06f9e169a1/src/main/resources/com/iruixos/courier/keys/MarkAndMantle.pem). The expected fingerprint is `d94e6cdf07cbcceab7fb0270068cc6a189eb80ac9f10cca0f5da15069d2bd33b`.

```sh
openssl pkey -pubin -in MarkAndMantle.pem -outform DER | openssl dgst -sha256
openssl pkeyutl -verify -rawin -pubin -inkey MarkAndMantle.pem -sigfile MarkAndMantle-1.1.2.jar.sig -in MarkAndMantle-1.1.2.jar
```
