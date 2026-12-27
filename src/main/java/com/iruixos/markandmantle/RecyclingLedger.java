package com.iruixos.markandmantle;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import org.bukkit.Material;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/** Each immutable sale also serves as its serial-number redemption record after collection. */
final class RecyclingLedger {
  static final long PRIVATE_MILLIS = 10 * 60_000L;

  record Sale(
      UUID id,
      String hall,
      UUID owner,
      String ownerName,
      long privateUntil,
      RecyclingGear.Quote quote,
      int firstSlot,
      int collected) {
    boolean availableTo(UUID player, long now) {
      return owner.equals(player) || now >= privateUntil;
    }

    int pageSize() {
      return Math.min(RecyclingRates.CHEST_SLOTS, quote.lots().size() - firstSlot);
    }

    boolean taken(int slot) {
      return slot < firstSlot
          || slot < firstSlot + pageSize() && (collected & (1 << (slot - firstSlot))) != 0;
    }

    boolean pageClaimed() {
      return collected == (1 << pageSize()) - 1;
    }

    boolean complete() {
      return pageClaimed() && firstSlot + pageSize() == quote.lots().size();
    }
  }

  private final Path directory;
  private final Set<UUID> redeemed = new HashSet<>();
  private final Map<String, Sale> open = new HashMap<>();
  private final Map<UUID, Sale> byId = new HashMap<>();

  RecyclingLedger(Path directory) throws IOException, InvalidConfigurationException {
    this.directory = DurableFiles.directory(directory);
    try (var files = Files.newDirectoryStream(directory, "*.yml")) {
      for (var file : files) {
        var yaml = new YamlConfiguration();
        yaml.load(file.toFile());
        var id = UUID.fromString(file.getFileName().toString().replaceFirst("\\.yml$", ""));
        if (!file.getFileName().toString().equals(id + ".yml"))
          throw new IOException("Noncanonical recycling sale filename " + file);
        String hall = GuildData.required(yaml, "hall");
        var owner = UUID.fromString(GuildData.required(yaml, "owner"));
        List<UUID> gear =
            GuildData.savedList(yaml, "gear", String.class).stream().map(UUID::fromString).toList();
        var lots = new ArrayList<RecyclingGear.Lot>();
        for (Object raw : yaml.getList("payout", List.of())) {
          if (!(raw instanceof String text)) throw new IOException("Invalid payout in " + file);
          String[] parts = text.split(" ");
          if (parts.length != 2) throw new IOException("Invalid payout in " + file);
          try {
            lots.add(new RecyclingGear.Lot(Material.valueOf(parts[0]), Integer.parseInt(parts[1])));
          } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid payout '" + text + "' in " + file, invalid);
          }
        }
        // Bukkit's numeric getters also narrow doubles and longs. An overflowing
        // collection bitmask could otherwise make already paid slots look unclaimed.
        if (!yaml.isInt("collected")
            || !(yaml.isLong("private-until") || yaml.isInt("private-until")))
          throw new IOException("Invalid collection mask or reservation time in " + file);
        long until = yaml.getLong("private-until");
        int collected = yaml.getInt("collected");
        int first = yaml.getInt("first-slot");
        if (yaml.contains("first-slot") && !yaml.isInt("first-slot")
            || first < 0
            || first >= lots.size()
            || first % RecyclingRates.CHEST_SLOTS != 0
            || until <= 0
            || collected < 0
            || gear.isEmpty()
            || gear.size() > 27
            || gear.stream().anyMatch(serial -> !redeemed.add(serial)))
          throw new IOException("Inconsistent recycling journal " + file);
        var sale =
            new Sale(
                id,
                hall,
                owner,
                yaml.getString("owner-name"),
                until,
                new RecyclingGear.Quote(gear, List.copyOf(lots)),
                first,
                collected);
        if (collected >= (1 << sale.pageSize()) || sale.pageClaimed() && !sale.complete())
          throw new IOException("Inconsistent recycling page in " + file);
        if (!sale.complete()) {
          if (open.put(hall, sale) != null)
            throw new IOException("Two active exchanges at " + hall);
          byId.put(id, sale);
        }
      }
    }
  }

  boolean spent(UUID id) {
    return redeemed.contains(id);
  }

  Sale active(String hall) {
    return open.get(hall);
  }

  Sale sell(String hall, UUID owner, String ownerName, RecyclingGear.Quote quote, long now)
      throws IOException {
    if (open.containsKey(hall))
      throw new IllegalStateException("Collect the payout in this hall first.");
    if (quote.ids().stream().anyMatch(this::spent)
        || new HashSet<>(quote.ids()).size() != quote.ids().size())
      throw new IllegalArgumentException("Some of this gear has already been redeemed.");
    var sale =
        new Sale(UUID.randomUUID(), hall, owner, ownerName, now + PRIVATE_MILLIS, quote, 0, 0);
    write(sale);
    redeemed.addAll(quote.ids());
    open.put(hall, sale);
    byId.put(sale.id(), sale);
    return sale;
  }

  static String kind(int slot) {
    return "recycle-" + slot;
  }

  boolean outstanding(DeliveryJournal.Entry entry) {
    Sale current = byId.get(entry.hunt());
    return current != null && !current.taken(slot(entry, current));
  }

  void acknowledge(DeliveryJournal.Entry entry) throws IOException {
    Sale sale = byId.get(entry.hunt());
    if (sale == null) return;
    int slot = slot(entry, sale);
    if (sale.taken(slot)) return;
    var updated =
        new Sale(
            sale.id(),
            sale.hall(),
            sale.owner(),
            sale.ownerName(),
            sale.privateUntil(),
            sale.quote(),
            sale.firstSlot(),
            sale.collected() | (1 << (slot - sale.firstSlot())));
    if (updated.pageClaimed() && !updated.complete())
      updated =
          new Sale(
              sale.id(),
              sale.hall(),
              sale.owner(),
              sale.ownerName(),
              sale.privateUntil(),
              sale.quote(),
              sale.firstSlot() + sale.pageSize(),
              0);
    write(updated);
    if (updated.complete()) {
      open.remove(sale.hall());
      byId.remove(sale.id());
    } else {
      open.put(sale.hall(), updated);
      byId.put(sale.id(), updated);
    }
  }

  // A clicked stack already has a personal delivery. The claimant can receive it
  // on login even if the station has since served another person.
  void releaseOfflineReservations(
      DeliveryJournal deliveries, java.util.function.Predicate<UUID> offline) throws IOException {
    for (Sale sale : List.copyOf(open.values())) {
      for (int i = sale.firstSlot(); i < sale.firstSlot() + sale.pageSize(); i++) {
        if (sale.taken(i)) continue;
        var claim = deliveries.get(kind(i), sale.id(), sale.owner());
        if (claim != null && offline.test(claim.recipient())) acknowledge(claim);
      }
    }
  }

  private int slot(DeliveryJournal.Entry entry, Sale sale) {
    int slot = Integer.parseInt(entry.kind().substring("recycle-".length()));
    if (!sale.owner().equals(entry.owner())
        || slot < 0
        || slot >= sale.firstSlot() + sale.pageSize())
      throw new IllegalStateException("Invalid recycling reservation " + entry.id());
    return slot;
  }

  private void write(Sale sale) throws IOException {
    var yaml = new YamlConfiguration();
    yaml.set("hall", sale.hall());
    yaml.set("owner", sale.owner().toString());
    yaml.set("owner-name", sale.ownerName());
    yaml.set("private-until", sale.privateUntil());
    yaml.set("gear", sale.quote().ids().stream().map(UUID::toString).toList());
    yaml.set(
        "payout",
        sale.quote().lots().stream()
            .map(lot -> lot.material().name() + " " + lot.amount())
            .toList());
    if (sale.firstSlot() > 0) yaml.set("first-slot", sale.firstSlot());
    yaml.set("collected", sale.collected());
    GuildData.saveYaml(yaml, directory.resolve(sale.id() + ".yml"));
  }
}
