package com.iruixos.markandmantle;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Material;

/** Run on the RC12 JAR before the current fixture opens the same gear key and exchange directory. */
public final class Rc12RecyclingSeed {
    public static void main(String[] args) throws Exception {
        new BoardWorld();
        var folder = Path.of("recycling");
        var issuer = new RecyclingGear(folder);
        var item = new RecyclingCheck.Stack(Material.NETHERITE_AXE, 1);
        item.levels = 5;
        issuer.issue(item, RecyclingGear.Tier.EPIC, UUID.randomUUID());
        Files.write(Path.of("rc12-gear.bin"), item.serializeAsBytes());
        var ledger = new RecyclingLedger(folder.resolve("exchanges"));
        var quote = issuer.quote(List.of(item), ledger::spent, RecyclingRates.load(new MarkAndMantle()));
        var owner = UUID.randomUUID();
        var sale = ledger.sell("old-hall", owner, "OldHunter", quote, System.currentTimeMillis());
        ledger.acknowledge(new DeliveryJournal.Entry(UUID.randomUUID(), 1L, RecyclingLedger.kind(0), sale.id(), owner,
                owner, List.of(), 0, Set.of(), Map.of(), false));
        System.out.println("RC12 wrote a signed five-level item and a partially collected receipt");
    }
}
