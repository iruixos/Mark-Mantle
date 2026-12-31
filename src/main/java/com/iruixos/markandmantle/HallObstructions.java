package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Hall;
import com.iruixos.markandmantle.GuildData.Point;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.command.CommandSender;

/** A detached survey result, never an authorization to remove a block. */
final class HallObstructions extends IOException {
  private static final int PAGE = 6;

  record Entry(
      Point point, String current, String needed, String reason, boolean temporary, String state) {
    static Entry block(Point point, BlockData actual, BlockData desired, String reason) {
      boolean light = actual.getMaterial() == Material.LIGHT;
      return new Entry(
          point,
          actual.getMaterial().name(),
          desired.getMaterial().name(),
          light ? "temporary light" : reason,
          light,
          actual.getAsString());
    }

    static Entry entity(Point point, String type, BlockData desired) {
      return new Entry(
          point, type, desired.getMaterial().name(), "occupied by an entity", true, "");
    }

    static Entry changed(Point p, BlockData actual, BlockData desired, String expected) {
      return block(
          p,
          actual,
          desired,
          expected == null ? "changed since survey" : "changed since survey, expected " + expected);
    }

    String label() {
      return current + " at " + HallSiteChecks.coordinates(point.x(), point.y(), point.z());
    }
  }

  record Report(
      String id,
      String layout,
      String world,
      java.util.UUID worldId,
      Instant surveyed,
      List<Entry> entries) {
    Report {
      if (!Hall.validId(id) || entries.isEmpty())
        throw new IllegalArgumentException("Invalid hall report");
      entries =
          entries.stream()
              .sorted(
                  Comparator.comparing(Entry::temporary)
                      .thenComparingInt(e -> e.point().x())
                      .thenComparingInt(e -> e.point().y())
                      .thenComparingInt(e -> e.point().z())
                      .thenComparing(Entry::current))
              .toList();
    }

    boolean automatic() {
      return entries.getFirst().temporary();
    }

    String command() {
      return "/mam guildhall obstructions " + id;
    }

    String summary() {
      int size = entries.size();
      return size
          + (size == 1 ? " obstruction. " : " obstructions including ")
          + entries.getFirst().label()
          + ". See "
          + command()
          + ".";
    }

    String fileName() {
      return id + ".obstructions.txt";
    }

    int pages() {
      return (entries.size() + PAGE - 1) / PAGE;
    }

    void show(CommandSender sender, int page) {
      if (page < 1 || page > pages()) {
        sender.sendMessage(
            Component.text("Choose a page from 1 to " + pages() + ".", NamedTextColor.RED));
        return;
      }
      sender.sendMessage(
          Component.text(
              id
                  + " · "
                  + layout
                  + " · "
                  + world
                  + " · "
                  + entries.size()
                  + " found · page "
                  + page
                  + "/"
                  + pages(),
              NamedTextColor.GOLD));
      sender.sendMessage(
          Component.text("Surveyed " + surveyed + " · X, Y, Z", NamedTextColor.GRAY));
      int from = (page - 1) * PAGE;
      for (int i = from; i < Math.min(entries.size(), from + PAGE); i++) {
        var row = entries.get(i);
        sender.sendMessage(
            Component.text(
                    (i + 1) + ". " + row.label(),
                    row.temporary() ? NamedTextColor.YELLOW : NamedTextColor.WHITE)
                .append(
                    Component.text(
                        " → " + row.needed() + " · " + row.reason(), NamedTextColor.GRAY)));
      }
      if (!(sender instanceof org.bukkit.entity.Player)) {
        String next = page < pages() ? "Next page · " + command() + " " + (page + 1) + " · " : "";
        sender.sendMessage(Component.text(next + "Refresh · " + command() + " scan"));
        return;
      }
      var links = Component.text();
      if (page > 1) links.append(link("Previous", Integer.toString(page - 1)));
      if (page < pages()) links.append(link("Next", Integer.toString(page + 1)));
      sender.sendMessage(links.append(link("Rescan", "scan")).build());
    }

    private Component link(String text, String suffix) {
      String cmd = command() + " " + suffix;
      return Component.text("[" + text + "] ", NamedTextColor.AQUA)
          .clickEvent(ClickEvent.runCommand(cmd))
          .hoverEvent(Component.text(cmd));
    }

    String text() {
      var lines =
          new StringBuilder("Mark & Mantle · Guild hall expansion survey\n")
              .append("Hall ")
              .append(id)
              .append(" · ")
              .append(layout)
              .append('\n')
              .append("World ")
              .append(world)
              .append(" (")
              .append(worldId)
              .append(")\n")
              .append("Surveyed ")
              .append(surveyed)
              .append(" · ")
              .append(entries.size())
              .append(" found\n")
              .append(
                  "Snapshot only. Check the site and protect stored items before making changes.\n")
              .append("Refresh with ")
              .append(command())
              .append(" scan\n")
              .append(
                  "For a paused expansion, resolve the conflicts and retry with /mam guildhall"
                      + " upgrade ")
              .append(id)
              .append("\n\n")
              .append("X\tY\tZ\tFound\tPlan\tReason\tResolution\tBlock state\n");
      for (var e : entries) {
        Point p = e.point();
        lines
            .append(p.x())
            .append('\t')
            .append(p.y())
            .append('\t')
            .append(p.z())
            .append('\t')
            .append(e.current())
            .append('\t')
            .append(e.needed())
            .append('\t')
            .append(e.reason())
            .append(e.temporary() ? "\tTemporary\t" : "\tReview\t")
            .append(e.state())
            .append('\n');
      }
      return lines.toString();
    }

    // Reports are disposable. A failed export must never poison the terrain journal.
    void save(Path path) throws IOException {
      Path temp = Files.createTempFile(path.getParent(), ".survey-", ".tmp");
      try {
        Files.writeString(temp, text());
        Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
      } finally {
        Files.deleteIfExists(temp);
      }
    }
  }

  final Report report;

  HallObstructions(World world, Hall hall, List<Entry> conflicts) {
    this(
        new Report(
            hall.id(),
            hall.layout().id,
            world.getName(),
            hall.world(),
            Instant.now().truncatedTo(ChronoUnit.SECONDS),
            conflicts));
  }

  private HallObstructions(Report report) {
    super(report.summary());
    this.report = report;
  }
}
