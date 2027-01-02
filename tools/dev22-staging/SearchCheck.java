package com.iruixos.markandmantle;

import java.nio.file.Path;
import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.Material;
import static com.iruixos.markandmantle.FixtureServer.*;
import static com.iruixos.markandmantle.GuildData.*;

final class SearchCheck {
    private final FixtureServer server;
    private final MarkAndMantle plugin;
    private final GuildData guild;
    private final Map<UUID, Hunt> pending = new HashMap<>();
    private final Map<UUID, Integer> finished = new HashMap<>();
    private final BountyStructures structures;
    private final Parties parties;
    private final Map<UUID,String> invitations = new HashMap<>();
    private final Contract contract = new Contract("Fixture", "Clue", EntityType.HUSK,
            List.of(new Prize(Material.EMERALD, 1)), new CombatLoadout(null,null,null,null,Map.of()),
            "frontier/fixture", List.of(), 1, 2);

    private SearchCheck() throws Exception {
        server = new FixtureServer();
        plugin = new MarkAndMantle();
        var config = plugin.getConfig();
        String key = "bounties.structures.";
        config.set(key + "barrel-loot.enabled", false);
        config.set(key + "max-pending-searches", 2);
        config.set(key + "show-progress-bar", false);
        config.set(key + "debug.console", false);
        config.set(key + "debug.operators", false);
        guild = new GuildData(Path.of(".","guild-state.yml"), Map.of());
        structures = new BountyStructures(plugin, guild);
        parties = new Parties(plugin, guild, pending::containsKey);
    }

    private Player player() {
        UUID id = UUID.randomUUID();
        var player = stub(Player.class, (name, args) -> switch (name) {
            case "getUniqueId" -> id;
            case "getName" -> id.toString();
            case "hasPermission", "isOnline", "canSee" -> true;
            case "isDead" -> false;
            case "getGameMode" -> org.bukkit.GameMode.SURVIVAL;
            case "sendMessage" -> {
                if (args[0] instanceof Component message) {
                    for (var child : message.children()) {
                        var click = child.clickEvent();
                        if (click != null && click.payload() instanceof ClickEvent.Payload.Text payload
                                && payload.value().startsWith("/mam party accept ")) {
                            invitations.put(id, payload.value().substring("/mam party accept ".length()));
                        }
                    }
                }
                yield null;
            }
            default -> unexpected(name);
        });
        server.players.put(id, player);
        return player;
    }

    private Hunt start(UUID leader, int origin) {
        var hunt = new Hunt(UUID.randomUUID(), "fixture", Rank.A, contract, origin, origin, 60, -1,
                null, null, null, false, false);
        pending.put(leader, hunt);
        structures.select(leader, server.world, hunt, 300, 700, 1000, false, () -> pending.containsKey(leader),
                point -> {
                    check(point == null, "missing/cancelled terrain must fall back");
                    pending.remove(leader);
                    finished.merge(hunt.id(), 1, Integer::sum);
                });
        return hunt;
    }

    private void run() throws Exception {
        Player first = player(), firstMate = player(), second = player(), secondMate = player();
        var one = Set.of(first.getUniqueId(), firstMate.getUniqueId());
        var two = Set.of(second.getUniqueId(), secondMate.getUniqueId());
        parties.command(first, new String[]{"invite", firstMate.getUniqueId().toString()});
        parties.command(second, new String[]{"invite", secondMate.getUniqueId().toString()});
        check(invitations.size() == 2, "each recipient receives an actionable invitation");
        parties.command(secondMate, new String[]{"accept", invitations.get(firstMate.getUniqueId())});
        check(guild.roster(secondMate.getUniqueId()).size() == 1, "foreign invitation must be rejected");
        parties.command(secondMate, new String[]{"accept", invitations.get(secondMate.getUniqueId())});
        parties.command(firstMate, new String[]{"accept", invitations.get(firstMate.getUniqueId())});
        check(guild.roster(first.getUniqueId()).equals(one) && guild.roster(second.getUniqueId()).equals(two),
                "two independent invitations must form disjoint parties");
        Hunt a = start(first.getUniqueId(), 0), b = start(second.getUniqueId(), 10000);
        UUID third = player().getUniqueId();
        Hunt excess = start(third, 20000);
        check(!structures.pending(excess) && finished.get(excess.id()) == 1, "queue overflow must fall back once");
        check(structures.pending(a) && structures.pending(b), "both A-rank searches queued");
        for (Player member : List.of(firstMate, secondMate)) {
            check(parties.busy(member.getUniqueId()), "member must inherit pending lock");
            parties.command(member, new String[]{"leave"});
        }
        check(guild.roster(firstMate.getUniqueId()).equals(one) && guild.roster(secondMate.getUniqueId()).equals(two),
                "leave during overlapping searches must preserve both parties");
        server.tps = 12;
        server.tick();
        check(server.probes.isEmpty(), "low TPS must pause both searches");
        server.tps = 20;
        server.tick();
        check(server.probes.size() == 1, "only first search should request terrain");
        var stale = server.probes.values().iterator().next();
        pending.remove(first.getUniqueId());
        server.tick();
        check(finished.get(a.id()) == 1 && structures.pending(b) && server.probes.size() == 2,
                "second party must acquire queue on first party cancellation");
        stale.complete(null);
        server.tick();
        check(!structures.pending(a) && structures.pending(b) && finished.get(a.id()) == 1,
                "late completion must leave other party's search intact");
        for (int tick = 0; tick < 400 && structures.pending(b); tick++) {
            server.probes.values().forEach(future -> future.complete(null));
            server.tick();
        }
        check(finished.get(b.id()) == 1 && !structures.pending(b), "second search exhausts absent chunks independently");
        check(!parties.busy(firstMate.getUniqueId()) && !parties.busy(secondMate.getUniqueId()), "pending locks released");
        var reopened = new GuildData(Path.of(".","guild-state.yml"), Map.of());
        for (UUID member : one) check(reopened.roster(member).equals(one), "first roster after reopen");
        for (UUID member : two) check(reopened.roster(member).equals(two), "second roster after reopen");
        for (UUID member : server.players.keySet()) check(reopened.huntFor(member) == null
                && reopened.cooldownRemaining(member, Rank.A, System.currentTimeMillis()) == 0, "failed survey charged member");
        System.out.println("PASS two overlapping two-player surveys, queue cap, low-TPS pause, roster locks, "
                + "cancel and late chunk completion, missing-terrain fallback and roster reload (" + server.tick + " fixture ticks)");
    }

    public static void main(String[] args) throws Exception { new SearchCheck().run(); }
}
