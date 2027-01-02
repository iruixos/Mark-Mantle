package com.iruixos.markandmantle;

import java.io.IOException;
import java.util.*;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/** Persistent rosters, ephemeral consent-based invitations. Active hunts freeze the roster. */
final class Parties {
  private final MarkAndMantle plugin;
  private final GuildData data;
  private final Predicate<UUID> pending;
  private final Set<UUID> changing = new HashSet<>();

  boolean changing(UUID player) {
    return changing.contains(player);
  }

  private final Map<UUID, Invite> invites = new HashMap<>();

  private record Invite(UUID leader, UUID recipient, long expires) {}

  Parties(MarkAndMantle plugin, GuildData data, Predicate<UUID> pending) {
    this.plugin = plugin;
    this.data = data;
    this.pending = pending;
  }

  private int limit() {
    return Math.clamp(plugin.getConfig().getInt("bounties.parties.max-members", 4), 2, 8);
  }

  private long lifetime() {
    return Math.clamp(plugin.getConfig().getInt("bounties.parties.invite-seconds", 120), 15, 600)
        * 1000L;
  }

  private boolean enabled() {
    return plugin.getConfig().getBoolean("bounties.parties.enabled", true);
  }

  boolean busy(UUID player) {
    return data.roster(player).stream()
        .anyMatch(
            id ->
                changing.contains(id)
                    || pending.test(id)
                    || data.hunts.containsKey(id) && !data.hunts.get(id).complete());
  }

  private String name(UUID id) {
    String n = Bukkit.getOfflinePlayer(id).getName();
    return n == null ? id.toString() : n;
  }

  private void tell(Player p, String message) {
    p.sendMessage(Component.text(message, NamedTextColor.GOLD));
  }

  private void fail(Player p, String message) {
    p.sendMessage(Component.text(message, NamedTextColor.RED));
  }

  private Component button(String label, String action) {
    return Component.text("[" + label + "]", NamedTextColor.DARK_GREEN)
        .clickEvent(ClickEvent.runCommand("/mam party " + action));
  }

  private void expire() {
    long now = System.currentTimeMillis();
    invites.values().removeIf(invite -> invite.expires() < now);
  }

  void disconnect(UUID player) {
    invites
        .values()
        .removeIf(invite -> invite.leader().equals(player) || invite.recipient().equals(player));
  }

  private void cancelOutgoingInvites(UUID leader) {
    invites.values().removeIf(invite -> invite.leader().equals(leader));
  }

  void notify(UUID player, String message) {
    for (UUID member : data.roster(player)) {
      Player p = Bukkit.getPlayer(member);
      if (p != null) tell(p, message);
    }
  }

  void open(Player p) {
    expire();
    UUID id = p.getUniqueId(), leader = data.leaderOf(id);
    Set<UUID> roster = data.roster(id);
    boolean locked = busy(id);
    List<Player> candidates =
        enabled() && !locked && id.equals(leader) && roster.size() < limit()
            ? Bukkit.getOnlinePlayers().stream()
                .filter(q -> !q.equals(p) && GuildAccess.mutual(p, q))
                .filter(
                    q ->
                        q.hasPermission(MarkAndMantle.USE_PERMISSION)
                            && data.roster(q.getUniqueId()).size() == 1
                            && !busy(q.getUniqueId()))
                .sorted(Comparator.comparing(Player::getName))
                .limit(70)
                .map(q -> (Player) q)
                .toList()
            : List.of();
    List<Component> pages = new ArrayList<>();
    Component first =
        Component.text("Guild Party\n\n", NamedTextColor.GOLD)
            .append(
                Component.text(
                    roster.size() == 1
                        ? "You are adventuring solo.\n\n"
                        : "Leader: "
                            + name(leader)
                            + "\nMembers: "
                            + roster.size()
                            + "/"
                            + limit()
                            + "\n\n",
                    NamedTextColor.BLACK));
    if (locked)
      first =
          first.append(
              Component.text(
                  "Roster locked during bounty or search.\n\n", NamedTextColor.DARK_RED));
    else if (!enabled())
      first =
          first.append(Component.text("Party invitations are disabled.\n\n", NamedTextColor.BLACK));
    else if (id.equals(leader) && roster.size() < limit() && candidates.isEmpty())
      first =
          first.append(
              Component.text(
                  "No other adventurers are currently available to invite. Return when other players are online to form a guild party.\n\n",
                  NamedTextColor.BLACK));
    if (data.huntFor(id) != null)
      first =
          first.append(
              Component.text(
                  "Your shared hunt is available at its issuing lectern.\n", NamedTextColor.BLACK));
    if (roster.size() > 1 && !locked)
      first =
          first.append(
              button(
                  id.equals(leader) ? "Disband" : "Leave",
                  id.equals(leader) ? "disband" : "leave"));
    pages.add(first);
    if (roster.size() > 1)
      for (UUID member : roster) {
        Component line =
            Component.text(
                name(member)
                    + (member.equals(leader) ? " (Leader)" : "")
                    + "\n"
                    + (GuildAccess.visible(p, Bukkit.getPlayer(member)) ? "Online" : "Offline")
                    + "\n\n",
                NamedTextColor.BLACK);
        if (!locked && id.equals(leader) && !member.equals(id))
          line = line.append(button("Remove " + name(member), "kick " + member));
        pages.add(line);
      }
    for (var entry : invites.entrySet())
      if (entry.getValue().recipient().equals(id)
          && GuildAccess.mutual(p, Bukkit.getPlayer(entry.getValue().leader()))) {
        pages.add(
            Component.text(
                    "Party invitation\n\nFrom " + name(entry.getValue().leader()) + "\n\n",
                    NamedTextColor.BLACK)
                .append(button("Accept", "accept " + entry.getKey()))
                .append(Component.newline())
                .append(button("Decline", "decline " + entry.getKey())));
      }
    if (enabled() && !locked && id.equals(leader) && roster.size() < limit()) {
      for (Player candidate : candidates) {
        if (pages.size() >= 95) break;
        pages.add(
            Component.text(
                    "Invite adventurer\n\n" + candidate.getName() + "\n\n", NamedTextColor.BLACK)
                .append(
                    button("Invite " + candidate.getName(), "invite " + candidate.getUniqueId())));
      }
    }
    var chapters = new ArrayList<Component>();
    chapters.add(pages.getFirst());
    for (int i = 1; i < pages.size(); i += 3)
      chapters.add(GuildDialogs.combine(pages.subList(i, Math.min(i + 3, pages.size()))));
    GuildDialogs.show(
        p,
        "Guild Party",
        chapters,
        true,
        plugin.canReturnToBoard(p)
            ? List.of(GuildDialogs.command("Back to bounty board", "/mam bounty board"))
            : List.of());
  }

  private void change(Player player, UUID leader, Set<UUID> next, Runnable committed) {
    Set<UUID> previous = Set.copyOf(data.roster(leader));
    var affected = new HashSet<>(previous);
    affected.addAll(next);
    if (!Collections.disjoint(affected, changing)) {
      fail(player, "The guild is recording a roster change.");
      return;
    }
    changing.addAll(affected);
    data.submit(
        staged -> {
          if (!staged.roster(leader).equals(previous))
            throw new IOException("The roster changed before the party could be saved");
          staged.setParty(leader, next);
        },
        () -> {
          changing.removeAll(affected);
          committed.run();
        },
        failure -> {
          changing.removeAll(affected);
          plugin.getLogger().warning("Party save failed: " + failure.getMessage());
          fail(player, "The guild could not save the party. Try again.");
        });
  }

  void command(Player p, String[] args) {
    expire();
    UUID id = p.getUniqueId(), leader = data.leaderOf(id);
    Set<UUID> roster = data.roster(id);
    String action = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
    try {
      switch (action) {
        case "status", "menu" -> {
          if (args.length > 1) {
            fail(p, "Use /mam party " + action + ".");
            return;
          }
          open(p);
        }
        case "invite" -> {
          if (!enabled()) {
            fail(p, "Party invitations are disabled.");
            return;
          }
          if (args.length != 2) {
            fail(p, "Choose an online player.");
            return;
          }
          Player target = MarkAndMantle.onlinePlayer(args[1]);
          if (!GuildAccess.mutual(p, target)
              || target.equals(p)
              || !target.hasPermission(MarkAndMantle.USE_PERMISSION)) {
            fail(p, "That adventurer is unavailable.");
            return;
          }
          UUID other = target.getUniqueId();
          if (!leader.equals(id)
              || busy(id)
              || roster.size() >= limit()
              || data.roster(other).size() != 1
              || busy(other)) {
            fail(p, "Only an idle party leader may invite an available solo player.");
            return;
          }
          if (invites.values().stream()
              .anyMatch(i -> i.leader().equals(id) && i.recipient().equals(other))) {
            fail(p, "An invitation is already pending.");
            return;
          }
          // At most one pending invitation per recipient; don't replace another leader's
          // invitation.
          if (invites.values().stream().anyMatch(i -> i.recipient().equals(other))) {
            fail(p, "That player already has an invitation.");
            return;
          }
          UUID token = UUID.randomUUID();
          invites.put(token, new Invite(id, other, System.currentTimeMillis() + lifetime()));
          tell(p, "Invitation sent to " + target.getName() + ".");
          target.sendMessage(
              Component.text(p.getName() + " invited you to a guild party. ", NamedTextColor.GOLD)
                  .append(button("Accept", "accept " + token))
                  .append(Component.space())
                  .append(button("Decline", "decline " + token)));
        }
        case "accept", "decline" -> {
          if (args.length != 2) {
            fail(p, "Open the Guild Party menu to answer invitations.");
            return;
          }
          UUID token = UUID.fromString(args[1]);
          Invite invite = invites.get(token);
          if (invite == null || !invite.recipient().equals(id)) {
            fail(p, "Invitation expired or invalid.");
            return;
          }
          if (action.equals("decline")) {
            invites.remove(token);
            tell(p, "Invitation declined.");
            return;
          }
          UUID host = invite.leader();
          var members = new HashSet<>(data.roster(host));
          Player hostPlayer = Bukkit.getPlayer(host);
          if (!enabled()
              || !GuildAccess.mutual(p, hostPlayer)
              || !hostPlayer.hasPermission(MarkAndMantle.USE_PERMISSION)
              || !data.leaderOf(host).equals(host)
              || busy(host)
              || busy(id)
              || roster.size() != 1
              || members.size() >= limit()) {
            invites.remove(token);
            fail(p, "That party is no longer available.");
            return;
          }
          members.add(id);
          change(
              p,
              host,
              members,
              () -> {
                invites.remove(token);
                cancelOutgoingInvites(id);
                notify(host, p.getName() + " joined the guild party.");
              });
        }
        case "leave", "disband", "kick" -> {
          if (args.length != (action.equals("kick") ? 2 : 1)) {
            fail(p, "Use /mam party " + action + (action.equals("kick") ? " <member>" : "") + ".");
            return;
          }
          if (roster.size() == 1) {
            fail(p, "You are not in a party.");
            return;
          }
          if (busy(id)) {
            fail(p, "The roster is locked during an active bounty or search.");
            return;
          }
          if (action.equals("leave") && id.equals(leader)) {
            fail(p, "The leader must disband the party.");
            return;
          }
          if (!action.equals("leave") && !id.equals(leader)) {
            fail(p, "Only the leader may do that.");
            return;
          }
          Set<UUID> remaining = new HashSet<>(roster);
          if (action.equals("disband")) remaining.clear();
          else if (action.equals("leave")) remaining.remove(id);
          else {
            UUID member = UUID.fromString(args[1]);
            if (member.equals(leader) || !remaining.remove(member)) {
              fail(p, "Invalid party member.");
              return;
            }
          }
          change(
              p,
              leader,
              remaining,
              () -> {
                if (remaining.size() < 2) cancelOutgoingInvites(leader);
                for (UUID old : roster) {
                  Player member = Bukkit.getPlayer(old);
                  if (member != null) tell(member, "Guild party roster updated.");
                }
              });
        }
        default -> fail(p, "Use /mam party to open the Guild Party menu.");
      }
    } catch (IllegalArgumentException invalid) {
      fail(p, "Invalid or outdated party action.");
    }
  }
}
