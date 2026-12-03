package com.iruixos.markandmantle;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;
import org.bukkit.Material;
import org.bukkit.block.BlockType;
import static com.iruixos.markandmantle.FixtureServer.*;

/** Run only against the current release, after the historical plugin has generated and saved its halls. */
final class RecyclingHallUpgrade {
    private final BoardWorld world;
    private final GearRecycler recycler;

    RecyclingHallUpgrade(BoardWorld world, GuildData guild, MarkAndMantle plugin) throws Exception {
        this.world = world;
        var types = Material.class.getDeclaredField("blockType");
        types.setAccessible(true);
        for (Material floor : List.of(Material.SPRUCE_PLANKS,Material.MANGROVE_PLANKS,Material.ACACIA_PLANKS,
                Material.TERRACOTTA,Material.CUT_SANDSTONE)) {
            types.set(floor, (Supplier<?>)() -> stub(BlockType.class,(m,a)->m.equals("isSolid") || m.equals("isOccluding")));
        }
        Path folder = Path.of("recycling");
        var issuer = new RecyclingGear(folder);
        var ledger = new RecyclingLedger(folder.resolve("exchanges"));
        var deliveries = new DeliveryJournal(Path.of("deliveries"));
        recycler = new GearRecycler(plugin,guild,issuer,null,ledger,deliveries,new RecyclingStations(plugin,ledger,folder),
                RecyclingRates.load(plugin), ignored -> 0L);
        WillowmereCheck.field("recycler").set(plugin,recycler);
        recycler.start();
        int writes = world.writes;
        world.repeating.getLast().run();
        check(world.writes == writes + 3 * guild.halls.size(),"upgrade wrote exactly the station chest, button and sign per hall");
        guild.halls.values().forEach(this::verify);
        System.out.println("PASS six previously built, edited halls gained only the three wall fixtures");
    }

    void verify(GuildData.Hall hall) {
        var spot = RecyclingStations.Spot.at(hall,0);
        check(spot.owns(spot.chest(world.world)) && recycler.stations.isButton(spot.button(world.world))
                        && spot.ownsSign(world.block(spot.sign())),
                "missing station at "+hall.id());
    }
}
