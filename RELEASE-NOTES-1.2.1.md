# Mark & Mantle 1.2.1

![Mark & Mantle 1.2.1 Release](assets/releases/mark-mantle-1.2.1.png)

## Bounty lecterns work immediately after expansion

On 1.2.0, the five rank books could remain visible but unresponsive after Stonewatch, Tideglass or Red Mesa Lodge expanded. Restarting the server restored access to completed halls.

Version 1.2.1 connects each lectern to the saved hall as soon as the expansion completes. Players can browse the ledger, read briefs and handle contracts in the same session. The fix also covers upgrades that resume after an interruption. Rank, permission, distance and protection checks still apply. Replacing a hall invalidates offers from its previous registration.

## Clearer upstairs paths

- **Stonewatch** · Turn towards the library carpet at the top of the first flight without climbing over a chair. Five new fence sections and connected corners close gaps along the gallery and stairwells.
- **Tideglass** · Two seats face each other beside the barrel and cartography table. The middle three spaces are clear for walking to the trader.
- **Both halls** · Exterior trapdoors fold against their supporting wall or post. The repair preserves their open or closed position.
- **Lighting** · If an interrupted save left a marked lantern or wall torch dim, the plugin asks Paper to recalculate its light. The fixture stays in place.

## Existing servers

Keep the halls, lecterns, books, active hunts and plugin data in place. This patch requires no configuration changes. On startup, expanded Stonewatch and Tideglass halls receive [targeted repairs](docs/GUILD_HALLS.md#repairs-to-expanded-halls) without further excavation. If a hall still uses its original layout, check the [expansion and recovery guide](docs/GUILD_HALLS.md) before updating. Its expansion can clear terrain.

After startup, check `/mam guildhall list`. If a custom block or missing support pauses a repair, inspect `/mam guildhall obstructions <id>` before resolving the conflict and running `/mam guildhall upgrade <id>`. When work finishes, open a rank book and select a contract. A player below the required rank should see the rank requirement.

## Installation

For **Paper 26.4.1** on **Java 25**. Back up your server and stop Paper before a manual update. Replace the previous JAR with `MarkAndMantle-1.2.1.jar` and keep `MarkAndMantle-1.2.1.jar.sig` beside it in `plugins/`. Keep your existing data and configuration. Start Paper and check `/version MarkAndMantle`.

The detached signature covers the exact JAR. The release includes the public key `MarkAndMantle.pem` and `SHA256SUMS`. Keep the public key, source ZIP and checksum file outside the plugin directory.

## Verify the download

Compare the public key’s SHA-256 fingerprint in DER format with a [trusted copy of the Mark & Mantle public key](https://github.com/iruixos/Courier/blob/9c3acd9e72a48994c1e4bde52da1ad06f9e169a1/src/main/resources/com/iruixos/courier/keys/MarkAndMantle.pem). The expected fingerprint is `d94e6cdf07cbcceab7fb0270068cc6a189eb80ac9f10cca0f5da15069d2bd33b`.

```sh
openssl pkey -pubin -in MarkAndMantle.pem -outform DER | openssl dgst -sha256
openssl pkeyutl -verify -rawin -pubin -inkey MarkAndMantle.pem -sigfile MarkAndMantle-1.2.1.jar.sig -in MarkAndMantle-1.2.1.jar
```
