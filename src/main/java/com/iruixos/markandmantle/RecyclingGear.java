package com.iruixos.markandmantle;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.UUID;
import java.util.function.Predicate;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/** The mint signs the material and original roll used to price a deposit. */
final class RecyclingGear {
  private static final NamespacedKey STAMP = MarkAndMantle.guildKey("issued-gear-v1");
  static final int MAX_ENCHANT_LEVELS = 12;
  private final SecretKeySpec key;

  RecyclingGear(Path folder) throws IOException {
    Path file = folder.resolve("issuer.key");
    DurableFiles.directory(folder);
    if (Files.notExists(file)) {
      try (var contents = Files.list(folder)) {
        if (contents.anyMatch(p -> !p.getFileName().toString().matches("\\.guild-.*\\.tmp")))
          throw new IOException(
              "Restore the missing recycling/issuer.key from the same backup as the guild data.");
      }
      byte[] fresh = new byte[32];
      new SecureRandom().nextBytes(fresh);
      DurableFiles.create(file, tmp -> Files.write(tmp, fresh));
    }
    byte[] bytes = Files.readAllBytes(file);
    if (bytes.length != 32)
      throw new IOException("Restore the guild recycling issuer.key from backup.");
    key = new SecretKeySpec(bytes, "HmacSHA256");
  }

  enum Tier {
    COMMON,
    UNCOMMON,
    RARE,
    EPIC;

    static Tier defaultFor(String rarity) {
      try {
        return valueOf(rarity.toUpperCase(Locale.ROOT));
      } catch (IllegalArgumentException custom) {
        return COMMON;
      }
    }
  }

  record Issue(UUID id, Material material, Tier tier, int enchantLevels, int enchantments) {}

  record Lot(Material material, int amount) {
    Lot {
      if (!RecyclingRates.payoutMaterial(material)
          || amount < 1
          || amount > material.getMaxStackSize())
        throw new IllegalArgumentException(
            "Invalid recycling payout stack " + material + " " + amount);
    }

    ItemStack item() {
      return ItemStack.of(material, amount);
    }
  }

  record Quote(List<UUID> ids, List<Lot> lots) {
    String description() {
      return describe(RecyclingRates.totals(lots));
    }

    static String describe(Map<Material, Integer> amounts) {
      return String.join(
          ", ",
          amounts.entrySet().stream()
              .map(
                  e ->
                      e.getValue()
                          + " × "
                          + e.getKey().name().toLowerCase(Locale.ROOT).replace('_', ' '))
              .toList());
    }

    Quote withBonus(Map<Material, Integer> bonus) {
      if (bonus.isEmpty()) return this;
      var totals = RecyclingRates.totals(lots);
      bonus.forEach((material, amount) -> totals.merge(material, amount, Integer::sum));
      return new Quote(ids, RecyclingRates.stacks(totals));
    }
  }

  private byte[] sign(String payload) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(key);
      return mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
    } catch (GeneralSecurityException failure) {
      throw new IllegalStateException(failure);
    }
  }

  void issue(ItemStack item, Tier tier, UUID serial) {
    var enchantments = item.getEnchantments().values();
    int levels =
        (int)
            Math.min(
                MAX_ENCHANT_LEVELS, enchantments.stream().mapToLong(v -> Math.max(0, v)).sum());
    int count =
        (int) Math.min(MAX_ENCHANT_LEVELS, enchantments.stream().filter(v -> v > 0).count());
    String payload = serial + "/" + item.getType().name() + "/" + tier + "/" + levels + "/" + count;
    String stamp =
        payload + "/" + Base64.getUrlEncoder().withoutPadding().encodeToString(sign(payload));
    if (!item.editPersistentDataContainer(pdc -> pdc.set(STAMP, PersistentDataType.STRING, stamp)))
      throw new IllegalStateException("Could not mark issued bounty gear");
  }

  static UUID serial(String source) {
    return UUID.nameUUIDFromBytes(source.getBytes(StandardCharsets.UTF_8));
  }

  // A failed save or reordered tray must not change a confirmed roll for the same gear.
  SplittableRandom bonusRandom(String rollKey) {
    return new SplittableRandom(ByteBuffer.wrap(sign("recycling-bonus/" + rollKey)).getLong());
  }

  // Fixed guild rewards have no catalogue rarity. Use their equipment material as the tier.
  static boolean fixedEquipment(Material type) {
    String name = type.name();
    return type.getMaxDurability() > 0
        || name.endsWith("_HORSE_ARMOR")
        || name.endsWith("_HORSE_ARMOUR")
        || type == Material.SADDLE;
  }

  ItemStack fixed(ItemStack item, String source) {
    var copy = item.asQuantity(1);
    String type = copy.getType().name();
    Tier tier =
        type.startsWith("NETHERITE_")
            ? Tier.EPIC
            : type.startsWith("DIAMOND_")
                ? Tier.RARE
                : type.startsWith("IRON_")
                        || type.startsWith("CHAINMAIL_")
                        || type.startsWith("GOLDEN_")
                    ? Tier.UNCOMMON
                    : Tier.COMMON;
    issue(copy, tier, serial(source));
    return copy;
  }

  boolean stamped(ItemStack item) {
    return item.getPersistentDataContainer().has(STAMP);
  }

  Issue identify(ItemStack item) {
    if (item == null || item.isEmpty() || item.getAmount() != 1) return null;
    var pdc = item.getPersistentDataContainer();
    if (!pdc.has(STAMP, PersistentDataType.STRING)) return null;
    String stamp = pdc.get(STAMP, PersistentDataType.STRING);
    if (stamp == null || stamp.length() > 220) return null;
    String[] parts = stamp.split("/", -1);
    if ((parts.length != 5 && parts.length != 6) || !parts[1].equals(item.getType().name()))
      return null;
    try {
      if (!MessageDigest.isEqual(
          sign(stamp.substring(0, stamp.lastIndexOf('/'))),
          Base64.getUrlDecoder().decode(parts[parts.length - 1]))) return null;
      int levels = Integer.parseInt(parts[3]);
      // Older signatures prove a positive level total came from at least one enchantment.
      int count = parts.length == 6 ? Integer.parseInt(parts[4]) : Math.min(1, levels);
      if (levels < 0
          || levels > MAX_ENCHANT_LEVELS
          || count < 0
          || count > levels
          || levels > 0 && count == 0) return null;
      return new Issue(
          UUID.fromString(parts[0]), item.getType(), Tier.valueOf(parts[2]), levels, count);
    } catch (IllegalArgumentException malformed) {
      return null;
    }
  }

  Quote quote(List<ItemStack> items, Predicate<UUID> spent, RecyclingRates rates) {
    if (items.isEmpty())
      throw new IllegalArgumentException("Deposit bounty gear in the oxidized chest first.");
    if (items.size() > RecyclingRates.CHEST_SLOTS)
      throw new IllegalArgumentException("The recycling chest holds 27 items.");
    var issues = new ArrayList<Issue>();
    Set<UUID> unique = new HashSet<>();
    for (ItemStack item : items) {
      var issue = identify(item);
      if (issue == null)
        throw new IllegalArgumentException(
            "The exchange contains an item without a valid guild issue mark.");
      if (!unique.add(issue.id()) || spent.test(issue.id()))
        throw new IllegalArgumentException(
            "This exchange contains duplicate or previously recycled gear.");
      var meta = item.getItemMeta();
      if (meta instanceof org.bukkit.inventory.meta.BundleMeta bundle && bundle.hasItems()
          || meta instanceof org.bukkit.inventory.meta.CrossbowMeta bow
              && bow.hasChargedProjectiles()
          || meta instanceof org.bukkit.inventory.meta.BlockStateMeta tile
              && tile.hasBlockState()
              && tile.getBlockState() instanceof org.bukkit.inventory.InventoryHolder container
              && !container.getInventory().isEmpty())
        throw new IllegalArgumentException(
            "Empty stored items or unload the crossbow before recycling it.");
      issues.add(issue);
    }
    return new Quote(issues.stream().map(Issue::id).toList(), rates.payout(issues));
  }
}
