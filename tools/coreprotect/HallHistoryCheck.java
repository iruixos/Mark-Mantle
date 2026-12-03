package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Rank;
import java.sql.Statement;
import net.coreprotect.config.ConfigHandler;
import net.coreprotect.consumer.Consumer;
import static com.iruixos.markandmantle.FixtureServer.check;

/** Step the same Willowmere recovery that runs when an older hall loads. */
final class HallHistoryCheck {
    static void run(BoardWorld world, Statement sql) throws Exception {
        var old = WillowmereCheck.hall(HallBuilder.Facing.NORTH).withBoardVersion(1);
        var data = WillowmereCheck.reload();
        data.addHall(old);
        WillowmereCheck.populate(world, old);
        int setupWrites = world.writes;
        int setupSaves = world.saves;
        var board = old.lectern(Rank.B);
        String table = ConfigHandler.prefix + "block";
        sql.executeUpdate("INSERT INTO " + table + "(wid,action,x,y,z) VALUES(1,1," +
                board.x() + "," + board.y() + "," + board.z() + ")");
        Consumer.consumer_id.put(0, new Integer[]{1,1});
        world.afterSave = () -> Consumer.consumer_id.put(1, new Integer[]{2,2});
        var plugin = WillowmereCheck.start(data);
        world.afterSave = () -> {};
        check(world.writes > setupWrites && world.saves > setupSaves && data.halls.get(old.id()).boardVersion() == 2
                        && WillowmereCheck.reload().halls.get(old.id()).boardVersion() == 2,
                "placement history or busy logging queue blocked Willowmere migration");
        check(WillowmereCheck.station(plugin, world, data.halls.get(old.id()).lectern(Rank.B)) != null,
                "upgraded board not registered");
        check(world.delayed.isEmpty() && world.fromWorker.isEmpty(), "history scheduled an automatic retry");
        Consumer.consumer_id.put(0, new Integer[]{0,0});
        Consumer.consumer_id.put(1, new Integer[]{0,0});
        System.out.println("PASS Willowmere boards upgrade with a recorded placement, a busy queue and a queue change during save");
    }
}
