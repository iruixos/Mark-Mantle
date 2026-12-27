package com.iruixos.markandmantle;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/** One atomic file per entitlement. A player save returning normally is not an acknowledgement. */
final class DeliveryJournal {
    record Entry(UUID id, long sequence, String kind, UUID hunt, UUID owner, UUID recipient, List<ItemStack> items, int xp,
                 Set<Material> papers, Map<Material, ItemStack> souvenirs, boolean paperworkBonus) {
        boolean seen(Player p) {
            return p.getPersistentDataContainer().has(MarkAndMantle.guildKey("delivery-" + id), PersistentDataType.BYTE);
        }

        void mark(Player p) {
            p.getPersistentDataContainer().set(MarkAndMantle.guildKey("delivery-" + id), PersistentDataType.BYTE, (byte) 1);
            if (kind.startsWith("milestone-")) {
                p.getPersistentDataContainer().set(MarkAndMantle.guildKey(kind), PersistentDataType.BYTE, (byte) 1);
            }
        }

        void unmark(Player p) {
            p.getPersistentDataContainer().remove(MarkAndMantle.guildKey("delivery-" + id));
        }

        ItemStack paper(ItemStack item) {
            if (item == null || !papers.contains(item.getType()) || !item.hasItemMeta()) return item;
            String tag = item.getItemMeta().getPersistentDataContainer()
                    .get(MarkAndMantle.guildKey("paperwork"), PersistentDataType.STRING);
            if (!hunt.toString().equals(tag)) return item;
            ItemStack souvenir = souvenirs.get(item.getType());
            return souvenir == null ? null : souvenir.asQuantity(item.getAmount());
        }
    }

    private final Path directory;
    private final Supplier<Path> playerDirectory;
    private long sequence;
    private RecyclingLedger recycling;
    private BountyLoot equipment;
    private RecyclingGear issuer;

    void recycling(RecyclingLedger ledger, BountyLoot equipment, RecyclingGear issuer) {
        this.recycling = ledger;
        this.equipment = equipment;
        this.issuer = issuer;
    }

    List<ItemStack> issuedGear(UUID hunt, UUID owner, List<ItemStack> items) {
        if (equipment == null) return items;
        var result = new ArrayList<ItemStack>(items.size());
        for (int i = 0; i < items.size(); i++) result.add(equipment.authenticateSaved(items.get(i), hunt, owner, i));
        return result;
    }

    private List<ItemStack> deliverable(Entry entry) {
        if (equipment == null) return entry.items();
        if (entry.kind().equals("gear")) return issuedGear(entry.hunt(), entry.owner(), entry.items());
        boolean payout = entry.kind().equals("payout");
        if (!payout && !entry.kind().startsWith("milestone-")) return entry.items();
        // Older mixed receipts contain ordinary, metadata-free contract prizes followed by saved guild gear.
        var items = new ArrayList<ItemStack>();
        int gearIndex = 0;
        for (int i = 0; i < entry.items().size(); i++) {
            ItemStack item = entry.items().get(i);
            if (payout && item.hasItemMeta()) {
                items.add(equipment.authenticateSaved(item, entry.hunt(), entry.owner(), gearIndex++));
            } else if (RecyclingGear.fixedEquipment(item.getType())) {
                for (int n = 0; n < item.getAmount(); n++) items.add(issuer.fixed(item, entry.id() + "/" + i + "/" + n));
            } else items.add(item);
        }
        return items;
    }
    private final Map<UUID, Entry> entries = new HashMap<>();
    private final Map<UUID, Set<UUID>> byRecipient = new HashMap<>();

    DeliveryJournal(Path directory) throws IOException, InvalidConfigurationException {
        this(directory, () -> Bukkit.getServer().getLevelDirectory().resolve("players/data"));
    }

    DeliveryJournal(Path directory, Supplier<Path> playerDirectory) throws IOException, InvalidConfigurationException {
        this.directory = DurableFiles.directory(directory);
        this.playerDirectory = playerDirectory;
        try (var files = Files.newDirectoryStream(directory, "*.yml")) {
            for (Path file : files) {
                try {
                    var yaml = new YamlConfiguration();
                    DurableFiles.syncFile(file); // Seal reservations inherited from older writers.
                    yaml.load(file.toFile());
                    UUID owner = UUID.fromString(yaml.getString("owner"));
                    UUID recipient = UUID.fromString(yaml.getString("recipient"));
                    UUID hunt = yaml.contains("hunt") ? UUID.fromString(yaml.getString("hunt")) : null;
                    String kind = GuildData.required(yaml, "kind");
                    UUID id = id(kind, hunt, owner);
                    if (!file.getFileName().toString().equals(id + ".yml") || !yaml.isList("items") || !yaml.isInt("xp"))
                        throw new IllegalArgumentException("Invalid identity or payout");
                    var items = new ArrayList<ItemStack>();
                    for (Object raw : yaml.getList("items")) {
                        if (!(raw instanceof ItemStack item) || item.isEmpty()) throw new IllegalArgumentException("Invalid item");
                        items.add(item);
                    }
                    var papers = new HashSet<Material>();
                    var souvenirs = new HashMap<Material, ItemStack>();
                    for (String type : GuildData.savedList(yaml, "papers", String.class)) {
                        Material material = Material.valueOf(type);
                        papers.add(material);
                    }
                    if (!papers.isEmpty() && hunt == null) throw new IllegalArgumentException("Paperwork requires a hunt");
                    var returned = GuildData.optionalSection(yaml, "souvenirs");
                    if (returned != null) for (String type : returned.getKeys(false)) {
                        Material material = Material.valueOf(type);
                        ItemStack item = returned.getItemStack(type);
                        if (!papers.contains(material) || item == null || item.isEmpty())
                            throw new IllegalArgumentException("Invalid paperwork souvenir " + type);
                        souvenirs.put(material, item);
                    }
                    index(new Entry(id, yaml.getLong("sequence"), kind, hunt, owner, recipient, List.copyOf(items), yaml.getInt("xp"),
                            Set.copyOf(papers), Map.copyOf(souvenirs), yaml.getBoolean("paperwork-bonus")));
                } catch (RuntimeException | InvalidConfigurationException ex) {
                    throw new IOException("Invalid reward delivery " + file, ex);
                }
            }
        }
    }

    private static UUID id(String kind, UUID hunt, UUID owner) {
        return UUID.nameUUIDFromBytes((owner + "/" + hunt + "/" + kind).getBytes(StandardCharsets.UTF_8));
    }

    Entry get(String kind, UUID hunt, UUID owner) {
        return entries.get(id(kind, hunt, owner));
    }

    Collection<Entry> pending(UUID recipient) {
        return byRecipient.getOrDefault(recipient, Set.of()).stream().map(entries::get)
                .sorted(java.util.Comparator.comparingLong(Entry::sequence)).toList();
    }

    private void index(Entry entry) {
        sequence = Math.max(sequence, entry.sequence());
        entries.put(entry.id(), entry);
        byRecipient.computeIfAbsent(entry.recipient(), ignored -> new HashSet<>()).add(entry.id());
    }

    Entry stage(Player recipient, String kind, UUID hunt, UUID owner, List<ItemStack> items, int xp) throws IOException {
        return stage(recipient, kind, hunt, owner, items, xp, Set.of(), Map.of(), false);
    }

    Entry stage(Player recipient, String kind, UUID hunt, UUID owner, List<ItemStack> items, int xp,
                Set<Material> papers, Map<Material, ItemStack> souvenirs, boolean paperworkBonus) throws IOException {
        return publish(propose(recipient, kind, hunt, owner, items, xp, papers, souvenirs, paperworkBonus));
    }

    Entry propose(Player recipient, String kind, UUID hunt, UUID owner, List<ItemStack> items, int xp,
                  Set<Material> papers, Map<Material, ItemStack> souvenirs, boolean paperworkBonus) throws IOException {
        UUID id = id(kind, hunt, owner);
        Entry previous = entries.get(id);
        if (previous != null) {
            if (!previous.recipient().equals(recipient.getUniqueId())) throw new IOException("Equipment reserved for another hunter");
            return previous;
        }
        return new Entry(id, ++sequence, kind, hunt, owner, recipient.getUniqueId(), items.stream().map(ItemStack::clone).toList(),
                xp, Set.copyOf(papers), Map.copyOf(souvenirs), paperworkBonus);
    }

    Entry updatePayoutPapers(Entry previous, Player recipient, Set<Material> papers,
                            Map<Material, ItemStack> souvenirs, boolean bonus) throws IOException {
        return publish(proposePapers(previous, recipient, papers, souvenirs, bonus));
    }

    Entry proposePapers(Entry previous, Player recipient, Set<Material> papers,
                        Map<Material, ItemStack> souvenirs, boolean bonus) {
        if (!previous.kind().equals("payout") || entries.get(previous.id()) != previous
                || !previous.recipient().equals(recipient.getUniqueId()) || previous.seen(recipient))
            throw new IllegalStateException("Only an unconsumed payout can change its paperwork");
        if (papers.equals(previous.papers()) && souvenirs.equals(previous.souvenirs()) && bonus == previous.paperworkBonus())
            return previous;
        return new Entry(previous.id(), previous.sequence(), previous.kind(), previous.hunt(), previous.owner(),
                previous.recipient(), previous.items(), previous.xp(), Set.copyOf(papers), Map.copyOf(souvenirs), bonus);
    }

    private YamlConfiguration configuration(Entry entry) {
        var yaml = new YamlConfiguration();
        yaml.set("sequence", entry.sequence());
        yaml.set("kind", entry.kind());
        yaml.set("hunt", entry.hunt() == null ? null : entry.hunt().toString());
        yaml.set("owner", entry.owner().toString());
        yaml.set("recipient", entry.recipient().toString());
        yaml.set("items", entry.items());
        yaml.set("xp", entry.xp());
        if (entry.paperworkBonus()) yaml.set("paperwork-bonus", true);
        yaml.set("papers", entry.papers().stream().map(Material::name).sorted().toList());
        entry.souvenirs().forEach((type, item) -> yaml.set("souvenirs." + type.name(), item));
        return yaml;
    }

    void publishLater(Entry entry, GuildWrites writes, Runnable committed,
                      java.util.function.Consumer<Exception> failed) throws IOException {
        if (writes == null) {
            publish(entry);
            committed.run();
            return;
        }
        String text = configuration(entry).saveToString();
        Path file = directory.resolve(entry.id() + ".yml");
        writes.submit(() -> DurableFiles.publish(file, temp -> Files.writeString(temp, text)), () -> {
            index(entry);
            committed.run();
        }, failed);
    }

    Entry publish(Entry entry) throws IOException {
        if (entries.get(entry.id()) == entry) return entry;
        GuildData.saveYaml(configuration(entry), directory.resolve(entry.id() + ".yml"));
        index(entry);
        return entry;
    }

    boolean reconcile(Player player, GuildData guild, boolean freshlyLoaded) throws IOException {
        DurableFiles.checkWritable();
        var ordered = pending(player.getUniqueId());
        if (freshlyLoaded) {
            // Retire against the generation actually loaded at login, before another replay can rotate it.
            boolean confirmed = false;
            for (Entry entry : ordered) {
                if (!entry.seen(player) || sourceOpen(guild, entry)) continue;
                if (!confirmed) {
                    confirmPlayerSave(player.getUniqueId());
                    confirmed = true;
                }
                if (entry.kind().equals("forfeit")) guild.acknowledgeForfeit(entry.id());
                discard(entry, player);
            }
        }
        boolean pending = false;
        for (Entry entry : ordered) {
            if (!entries.containsKey(entry.id())) continue;
            boolean sourceOpen = sourceOpen(guild, entry);
            boolean forfeit = entry.kind().equals("forfeit");
            if (forfeit && !guild.committedForfeit(entry.id())) {
                // The guild never committed the forfeit, or already acknowledged it before a crash.
                if (!sourceOpen) discard(entry, player);
                continue;
            }
            if (entry.seen(player)) {
                if (entry.kind().startsWith("recycle-")) recycling.acknowledge(entry);
                continue;
            }
            if (sourceOpen && !entry.kind().equals("gear") && !entry.kind().startsWith("recycle-")) continue;
            pending = true;
            if (!apply(player, entry)) {
                player.sendMessage("Make room, then use /mam bounty claim to collect your saved delivery.");
                break;
            }
            player.sendMessage("Your saved guild transaction has been restored.");
        }
        return pending;
    }

    private void confirmPlayerSave(UUID recipient) throws IOException {
        Path players = playerDirectory.get();
        Path primary = players.resolve(recipient + ".dat");
        // Minecraft may have loaded .dat_old when the primary was missing or unreadable.
        Path backup = players.resolve(recipient + ".dat_old");
        if (!Files.notExists(primary)) DurableFiles.syncFile(primary);
        else if (Files.notExists(backup)) throw new IOException("Missing saved player receipt for " + recipient);
        if (!Files.notExists(backup)) DurableFiles.syncFile(backup);
        DurableFiles.syncDirectory(players);
    }

    private boolean sourceOpen(GuildData guild, Entry entry) {
        if (entry.kind().startsWith("recycle-")) return recycling.outstanding(entry);
        GuildData.Hunt hunt = guild.hunts.get(entry.owner());
        return hunt != null && hunt.id().equals(entry.hunt());
    }

    boolean apply(Player player, Entry entry) throws IOException {
        DurableFiles.checkWritable();
        if (entries.get(entry.id()) != entry) throw new IllegalStateException("Delivery reservation has changed");
        if (!entry.recipient().equals(player.getUniqueId())) throw new IllegalArgumentException("Wrong delivery recipient");
        if (entry.seen(player)) {
            if (entry.kind().startsWith("recycle-")) recycling.acknowledge(entry);
            return true;
        }
        ItemStack[] before = player.getInventory().getStorageContents();
        ItemStack[] prepared = before.clone();
        for (int i = 0; i < prepared.length; i++) prepared[i] = entry.paper(prepared[i]);
        ItemStack[] result = MarkAndMantle.withRewards(prepared, deliverable(entry));
        if (result == null) return false;
        ItemStack offhand = entry.papers().isEmpty() ? null : player.getInventory().getItemInOffHand().clone();
        int level = player.getLevel(), total = player.getTotalExperience();
        float progress = player.getExp();
        try {
            player.getInventory().setStorageContents(result);
            if (offhand != null) player.getInventory().setItemInOffHand(entry.paper(offhand));
            if (entry.xp() > 0) player.giveExp(entry.xp(), false);
            if (entry.xp() < 0) {
                int balance = Math.max(0, player.calculateTotalExperiencePoints() + entry.xp());
                player.setExperienceLevelAndProgress(balance);
                player.setTotalExperience(balance);
            }
            entry.mark(player);
            player.saveData();
        } catch (RuntimeException failure) {
            entry.unmark(player);
            if (entry.kind().startsWith("milestone-"))
                player.getPersistentDataContainer().remove(MarkAndMantle.guildKey(entry.kind()));
            player.getInventory().setStorageContents(before);
            if (offhand != null) player.getInventory().setItemInOffHand(offhand);
            player.setLevel(level);
            player.setExp(progress);
            player.setTotalExperience(total);
            throw new IOException("Could not reconcile " + entry.id(), failure);
        }
        if (entry.kind().startsWith("recycle-")) recycling.acknowledge(entry);
        return true;
    }

    private void discard(Entry entry, Player player) throws IOException {
        DurableFiles.retire(directory.resolve(entry.id() + ".yml"));
        entries.remove(entry.id());
        Set<UUID> ids = byRecipient.get(player.getUniqueId());
        ids.remove(entry.id());
        if (ids.isEmpty()) byRecipient.remove(player.getUniqueId());
        entry.unmark(player);
    }
}
