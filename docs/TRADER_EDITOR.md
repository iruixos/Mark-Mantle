# Guild Trader administration

All halls use `plugins/MarkAndMantle/guild-trader.yml`. A player with `markandmantle.admin` or the server console can review and reload the shop. Browser editing is optional and off by default.

## Edit the file directly

1. Keep a copy of the current file. Edit [the offers and exchange settings](../README.md#configure-trader-wares).
2. Run `/mam trader reload`. The plugin checks the whole file and reports the offer count and exchange rates. A rejected reload keeps the active shop. Correct the reported entry and try again.
3. Open a new trader menu and check a purchase. A confirmation opened against the previous shop needs to be reopened. If another administrator has saved or reloaded since your request, check the current shop before retrying.

## Import a share code

1. In the Guild Shop Editor, use **Share** and copy the `/mam trader import <code>` command. For a long shop, paste **all** numbered commands in order, starting with part 1. Starting again at part 1 replaces the previous proposal.
2. Inspect the proposed changes with `/mam trader review [page]`. Check removed IDs, changed prices and exchange rates. A submission does not immediately change the shop.
3. Use `/mam trader confirm <id>` as the sender who opened the review. To discard it, use `/mam trader cancel`. Proposals expire after ten minutes. Disconnecting or losing administrator permission ends a pending review.
4. Confirmation saves the previous file to `guild-trader.yml.bak` and writes the new one. If the file changed meanwhile, start from the latest version and repeat the review. Choose **Reload now** or run `/mam trader reload` later to activate saved offers. The next restart also reads the saved file.

Treat a share code or editor link as a copy of the shop, including comments. Keep private information out of the shop file. Review commands before pasting them into chat or a server console.

## Trader prices and currency exchange

Use one UTF-8 YAML document, up to 256 KiB, with `wares` and an optional `currency-exchange` section. The importer accepts up to 512 offers. IDs use letters, digits, hyphens and underscores and must be unique regardless of case. Quote IDs such as `"yes"` that YAML might read as another type. Each offer has one `item` and a `price`.

```yaml
currency-exchange:
  enabled: true
  diamond-to-emerald: {diamonds: 1, emeralds: 3}
  emerald-to-diamond: {emeralds: 4, diamonds: 1}
wares:
  sea-pickles:
    item: SEA_PICKLE 4
    price: 3
  sponge:
    item: SPONGE 1
    price: {blocks: 2, emeralds: 1, diamond-blocks: 1, diamonds: 3}
```

The sponge costs 19 emeralds **and** 12 diamonds. Mixed payments return change in each currency separately. One block counts as nine units of its own currency. Set `currency-exchange.enabled` to `false` to offer only wares. Review any item that pays out currency alongside the exchange rates. See the [bundled shop](../src/main/resources/guild-trader.yml).

## Optional browser sessions

A compatible Guild Shop Editor is hosted separately. In `config.yml`, set `trader-editor.url` to the editor’s HTTPS root URL without credentials, a query or a fragment. HTTP is accepted only on loopback. Restart Paper after changing the editor settings.

- With `trader-editor.live: false`, `/mam editor` opens the current shop in the browser. Use **Share** to import the changes manually. This mode needs no relay key.
- With `trader-editor.live: true`, the editor root must also serve the compatible relay under `api/mam/`. Set the same private `MAM_EDITOR_KEY` in the relay and Paper service environments. The key accepts 32–128 letters, digits, underscores or hyphens. Keep it out of the browser, repository and YAML. The plugin makes outbound requests and expects the configured endpoint to answer without redirects.
- A live `/mam editor` link is private and valid for ten minutes. Submit once and return to Minecraft for review and confirmation. Expired or consumed links require a fresh session.

Leave the URL empty and live mode off to disable browser sessions. Direct share commands and file reloads remain available. The editor application, relay and any credentials are separate from the plugin distribution.

## Recover a previous shop

Before another confirmation replaces the backup, copy `guild-trader.yml.bak` somewhere safe. Cancel pending edits. Restore the desired copy as `guild-trader.yml` and run `/mam trader reload`. Check the resulting prices at a hall. A saved file and an active shop can differ when an administrator chose **Later**.

[Installation](../INSTALL.md) · [Commands](../README.md#commands-and-permissions)
