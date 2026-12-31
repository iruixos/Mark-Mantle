# Mark & Mantle 1.2.2

![Mark & Mantle 1.2.2 Release](assets/releases/mark-mantle-1.2.2.png)

## A climb through Stonewatch

Start at the trader and work your way up to the map loft. Each desk has a bright label and a banner in its rank colour. The two staircases, gallery loop and green carpet stay clear.

| Rank | Where to look |
| --- | --- |
| [D and C](docs/halls/Stonewatch-DC.png) | D takes the white-bannered bay nearest the trader. C is farther along the same wall under green. |
| [B](docs/halls/Stonewatch-B.png) | Turn left at the first landing. The desk under the blue banner replaces the library corner shelves. Lanterns flank the book. |
| [A](docs/halls/Stonewatch-A.png) | Look for yellow at the front window, facing the gallery at the foot of the loft stairs. The barrel and bunks remain accessible. |
| [S](docs/halls/Stonewatch-S.png) | Follow the loft carpet to the two red banners. The book sits between the map tables, with a seat at either end. |

[Great hall](docs/halls/Stonewatch-great-hall.png) · [Gallery and balcony](docs/halls/Stonewatch-gallery.png) · [Map loft](docs/halls/Stonewatch-map-loft.png)

## Existing servers

The move runs automatically in expanded Stonewatch halls. Keep your halls, books, active hunts and plugin data in place. Custom windows, shutters, roofs and landscaping can stay. No configuration or permission changes are required. Other halls keep their existing book locations.

The plugin backs up the registry as `guild-state.yml.pre-1.2.2.bak`. It checks for conflicts at the stations and their approaches before moving any book. If a player is in the way, it retries automatically. For a custom block or missing support, use `/mam guildhall obstructions <id>` to find the exact coordinates. Resolve the issue and run `/mam guildhall upgrade <id>`. The new lecterns work immediately after the move.

**Upgrading from an older build** · Halls without their upper floors need the [original expansion](docs/GUILD_HALLS.md#existing-worlds), which can clear terrain. A separate fitting repair for 1.2.0 halls may still flag a changed exterior fitting. Check `/mam guildhall list` to see which operation needs attention.

## Installation

For **Paper 26.4.1** on **Java 25**. Back up your server and stop Paper before a manual update. Replace the previous JAR with `MarkAndMantle-1.2.2.jar` and keep `MarkAndMantle-1.2.2.jar.sig` beside it in `plugins/`. Keep your existing data and configuration. Start Paper and check `/version MarkAndMantle`.

The detached signature covers the exact JAR. The release includes the public key `MarkAndMantle.pem` and `SHA256SUMS`. Keep the public key, source ZIP and checksum file outside the plugin directory.

## Verify the download

Compare the public key’s SHA-256 fingerprint in DER format with a [trusted copy of the Mark & Mantle public key](https://github.com/iruixos/Courier/blob/9c3acd9e72a48994c1e4bde52da1ad06f9e169a1/src/main/resources/com/iruixos/courier/keys/MarkAndMantle.pem). The expected fingerprint is `d94e6cdf07cbcceab7fb0270068cc6a189eb80ac9f10cca0f5da15069d2bd33b`.

```sh
openssl pkey -pubin -in MarkAndMantle.pem -outform DER | openssl dgst -sha256
openssl pkeyutl -verify -rawin -pubin -inkey MarkAndMantle.pem -sigfile MarkAndMantle-1.2.2.jar.sig -in MarkAndMantle-1.2.2.jar
```
