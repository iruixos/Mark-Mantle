# Mark & Mantle 1.2.3

![Mark & Mantle 1.2.3 Release](assets/releases/mark-mantle-1.2.3.png)

**Security update for Paper 26.4.1 and Java 25.** Tested on Paper build 88.

## Changes

- Traders, recycling stations, rewards and party actions check current permissions and player state. A pending hall change checks admin access before saving its first instruction. Recovery of an existing journal can still finish after a disconnect.
- Party invitations require mutual visibility. Player suggestions respect hidden players. Operators with an explicit denial of `markandmantle.admin` no longer receive structure debug or loot recovery messages.
- Automatic bounty sites and reward chests check the world border and protected spawn area. Trader access stops if an installed WorldGuard is unavailable.
- The recycler checks saved item records before handing them to Paper. Trader imports limit offer IDs to 128 characters and item descriptions to 1,024 characters, with no control characters.

Keep all hall journals and deposit files during the update. If you use the browser editor, review any unusually long offer IDs or item entries before importing.

## Manual update

1. Stop Paper and back up the worlds, player data, plugin data and current JAR together.
2. Verify `MarkAndMantle-1.2.3.jar` and its signature. Replace the previous Mark & Mantle JAR and keep `MarkAndMantle-1.2.3.jar.sig` beside the new JAR in `plugins/`. Keep the existing data folder.
3. Restart Paper and check for `MarkAndMantle v1.2.3` in the console. Review any protection or recovery warnings before players join.

## Verify the download

Compare the SHA-256 fingerprint with a [trusted copy of the Mark & Mantle public key](https://github.com/iruixos/Courier/blob/9c3acd9e72a48994c1e4bde52da1ad06f9e169a1/src/main/resources/com/iruixos/courier/keys/MarkAndMantle.pem). The expected fingerprint of the DER key is `d94e6cdf07cbcceab7fb0270068cc6a189eb80ac9f10cca0f5da15069d2bd33b`. Use OpenSSL 3 for these checks.

```sh
openssl pkey -pubin -in MarkAndMantle.pem -outform DER | openssl dgst -sha256
openssl pkeyutl -verify -rawin -pubin -inkey MarkAndMantle.pem -sigfile MarkAndMantle-1.2.3.jar.sig -in MarkAndMantle-1.2.3.jar
```
