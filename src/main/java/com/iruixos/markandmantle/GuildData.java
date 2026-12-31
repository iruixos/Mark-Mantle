package com.iruixos.markandmantle;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;

final class GuildData {
  enum Rank {
    D(NamedTextColor.WHITE),
    C(NamedTextColor.GREEN),
    B(NamedTextColor.AQUA),
    A(NamedTextColor.GOLD),
    S(NamedTextColor.RED);

    final NamedTextColor color;

    Rank(NamedTextColor color) {
      this.color = color;
    }

    TextColor bookHeadingColor() {
      return switch (this) {
        case D -> NamedTextColor.BLACK;
        case A -> TextColor.color(0x946000);
        case S -> NamedTextColor.DARK_RED;
        default -> color;
      };
    }

    double health() {
      return switch (this) {
        case D -> 26;
        case C -> 34;
        case B -> 48;
        case A -> 65;
        case S -> 90;
      };
    }

    double attack() {
      return switch (this) {
        case D -> 4;
        case C -> 5;
        case B -> 7;
        case A -> 8;
        case S -> 10;
      };
    }
  }

  record Point(int x, int y, int z) {}

  record Prize(Material material, int amount) {
    String label() {
      return amount + " × " + material.name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
    }
  }

  record MemberSpec(String name, EntityType mob, CombatLoadout combat) {}

  record Contract(
      String name,
      String clue,
      EntityType mob,
      List<Prize> prizes,
      CombatLoadout combat,
      String id,
      List<MemberSpec> companions,
      double xpMultiplier,
      int minPartySize,
      BountyLoot.Rolls equipmentRolls,
      int reinforcementLimit,
      boolean armouredReinforcements) {
    Contract(
        String name,
        String clue,
        EntityType mob,
        List<Prize> prizes,
        CombatLoadout combat,
        String id,
        List<MemberSpec> companions,
        double xpMultiplier,
        int minPartySize) {
      this(
          name,
          clue,
          mob,
          prizes,
          combat,
          id,
          companions,
          xpMultiplier,
          minPartySize,
          null,
          2,
          false);
    }

    private static final List<EntityType> SUPPORTED_MOBS =
        List.of(
            EntityType.ZOMBIE,
            EntityType.HUSK,
            EntityType.SKELETON,
            EntityType.STRAY,
            EntityType.VINDICATOR,
            EntityType.WITHER_SKELETON,
            EntityType.WOLF,
            EntityType.PILLAGER,
            EntityType.FROSTBITE,
            EntityType.BOGGED,
            EntityType.PARCHED,
            EntityType.PIGLIN_BRUTE,
            EntityType.WITCH,
            EntityType.EVOKER);

    List<MemberSpec> members() {
      var members = new ArrayList<MemberSpec>();
      members.add(new MemberSpec(name, mob, combat));
      members.addAll(companions);
      return List.copyOf(members);
    }

    boolean pack() {
      return !companions.isEmpty();
    }

    int count() {
      return companions.size() + 1;
    }

    // Indices in a Hunt start with the leader. An Evoker can only fill one escort slot.
    int evokerSlot() {
      for (int i = 0; i < companions.size(); i++)
        if (companions.get(i).mob() == EntityType.EVOKER) return i + 1;
      return -1;
    }

    Contract withWitchReserve(int slot) {
      var escorts = new ArrayList<>(companions);
      var caster = escorts.get(slot - 1);
      escorts.set(slot - 1, new MemberSpec(caster.name(), EntityType.WITCH, caster.combat()));
      return new Contract(
          name, clue, mob, prizes, combat, id, List.copyOf(escorts), xpMultiplier,
          minPartySize, equipmentRolls, reinforcementLimit, armouredReinforcements);
    }

    Contract scaled(Rank rank, double hp, double damage) {
      if (hp == 1 && damage == 1) return this;
      return new Contract(
          name,
          clue,
          mob,
          prizes,
          combat.scaled(rank, hp, damage),
          id,
          companions.stream()
              .map(m -> new MemberSpec(m.name(), m.mob(), m.combat().scaled(rank, hp, damage)))
              .toList(),
          xpMultiplier,
          minPartySize,
          equipmentRolls,
          reinforcementLimit,
          armouredReinforcements);
    }

    String payout() {
      return prizes.stream().map(Prize::label).collect(Collectors.joining(", "));
    }

    static Contract read(ConfigurationSection section) {
      // Issued contracts from before dev.18 always used a two-husk wave.
      return read(section, section.getString("id"), null, true);
    }

    static Contract read(ConfigurationSection section, String id, Rank boardRank) {
      return read(section, id, boardRank, false);
    }

    private static Contract read(
        ConfigurationSection section, String id, Rank boardRank, boolean issued) {
      String name = required(section, "name");
      String clue = required(section, "clue");
      EntityType mob = EntityType.valueOf(required(section, "mob"));
      if (!SUPPORTED_MOBS.contains(mob)) {
        throw new IllegalArgumentException("Unsupported bounty mob " + mob);
      }
      List<Prize> prizes = new ArrayList<>();
      for (String reward : savedList(section, "rewards", String.class)) {
        String[] fields = reward.split(" +", 2);
        Material material = Material.valueOf(fields[0]);
        int amount = fields.length == 2 ? Integer.parseInt(fields[1]) : 1;
        if (!material.isItem()
            || material.isAir()
            || amount < 1
            || amount > material.getMaxStackSize()) {
          throw new IllegalArgumentException("Invalid bounty reward " + reward);
        }
        prizes.add(new Prize(material, amount));
      }
      if (prizes.isEmpty() || prizes.size() > 9) {
        throw new IllegalArgumentException("Expected 1 to 9 rewards for " + name);
      }
      List<MemberSpec> companions = new ArrayList<>();
      if (section.contains("companions")) {
        var group = child(section, "companions");
        for (String key : group.getKeys(false)) {
          var member = child(group, key);
          String label = required(member, "name");
          EntityType type = EntityType.valueOf(required(member, "mob"));
          if (!SUPPORTED_MOBS.contains(type))
            throw new IllegalArgumentException("Unsupported companion mob " + type);
          if (member.contains("count") && !member.isInt("count"))
            throw new IllegalArgumentException("Companion count must be a whole number");
          int count = member.getInt("count", 1);
          if (count < 1 || count > 11 || companions.size() + count > 11)
            throw new IllegalArgumentException(
                "Encounters must contain at most 12 required enemies");
          CombatLoadout loadout = readCombat(member, issued, boardRank, type);
          for (int i = 0; i < count; i++) companions.add(new MemberSpec(label, type, loadout));
        }
      }
      long evokers = companions.stream().filter(m -> m.mob() == EntityType.EVOKER).count();
      if (mob == EntityType.EVOKER || evokers > 1 || (evokers > 0 && !issued && boardRank != Rank.S))
        throw new IllegalArgumentException("Only one Evoker escort is allowed, in S-rank packs only");
      if (section.contains("xp-multiplier") && !(section.get("xp-multiplier") instanceof Number))
        throw new IllegalArgumentException("xp-multiplier must be numeric");
      double multiplier = section.getDouble("xp-multiplier", 1);
      if (!Double.isFinite(multiplier) || multiplier < 1 || multiplier > 5)
        throw new IllegalArgumentException("xp-multiplier must be 1–5");
      int minimum = section.getInt("min-party-size", 1);
      if ((section.contains("min-party-size") && !section.isInt("min-party-size"))
          || minimum < 1
          || minimum > 8)
        throw new IllegalArgumentException(
            section.getCurrentPath() + ".min-party-size must be a whole number from 1 to 8");
      int defaultLimit = boardRank == Rank.A && companions.isEmpty() ? 3 : 2;
      if (section.contains("reinforcement-limit") && !section.isInt("reinforcement-limit"))
        throw new IllegalArgumentException("reinforcement-limit must be a whole number");
      int limit = section.getInt("reinforcement-limit", defaultLimit);
      if (limit < 1 || limit > 12)
        throw new IllegalArgumentException("reinforcement-limit must be 1–12");
      return new Contract(
          name,
          clue,
          mob,
          List.copyOf(prizes),
          readCombat(section, issued, boardRank, mob),
          id,
          List.copyOf(companions),
          multiplier,
          minimum,
          section.contains("equipment-rolls")
              ? BountyLoot.Rolls.read(child(section, "equipment-rolls"))
              : null,
          limit,
          issued ? section.getBoolean("armoured-reinforcements") : boardRank == Rank.A);
    }

    private static CombatLoadout readCombat(
        ConfigurationSection member, boolean issued, Rank boardRank, EntityType mob) {
      CombatLoadout loadout = CombatLoadout.read(member, issued);
      return boardRank == Rank.A ? loadout.withARankDefaults(mob) : loadout;
    }

    void write(ConfigurationSection section) {
      section.set("name", name);
      section.set("id", id);
      section.set("clue", clue);
      section.set("mob", mob.name());
      section.set("rewards", prizes.stream().map(p -> p.material.name() + " " + p.amount).toList());
      combat.write(section);
      section.set("reinforcement-limit", reinforcementLimit);
      if (armouredReinforcements) section.set("armoured-reinforcements", true);
      if (xpMultiplier != 1) section.set("xp-multiplier", xpMultiplier);
      if (minPartySize != 1) section.set("min-party-size", minPartySize);
      if (equipmentRolls != null) equipmentRolls.write(section.createSection("equipment-rolls"));
      if (pack()) {
        var group = section.createSection("companions");
        for (int i = 0; i < companions.size(); i++) {
          MemberSpec member = companions.get(i);
          var child = group.createSection("member-" + i);
          child.set("name", member.name());
          child.set("mob", member.mob().name());
          member.combat().write(child);
        }
      }
    }
  }

  record Hall(
      String id,
      String name,
      String profile,
      UUID world,
      int x,
      int floor,
      int z,
      HallBuilder.Facing facing,
      HallLayout layout,
      int boardVersion,
      boolean requiresOriginalTerrain,
      int structureVersion) {
    Hall {
      if (structureVersion < 1
          || structureVersion > layout.structureVersion()
          || structureVersion > 1 && !requiresOriginalTerrain) {
        throw new IllegalArgumentException(
            "Unsupported structure version " + structureVersion + " for " + id);
      }
      if (boardVersion < 1
          || boardVersion > layout.boardVersion()
          || layout == HallLayout.STONEWATCH && boardVersion > 1 && structureVersion < 2)
        throw new IllegalArgumentException(
            "Unsupported board layout version " + boardVersion + " for " + id);
    }

    static boolean validId(String id) {
      return id != null && id.matches("[a-z0-9][a-z0-9-]{0,23}");
    }

    Hall(
        String id,
        String name,
        String profile,
        UUID world,
        int x,
        int floor,
        int z,
        HallBuilder.Facing facing,
        HallLayout layout) {
      this(id, name, profile, world, x, floor, z, facing, layout, layout.boardVersion());
    }

    Hall(
        String id,
        String name,
        String profile,
        UUID world,
        int x,
        int floor,
        int z,
        HallBuilder.Facing facing,
        HallLayout layout,
        int boardVersion) {
      this(id, name, profile, world, x, floor, z, facing, layout, boardVersion, true);
    }

    Hall(
        String id,
        String name,
        String profile,
        UUID world,
        int x,
        int floor,
        int z,
        HallBuilder.Facing facing,
        HallLayout layout,
        int boardVersion,
        boolean requiresOriginalTerrain) {
      this(
          id,
          name,
          profile,
          world,
          x,
          floor,
          z,
          facing,
          layout,
          boardVersion,
          requiresOriginalTerrain,
          requiresOriginalTerrain ? layout.structureVersion() : 1);
    }

    boolean needsExpansion() {
      return structureVersion < layout.structureVersion();
    }

    // Version 2 already occupies the full building, even while its fittings are being repaired.
    boolean hasExpansion() {
      return structureVersion >= 2;
    }

    boolean stonewatchBoards() {
      return layout == HallLayout.STONEWATCH && boardVersion == 2;
    }

    boolean needsBoardMove() {
      return layout == HallLayout.STONEWATCH && hasExpansion() && boardVersion == 1;
    }

    boolean needsUpgrade() {
      return needsExpansion() || needsBoardMove();
    }

    HallLayout.Extent extent() {
      return hasExpansion() ? layout.extent() : layout.original();
    }

    Hall expanded() {
      return withStructureVersion(layout.structureVersion());
    }

    Hall withStructureVersion(int version) {
      return new Hall(
          id,
          name,
          profile,
          world,
          x,
          floor,
          z,
          facing,
          layout,
          boardVersion,
          true,
          version);
    }

    boolean legacyFrostlineBoards() {
      return layout == HallLayout.FROSTLINE && boardVersion == 1;
    }

    Hall withBoardVersion(int version) {
      return new Hall(
          id,
          name,
          profile,
          world,
          x,
          floor,
          z,
          facing,
          layout,
          version,
          requiresOriginalTerrain,
          structureVersion);
    }

    String blockRecordIdentity() {
      return "Hall[id="
          + id
          + ", name="
          + name
          + ", profile="
          + profile
          + ", world="
          + world
          + ", x="
          + x
          + ", floor="
          + floor
          + ", z="
          + z
          + ", facing="
          + facing
          + ", layout="
          + layout
          + "]";
    }

    Point at(Point local) {
      return facing.point(x, floor, z, local.x(), local.y(), local.z());
    }

    Point lectern(Rank rank) {
      return at(localLectern(rank));
    }

    Point localLectern(Rank rank) {
      if (layout == HallLayout.STONEWATCH && boardVersion == 1)
        return StonewatchInterior.originalLectern(rank);
      if (legacyFrostlineBoards()) return FrostlineHall.legacyLectern(rank);
      if (layout == HallLayout.WILLOWMERE && boardVersion == 1) {
        if (rank == Rank.B) return new Point(-8, 6, 17);
        if (rank == Rank.S) return new Point(-8, 6, 21);
      }
      return layout.lectern(rank);
    }

    BlockFace rankSignFacing(Rank rank) {
      if (stonewatchBoards()) {
        var offset = StonewatchInterior.counterOffset(rank);
        return facing.direction(-offset.x(), -offset.z());
      }
      int side = Integer.signum(localLectern(rank).x());
      return side == 0 ? facing.direction(0, 1) : facing.direction(-side, 0);
    }

    Point rankSign(Rank rank) {
      Point lectern = lectern(rank);
      BlockFace front = rankSignFacing(rank);
      return new Point(
          lectern.x() - front.getModX(), lectern.y() + 1, lectern.z() - front.getModZ());
    }
  }

  record MemberState(UUID entity, Point position, boolean defeated) {}

  record Contributions(Set<UUID> qualified, Map<UUID, Double> damage) {
    static final Contributions EMPTY = new Contributions(Set.of(), Map.of());

    Contributions {
      qualified = Set.copyOf(qualified);
      damage = Map.copyOf(damage);
    }

    static Contributions read(ConfigurationSection slot) {
      Set<UUID> qualified =
          savedList(slot, "qualified", String.class).stream()
              .map(UUID::fromString)
              .collect(Collectors.toSet());
      Map<UUID, Double> damage = new HashMap<>();
      ConfigurationSection amounts = optionalSection(slot, "damage");
      if (amounts != null)
        for (String id : amounts.getKeys(false)) {
          Object raw = amounts.get(id);
          if (!(raw instanceof Number amount)
              || !Double.isFinite(amount.doubleValue())
              || amount.doubleValue() < 0)
            throw new IllegalArgumentException(
                amounts.getCurrentPath() + "." + id + " must be finite and nonnegative");
          damage.put(UUID.fromString(id), amount.doubleValue());
        }
      return new Contributions(qualified, damage);
    }

    void write(ConfigurationSection slot) {
      slot.set("qualified", qualified.stream().map(UUID::toString).sorted().toList());
      damage.forEach((player, amount) -> slot.set("damage." + player, amount));
    }
  }

  record Hunt(
      UUID id,
      String hall,
      Rank rank,
      Contract contract,
      int x,
      int z,
      int radius,
      int mapId,
      Point site,
      UUID target,
      Point lastPosition,
      boolean complete,
      boolean reinforcements,
      List<MemberState> members,
      Set<UUID> participants,
      Map<Integer, Contributions> contributions) {

    Hunt(
        UUID id,
        String hall,
        Rank rank,
        Contract contract,
        int x,
        int z,
        int radius,
        int mapId,
        Point site,
        UUID target,
        Point lastPosition,
        boolean complete,
        boolean reinforcements) {
      this(
          id,
          hall,
          rank,
          contract,
          x,
          z,
          radius,
          mapId,
          site,
          target,
          lastPosition,
          complete,
          reinforcements,
          contract.pack()
              ? java.util.Collections.nCopies(contract.count(), new MemberState(null, null, false))
              : List.of(),
          Set.of(),
          Map.of());
    }

    Hunt {
      members = List.copyOf(members);
      participants = java.util.Set.copyOf(participants);
      contributions = Map.copyOf(contributions);
      if (contract.pack() && members.size() != contract.count())
        throw new IllegalArgumentException("Invalid encounter member state");
      if (rank != Rank.S && contract.evokerSlot() >= 0)
        throw new IllegalArgumentException("Evoker outside an S-rank pack");
    }

    boolean reservesEvoker() {
      int slot = contract.evokerSlot();
      return !complete && slot >= 0 && !members.get(slot).defeated();
    }

    int defeatedCount() {
      return contract.pack()
          ? (int) members.stream().filter(MemberState::defeated).count()
          : complete ? 1 : 0;
    }

    int memberIndex(UUID entity) {
      for (int i = 0; i < members.size(); i++)
        if (entity.equals(members.get(i).entity()) && !members.get(i).defeated()) return i;
      return -1;
    }

    boolean tracks(UUID entity) {
      return contract.pack() ? memberIndex(entity) >= 0 : entity.equals(target);
    }

    List<UUID> entities() {
      if (!contract.pack()) return target == null ? List.of() : List.of(target);
      return members.stream()
          .filter(m -> !m.defeated() && m.entity() != null)
          .map(MemberState::entity)
          .toList();
    }

    Hunt withMember(int index, MemberState state, Point anchor, java.util.Set<UUID> credited) {
      var updated = new ArrayList<>(members);
      updated.set(index, state);
      var all = new java.util.HashSet<>(participants);
      all.addAll(credited);
      return new Hunt(
          id,
          hall,
          rank,
          contract,
          x,
          z,
          radius,
          mapId,
          anchor == null ? site : anchor,
          target,
          lastPosition,
          updated.stream().allMatch(MemberState::defeated),
          reinforcements,
          updated,
          all,
          state.entity() == null
              ? replaceContributions(index, Contributions.EMPTY)
              : contributions);
    }

    private Map<Integer, Contributions> replaceContributions(int index, Contributions value) {
      if (value.equals(contributions.getOrDefault(index, Contributions.EMPTY)))
        return contributions;
      var updated = new HashMap<>(contributions);
      if (value.equals(Contributions.EMPTY)) updated.remove(index);
      else updated.put(index, value);
      return updated;
    }

    Hunt withContributions(int index, Contributions value) {
      var updated = replaceContributions(index, value);
      if (updated == contributions) return this;
      return new Hunt(
          id,
          hall,
          rank,
          contract,
          x,
          z,
          radius,
          mapId,
          site,
          target,
          lastPosition,
          complete,
          reinforcements,
          members,
          participants,
          updated);
    }

    Hunt resetMembers() {
      return new Hunt(
          id,
          hall,
          rank,
          contract,
          x,
          z,
          radius,
          mapId,
          site,
          null,
          lastPosition,
          complete,
          reinforcements,
          members.stream().map(m -> m.defeated() ? m : new MemberState(null, null, false)).toList(),
          participants,
          contributions);
    }

    Hunt withMap(int map) {
      return new Hunt(
          id,
          hall,
          rank,
          contract,
          x,
          z,
          radius,
          map,
          site,
          target,
          lastPosition,
          complete,
          reinforcements,
          members,
          participants,
          contributions);
    }

    Hunt withTarget(Point position, UUID entity) {
      Point anchor = site == null || (entity != null && !entity.equals(target)) ? position : site;
      return new Hunt(
          id,
          hall,
          rank,
          contract,
          x,
          z,
          radius,
          mapId,
          anchor,
          entity,
          position == null ? anchor : position,
          complete,
          reinforcements,
          members,
          participants,
          entity == null ? Map.of() : contributions);
    }

    Hunt finish() {
      return new Hunt(
          id,
          hall,
          rank,
          contract,
          x,
          z,
          radius,
          mapId,
          site,
          null,
          lastPosition,
          true,
          reinforcements,
          members,
          participants,
          Map.of());
    }

    Hunt claimWithoutHall() {
      return new Hunt(
          id,
          REMOVED_HALL,
          rank,
          contract,
          x,
          z,
          radius,
          mapId,
          site,
          null,
          lastPosition,
          true,
          reinforcements,
          members,
          participants,
          Map.of());
    }

    Hunt calledReinforcements() {
      return new Hunt(
          id,
          hall,
          rank,
          contract,
          x,
          z,
          radius,
          mapId,
          site,
          target,
          lastPosition,
          complete,
          true,
          members,
          participants,
          contributions);
    }
  }

  static final String REMOVED_HALL = "@removed";

  final Map<String, Hall> halls = new LinkedHashMap<>();
  final Map<UUID, Hunt> hunts = new HashMap<>();
  private final Map<UUID, List<org.bukkit.inventory.ItemStack>> partyGear = new HashMap<>();
  private final Map<UUID, List<org.bukkit.inventory.ItemStack>> soloGear = new HashMap<>();
  private final Map<UUID, java.util.Set<UUID>> parties = new LinkedHashMap<>();
  // Snapshots share this immutable reverse index until a roster actually changes.
  // Looking up an online hunter must not scan the server's offline parties.
  private Map<UUID, UUID> partyLeaders = Map.of();
  final Map<String, Map<Rank, List<Contract>>> profiles = new HashMap<>();
  private final Path file;
  private final boolean draft;
  private GuildWrites writes;
  private GuildWrites.Pending publishing;

  interface Mutation {
    void apply(GuildData staged) throws IOException;
  }

  private record Change(Mutation mutation, Runnable committed, Consumer<Exception> failed) {}

  private final ArrayDeque<Change> waiting = new ArrayDeque<>();
  private final Map<UUID, EnumMap<Rank, Long>> cooldowns = new HashMap<>();
  private final java.util.Set<Integer> retiredMaps = new java.util.TreeSet<>();
  private final java.util.Set<UUID> forfeitedDeliveries = new java.util.HashSet<>();
  private final Map<UUID, Long> forfeitLockouts = new HashMap<>();

  enum Completion {
    SOLO,
    PARTY
  }

  private record CompletedRound(
      BountyRotation.Round round, Map<String, Map<UUID, Completion>> huntersByContract) {}

  private final Map<String, CompletedRound> completedRounds = new HashMap<>();

  GuildData(Path file, Map<String, Map<Rank, List<Contract>>> catalogues)
      throws IOException, InvalidConfigurationException {
    this.file = file;
    this.draft = false;
    DurableFiles.directory(file.toAbsolutePath().getParent());
    YamlConfiguration stored = new YamlConfiguration();
    if (!Files.notExists(file)) {
      DurableFiles.syncFile(file); // An earlier release may have published without a flush.
      stored.load(file.toFile());
      if (stored.getKeys(false).isEmpty()) {
        throw new IllegalArgumentException(
            file + " is empty. Restore the guild registry from a backup.");
      }
    }
    profiles.putAll(catalogues);
    try {
      readState(stored);
    } catch (IllegalArgumentException invalid) {
      throw new IllegalArgumentException(
          "Invalid guild registry " + file + " (" + invalid.getMessage() + ")", invalid);
    }
    // Keep the unmodified registry alongside the per-hall terrain backups. Do this once,
    // before even an unrelated player save can add version markers to an old registry.
    if (halls.values().stream()
        .anyMatch(
            hall ->
                hall.needsExpansion()
                    && !stored.contains("halls." + hall.id() + ".structure-version"))) {
      DurableFiles.backup(file, file.resolveSibling(file.getFileName() + ".pre-1.2.0"));
    }
    if (halls.values().stream().anyMatch(hall -> hall.hasExpansion() && hall.needsExpansion())) {
      DurableFiles.backup(file, file.resolveSibling(file.getFileName() + ".pre-1.2.1"));
    }
    if (halls.values().stream()
        .anyMatch(h -> h.layout() == HallLayout.STONEWATCH && h.boardVersion() == 1)) {
      DurableFiles.backup(file, file.resolveSibling(file.getFileName() + ".pre-1.2.2"));
    }
  }

  private GuildData(GuildData source) {
    file = source.file;
    draft = true;
    profiles.putAll(source.profiles);
    copyState(source);
  }

  private void copyState(GuildData source) {
    halls.clear();
    halls.putAll(source.halls);
    hunts.clear();
    hunts.putAll(source.hunts);
    parties.clear();
    parties.putAll(source.parties);
    partyLeaders = source.partyLeaders;
    partyGear.clear();
    partyGear.putAll(source.partyGear);
    soloGear.clear();
    soloGear.putAll(source.soloGear);
    cooldowns.clear();
    source.cooldowns.forEach((id, ranks) -> cooldowns.put(id, new EnumMap<>(ranks)));
    forfeitLockouts.clear();
    forfeitLockouts.putAll(source.forfeitLockouts);
    forfeitedDeliveries.clear();
    forfeitedDeliveries.addAll(source.forfeitedDeliveries);
    retiredMaps.clear();
    retiredMaps.addAll(source.retiredMaps);
    completedRounds.clear();
    completedRounds.putAll(source.completedRounds);
  }

  void backgroundWrites(GuildWrites writer) {
    writes = writer;
  }

  void submit(Mutation mutation, Runnable committed, Consumer<Exception> failed) {
    if (writes != null) {
      waiting.add(new Change(mutation, committed, failed));
      return;
    }
    try {
      mutation.apply(this);
    } catch (IOException | RuntimeException error) {
      failed.accept(error);
      return;
    }
    committed.run();
  }

  void pumpWrites() {
    if (publishing != null || waiting.isEmpty()) return;
    int count = Math.min(16, waiting.size());
    var accepted = new ArrayList<Change>(count);
    var rejected = new ArrayList<Runnable>();
    GuildData staged = this;
    for (int i = 0; i < count; i++) {
      Change change = waiting.removeFirst();
      GuildData trial = new GuildData(staged);
      try {
        change.mutation().apply(trial);
        staged = trial;
        accepted.add(change);
      } catch (IOException | RuntimeException error) {
        rejected.add(() -> change.failed().accept(error));
      }
    }
    // A failure handler may synchronously edit the registry. Install the publication
    // barrier first so that a later callback cannot be undone by this older snapshot.
    if (!accepted.isEmpty()) publishBatch(staged, accepted);
    rejected.forEach(writes::notifySafely);
  }

  private void publishBatch(GuildData snapshot, List<Change> accepted) {
    // ItemStack serializers belong to Paper. Encode only those sections on the main
    // thread. The worker owns the private snapshot and writes the ordinary YAML file.
    final String gear;
    try {
      gear = snapshot.gearYaml().saveToString();
    } catch (RuntimeException failure) {
      accepted.forEach(change -> writes.notifySafely(() -> change.failed().accept(failure)));
      return;
    }
    publishing =
        writes.submit(
            () -> snapshot.writeState(gear),
            () -> {
              publishing = null;
              copyState(snapshot);
              accepted.forEach(change -> writes.notifySafely(change.committed()));
            },
            failure -> {
              publishing = null;
              accepted.forEach(
                  change -> writes.notifySafely(() -> change.failed().accept(failure)));
            });
  }

  // A less frequent synchronous writer must see all earlier mutations before
  // taking its rollback snapshot. Queries continue to see the last committed state.
  void flushWrites() throws IOException {
    while (publishing != null || !waiting.isEmpty()) {
      pumpWrites();
      if (publishing != null) publishing.publish();
    }
    if (writes != null) DurableFiles.checkWritable();
  }

  private void readState(YamlConfiguration stored) {
    if (stored.contains("completed-contracts")) {
      var records = child(stored, "completed-contracts");
      for (String board : records.getKeys(false)) {
        var entry = child(records, board);
        var round =
            new BountyRotation.Round(
                board,
                Long.parseLong(required(entry, "index")),
                Long.parseLong(required(entry, "next-at")),
                Long.parseLong(required(entry, "seed")));
        if (round.expired(System.currentTimeMillis())) continue;
        var contracts = child(entry, "contracts");
        var hunters = new HashMap<String, Map<UUID, Completion>>();
        for (String id : contracts.getKeys(false)) {
          var entries = child(contracts, id);
          var players = new HashMap<UUID, Completion>();
          for (String player : entries.getKeys(false)) {
            players.put(UUID.fromString(player), Completion.valueOf(required(entries, player)));
          }
          hunters.put(id, players);
        }
        completedRounds.put(board, new CompletedRound(round, hunters));
      }
    }
    retiredMaps.addAll(savedList(stored, "retired-maps", Integer.class));
    for (String id : savedList(stored, "forfeited-deliveries", String.class))
      forfeitedDeliveries.add(UUID.fromString(id));
    loadGear(stored, "party-gear", partyGear);
    loadGear(stored, "solo-gear", soloGear);
    var savedParties = optionalSection(stored, "parties");
    if (savedParties != null) {
      var leaders = new HashMap<UUID, UUID>();
      for (String key : savedParties.getKeys(false)) {
        UUID leader = UUID.fromString(key);
        var roster = new java.util.LinkedHashSet<UUID>();
        roster.add(leader);
        for (String id : savedList(savedParties, key, String.class))
          roster.add(UUID.fromString(id));
        if (roster.size() < 2
            || roster.size() > 8
            || roster.stream().anyMatch(leaders::containsKey))
          throw new IllegalArgumentException("Invalid or overlapping party roster");
        roster.forEach(member -> leaders.put(member, leader));
        parties.put(leader, java.util.Set.copyOf(roster));
      }
      partyLeaders = Collections.unmodifiableMap(leaders);
    }
    ConfigurationSection savedCooldowns = optionalSection(stored, "cooldowns");
    ConfigurationSection savedLockouts = optionalSection(stored, "forfeit-lockouts");
    if (savedLockouts != null)
      for (String player : savedLockouts.getKeys(false)) {
        long until = savedTime(savedLockouts, player);
        if (until > System.currentTimeMillis()) forfeitLockouts.put(UUID.fromString(player), until);
      }
    if (savedCooldowns != null) {
      long now = System.currentTimeMillis();
      for (String player : savedCooldowns.getKeys(false)) {
        ConfigurationSection entries = child(savedCooldowns, player);
        for (Rank rank : Rank.values()) {
          long until = savedTime(entries, rank.name());
          if (until > now) {
            cooldowns
                .computeIfAbsent(UUID.fromString(player), ignored -> new EnumMap<>(Rank.class))
                .put(rank, until);
          }
        }
      }
    }
    ConfigurationSection savedHalls = optionalSection(stored, "halls");
    if (savedHalls != null) {
      for (String id : savedHalls.getKeys(false)) {
        if (!Hall.validId(id)) throw new IllegalArgumentException("Invalid guild hall ID " + id);
        ConfigurationSection s = child(savedHalls, id);
        HallLayout layout = HallLayout.parse(s.getString("layout", HallLayout.STONEWATCH.id));
        Hall hall =
            new Hall(
                id,
                required(s, "name"),
                required(s, "profile"),
                UUID.fromString(required(s, "world")),
                savedInt(s, "x"),
                savedInt(s, "floor"),
                savedInt(s, "z"),
                HallBuilder.Facing.valueOf(required(s, "facing")),
                layout,
                s.contains("board-layout-version")
                    ? savedInt(s, "board-layout-version")
                    : (layout == HallLayout.FROSTLINE
                            && !savedBoolean(s, "legacy-frostline-boards", true)
                        ? 2
                        : 1),
                // An unmarked pre-beta registry cannot distinguish a legacy hall from a lost undo.
                savedBoolean(s, "requires-original-terrain", true),
                s.contains("structure-version") ? savedInt(s, "structure-version") : 1);
        if (!profiles.containsKey(hall.profile)) {
          throw new IllegalArgumentException("Missing profile " + hall.profile + " for " + id);
        }
        halls.put(id, hall);
      }
    }
    ConfigurationSection savedHunts = optionalSection(stored, "hunts");
    if (savedHunts != null) {
      for (String player : savedHunts.getKeys(false)) {
        ConfigurationSection s = child(savedHunts, player);
        String target = s.getString("target");
        Hunt hunt =
            new Hunt(
                UUID.fromString(required(s, "id")),
                required(s, "hall"),
                Rank.valueOf(required(s, "rank")),
                Contract.read(child(s, "contract")),
                savedInt(s, "x"),
                savedInt(s, "z"),
                savedInt(s, "radius"),
                savedInt(s, "map"),
                readPoint(optionalSection(s, "site")),
                target == null ? null : UUID.fromString(target),
                readPoint(optionalSection(s, "last-position")),
                savedBoolean(s, "complete", false),
                savedBoolean(s, "reinforcements", false));
        var group = optionalSection(s, "members");
        if (hunt.contract().pack() && group != null) {
          var members = new ArrayList<MemberState>();
          for (int i = 0; i < hunt.contract().count(); i++) {
            var m = child(group, Integer.toString(i));
            String entity = m.getString("entity");
            members.add(
                new MemberState(
                    entity == null ? null : UUID.fromString(entity),
                    readPoint(optionalSection(m, "position")),
                    savedBoolean(m, "defeated", false)));
          }
          hunt =
              new Hunt(
                  hunt.id(),
                  hunt.hall(),
                  hunt.rank(),
                  hunt.contract(),
                  hunt.x(),
                  hunt.z(),
                  hunt.radius(),
                  hunt.mapId(),
                  hunt.site(),
                  hunt.target(),
                  hunt.lastPosition(),
                  hunt.complete(),
                  hunt.reinforcements(),
                  members,
                  savedList(s, "participants", String.class).stream()
                      .map(UUID::fromString)
                      .collect(Collectors.toSet()),
                  Map.of());
        }
        ConfigurationSection slots = optionalSection(s, "contributions");
        if (slots != null)
          for (String key : slots.getKeys(false)) {
            int index = Integer.parseInt(key);
            if (index < 0 || index >= hunt.contract().count())
              throw new IllegalArgumentException(
                  slots.getCurrentPath() + "." + key + " is outside the encounter");
            hunt = hunt.withContributions(index, Contributions.read(child(slots, key)));
          }
        if (!halls.containsKey(hunt.hall) && !(hunt.complete && REMOVED_HALL.equals(hunt.hall))) {
          throw new IllegalArgumentException("Missing issuing hall for " + player);
        }
        UUID owner = UUID.fromString(player);
        checkEvokerReservation(owner, hunt);
        hunts.put(owner, hunt);
      }
    }
    var gearOwners = new java.util.HashSet<UUID>(partyGear.keySet());
    gearOwners.addAll(soloGear.keySet());
    for (UUID member : gearOwners) {
      Hunt hunt = hunts.get(member);
      if (hunt == null || !hunt.complete())
        throw new IllegalArgumentException("Party equipment has no completed hunt for " + member);
    }
  }

  private static void loadGear(
      YamlConfiguration stored,
      String key,
      Map<UUID, List<org.bukkit.inventory.ItemStack>> destination) {
    var savedGear = optionalSection(stored, key);
    if (savedGear != null)
      for (String id : savedGear.getKeys(false)) {
        var raw = savedGear.get(id);
        var list = raw instanceof List<?> l ? l : List.of(raw);
        var items = new ArrayList<org.bukkit.inventory.ItemStack>();
        for (var value : list) {
          if (!(value instanceof org.bukkit.inventory.ItemStack item) || item.isEmpty())
            throw new IllegalArgumentException("Invalid saved equipment");
          items.add(item);
        }
        if (items.size() > 27) throw new IllegalArgumentException("Invalid saved equipment count");
        destination.put(UUID.fromString(id), List.copyOf(items));
      }
  }

  private Map<UUID, Completion> completionsFor(String contractId, BountyRotation.Round round) {
    CompletedRound saved = completedRounds.get(round.board());
    if (saved == null || !saved.round().equals(round)) return Map.of();
    return saved.huntersByContract().getOrDefault(contractId, Map.of());
  }

  Completion completion(UUID player, String contractId, BountyRotation.Round round) {
    return completionsFor(contractId, round).get(player);
  }

  UUID lockedMember(UUID viewer, String contractId, BountyRotation.Round round) {
    var hunters = completionsFor(contractId, round);
    if (hunters.isEmpty()) return null;
    if (hunters.get(viewer) == Completion.PARTY) return viewer;
    UUID leader = leaderOf(viewer);
    if (hunters.containsKey(leader)) return leader;
    // A solo finisher can replay as a guest. Finishing with any party uses that opportunity.
    for (UUID guest : parties.getOrDefault(leader, Set.of())) {
      if (hunters.get(guest) == Completion.PARTY) return guest;
    }
    return null;
  }

  private String completionId(Hunt hunt) {
    Contract issued = hunt.contract();
    String raw = issued.id();
    if (raw != null && raw.contains("/") && !raw.contains(".")) return raw;
    // Older hunts stored a local ID or only a name. Require a unique match on the issuing board.
    Hall hall = halls.get(hunt.hall());
    if (hall == null) return null;
    var matches =
        profiles
            .getOrDefault(hall.profile(), Map.of())
            .getOrDefault(hunt.rank(), List.of())
            .stream()
            .filter(
                c ->
                    (raw != null && (hall.profile() + "/" + raw).equals(c.id()))
                        || ((raw == null || raw.equals(issued.name()))
                            && issued.name().equals(c.name())))
            .map(Contract::id)
            .distinct()
            .toList();
    return matches.size() == 1 ? matches.getFirst() : null;
  }

  private void saveCompletion(
      Hunt hunt, Set<UUID> members, Completion kind, BountyRotation.Round round)
      throws IOException {
    String id = completionId(hunt);
    if (id == null) {
      save();
      return;
    }
    CompletedRound previous = completedRounds.get(round.board());
    var contracts =
        previous != null && previous.round().equals(round)
            ? new HashMap<>(previous.huntersByContract())
            : new HashMap<String, Map<UUID, Completion>>();
    var hunters = new HashMap<>(contracts.getOrDefault(id, Map.of()));
    for (UUID member : members) {
      if (kind == Completion.PARTY) hunters.put(member, kind);
      else hunters.putIfAbsent(member, kind);
    }
    contracts.put(id, hunters);
    completedRounds.put(round.board(), new CompletedRound(round, contracts));
    try {
      save();
    } catch (IOException | RuntimeException failure) {
      if (previous == null) completedRounds.remove(round.board());
      else completedRounds.put(round.board(), previous);
      throw failure;
    }
  }

  void completeSolo(
      UUID owner,
      Hunt completed,
      List<org.bukkit.inventory.ItemStack> loot,
      BountyRotation.Round round)
      throws IOException {
    flushWrites();
    Hunt active = hunts.get(owner);
    if (active == null
        || active.complete()
        || !completed.complete()
        || !completed.id().equals(active.id())
        || roster(owner).size() != 1) throw new IllegalStateException("Invalid solo completion");
    soloGear.put(owner, loot.stream().map(org.bukkit.inventory.ItemStack::clone).toList());
    hunts.put(owner, completed);
    try {
      saveCompletion(completed, Set.of(owner), Completion.SOLO, round);
    } catch (IOException | RuntimeException failure) {
      hunts.put(owner, active);
      soloGear.remove(owner);
      throw failure;
    }
  }

  long cooldownRemaining(UUID player, Rank rank, long now) {
    Map<Rank, Long> entries = cooldowns.get(player);
    return entries == null ? 0 : Math.max(0, entries.getOrDefault(rank, 0L) - now);
  }

  long forfeitRemaining(UUID player, long now) {
    return Math.max(0, forfeitLockouts.getOrDefault(player, 0L) - now);
  }

  boolean retiredMap(int id) {
    return retiredMaps.contains(id);
  }

  List<Integer> retiredMapIds() {
    return List.copyOf(retiredMaps);
  }

  boolean committedForfeit(UUID delivery) {
    return forfeitedDeliveries.contains(delivery);
  }

  void acknowledgeForfeit(UUID delivery) throws IOException {
    flushWrites();
    if (!forfeitedDeliveries.remove(delivery)) return;
    try {
      save();
    } catch (IOException | RuntimeException failure) {
      forfeitedDeliveries.add(delivery);
      throw failure;
    }
  }

  void forfeitHunt(UUID player, Hunt hunt, long until, UUID delivery) throws IOException {
    flushWrites();
    if (hunts.get(player) != hunt || hunt.complete())
      throw new IllegalStateException("Forfeit requires the active hunt");
    forfeitedDeliveries.add(delivery);
    boolean addedMap = retiredMaps.add(hunt.mapId());
    Hunt previous = hunts.remove(player);
    Long old =
        forfeitLockouts.put(player, Math.max(until, forfeitLockouts.getOrDefault(player, 0L)));
    try {
      save();
    } catch (IOException | RuntimeException failure) {
      forfeitedDeliveries.remove(delivery);
      if (addedMap) retiredMaps.remove(hunt.mapId());
      if (previous != null) hunts.put(player, previous);
      if (old == null) forfeitLockouts.remove(player);
      else forfeitLockouts.put(player, old);
      throw failure;
    }
  }

  boolean resetCooldown(UUID player, Rank rank) throws IOException {
    flushWrites();
    EnumMap<Rank, Long> existing = cooldowns.get(player);
    if ((existing == null || rank != null && !existing.containsKey(rank))
        && !(rank == null && forfeitLockouts.containsKey(player))) {
      return false;
    }
    EnumMap<Rank, Long> previous = existing == null ? null : new EnumMap<>(existing);
    Long oldLockout = rank == null ? forfeitLockouts.remove(player) : null;
    if (rank == null) {
      cooldowns.remove(player);
    } else {
      existing.remove(rank);
    }
    try {
      save();
    } catch (IOException | RuntimeException failure) {
      if (previous != null) cooldowns.put(player, previous);
      if (oldLockout != null) forfeitLockouts.put(player, oldLockout);
      throw failure;
    }
    return true;
  }

  UUID leaderOf(UUID player) {
    return partyLeaders.getOrDefault(player, player);
  }

  Set<UUID> roster(UUID player) {
    UUID leader = partyLeaders.get(player);
    return leader == null ? Set.of(player) : parties.get(leader);
  }

  Hunt huntFor(UUID player) {
    Hunt own = hunts.get(player);
    if (own != null) return own;
    Hunt shared = hunts.get(leaderOf(player));
    return shared != null && !shared.complete() ? shared : null;
  }

  void setParty(UUID leader, java.util.Set<UUID> roster) throws IOException {
    flushWrites();
    var old = parties.get(leader);
    var affected = new java.util.HashSet<>(roster);
    affected.addAll(old == null ? Set.of(leader) : old);
    for (UUID member : affected) {
      Hunt hunt = huntFor(member);
      if (hunt != null && !hunt.complete())
        throw new IllegalArgumentException("Active bounty locks the party roster");
    }
    Set<UUID> next = Set.copyOf(roster);
    if (next.size() >= 2) {
      if (!next.contains(leader) || next.size() > 8)
        throw new IllegalArgumentException("Invalid party");
      for (UUID member : next) {
        UUID current = partyLeaders.get(member);
        if (current != null && !leader.equals(current))
          throw new IllegalArgumentException("Already in a party");
      }
    }
    Map<UUID, UUID> previous = partyLeaders;
    var leaders = new HashMap<>(previous);
    if (old != null) old.forEach(leaders::remove);
    if (next.size() < 2) parties.remove(leader);
    else {
      parties.put(leader, next);
      next.forEach(member -> leaders.put(member, leader));
    }
    partyLeaders = Collections.unmodifiableMap(leaders);
    try {
      save();
    } catch (IOException | RuntimeException failure) {
      partyLeaders = previous;
      if (old == null) parties.remove(leader);
      else parties.put(leader, old);
      throw failure;
    }
  }

  // Resolve again immediately before issue on the server thread. A different party may have
  // accepted while the offer was open. A persisted reservation survives reloads and chunk unloads.
  Contract encounterFor(UUID player, Contract contract) {
    int slot = contract.evokerSlot();
    if (slot < 0) return contract;
    return evokerAvailable(player) ? contract : contract.withWitchReserve(slot);
  }

  private boolean evokerAvailable(UUID player) {
    return roster(player).size() >= 2 && hunts.values().stream().noneMatch(Hunt::reservesEvoker);
  }

  private void checkEvokerReservation(UUID player, Hunt hunt) {
    if (hunt.reservesEvoker() && !evokerAvailable(player))
      throw new IllegalArgumentException("An Evoker requires a party and an unused Evoker slot.");
  }

  void acceptHunt(UUID player, Hunt hunt, long cooldownUntil, BountyRotation.Round round)
      throws IOException {
    flushWrites();
    if (!leaderOf(player).equals(player))
      throw new IllegalArgumentException("Only the party leader may accept");
    checkEvokerReservation(player, hunt);
    if (lockedMember(player, hunt.contract().id(), round) != null)
      throw new IllegalArgumentException(
          "This contract is locked for your roster until the ledger refreshes.");
    var previous = new HashMap<UUID, EnumMap<Rank, Long>>();
    for (UUID member : roster(player)) {
      if (hunts.containsKey(member))
        throw new IllegalArgumentException("A party member already has a bounty");
    }
    for (UUID member : roster(player)) {
      var old = cooldowns.get(member);
      previous.put(member, old == null ? null : new EnumMap<>(old));
      cooldowns
          .computeIfAbsent(member, ignored -> new EnumMap<>(Rank.class))
          .put(hunt.rank(), cooldownUntil);
    }
    try {
      setHunt(player, hunt);
    } catch (IOException | RuntimeException error) {
      previous.forEach(
          (member, old) -> {
            if (old == null) cooldowns.remove(member);
            else cooldowns.put(member, old);
          });
      throw error;
    }
  }

  private List<org.bukkit.inventory.ItemStack> savedGear(UUID member) {
    return partyGear.getOrDefault(member, soloGear.getOrDefault(member, List.of()));
  }

  boolean hasPendingGear(UUID member) {
    return !savedGear(member).isEmpty();
  }

  List<org.bukkit.inventory.ItemStack> pendingGear(UUID member) {
    return savedGear(member).stream().map(org.bukkit.inventory.ItemStack::clone).toList();
  }

  boolean hasPartyPayout(UUID member) {
    return partyGear.containsKey(member);
  }

  void completeParty(
      UUID owner,
      Hunt completed,
      java.util.Set<UUID> contributors,
      Map<UUID, List<org.bukkit.inventory.ItemStack>> equipment,
      BountyRotation.Round round)
      throws IOException {
    flushWrites();
    var roster = roster(owner);
    Hunt current = hunts.get(owner);
    if (current == null
        || current.complete()
        || !completed.complete()
        || !current.id().equals(completed.id()))
      throw new IllegalArgumentException("Invalid party completion");
    if (roster.size() == 1) {
      completeSolo(owner, completed, List.of(), round);
      return;
    }
    var previous = new HashMap<UUID, Hunt>();
    var previousGear = new HashMap<UUID, List<org.bukkit.inventory.ItemStack>>();
    for (UUID member : roster) previous.put(member, hunts.get(member));
    for (UUID member : roster) previousGear.put(member, partyGear.get(member));
    try {
      hunts.remove(owner);
      for (UUID member : roster)
        if (contributors.contains(member)) {
          hunts.put(member, completed);
          if (equipment.containsKey(member))
            partyGear.put(
                member,
                equipment.get(member).stream().map(org.bukkit.inventory.ItemStack::clone).toList());
        }
      saveCompletion(completed, roster, Completion.PARTY, round);
    } catch (IOException | RuntimeException failure) {
      previous.forEach(
          (member, old) -> {
            if (old == null) hunts.remove(member);
            else hunts.put(member, old);
          });
      previousGear.forEach(
          (member, old) -> {
            if (old == null) partyGear.remove(member);
            else partyGear.put(member, old);
          });
      throw failure;
    }
  }

  boolean replaceHunt(UUID owner, Hunt expected, Hunt replacement) throws IOException {
    flushWrites();
    if (hunts.get(owner) != expected) return false;
    setHunt(owner, replacement);
    return true;
  }

  void setHunt(UUID player, Hunt replacement) throws IOException {
    flushWrites();
    Hunt previous = replacement == null ? hunts.remove(player) : hunts.put(player, replacement);
    var gear = replacement == null ? partyGear.remove(player) : null;
    var solo = replacement == null ? soloGear.remove(player) : null;
    try {
      save();
    } catch (IOException | RuntimeException error) {
      if (gear != null) partyGear.put(player, gear);
      if (solo != null) soloGear.put(player, solo);
      if (previous == null) {
        hunts.remove(player);
      } else {
        hunts.put(player, previous);
      }
      throw error;
    }
  }

  void addHall(Hall hall) throws IOException {
    flushWrites();
    if (halls.putIfAbsent(hall.id(), hall) != null)
      throw new IllegalArgumentException("Guild hall already exists: " + hall.id());
    try {
      save();
    } catch (IOException | RuntimeException error) {
      halls.remove(hall.id);
      throw error;
    }
  }

  /** Return the current registration, preserving its identity for short-lived station sessions. */
  Hall requireRegisteredHall(Hall expected) {
    Hall registered = halls.get(expected.id());
    if (!expected.equals(registered))
      throw new IllegalStateException("Missing or changed guild hall: " + expected.id());
    return registered;
  }

  void updateHall(Hall hall) throws IOException {
    flushWrites();
    Hall previous = halls.replace(hall.id(), hall);
    if (previous == null) throw new IllegalArgumentException("Missing guild hall: " + hall.id());
    try {
      save();
    } catch (IOException | RuntimeException failure) {
      halls.replace(hall.id(), previous);
      throw failure;
    }
  }

  Map<UUID, Hunt> unregisterHall(Hall hall) throws IOException {
    flushWrites();
    if (!hall.equals(halls.get(hall.id())))
      throw new IllegalArgumentException("Missing or changed guild hall: " + hall.id());
    Map<UUID, Hunt> affected = new HashMap<>();
    hunts.forEach(
        (player, hunt) -> {
          if (hunt.hall.equals(hall.id)) {
            affected.put(player, hunt);
          }
        });
    var addedMaps = new java.util.HashSet<Integer>();
    for (var entry : affected.entrySet()) {
      if (entry.getValue().complete) {
        hunts.put(entry.getKey(), entry.getValue().claimWithoutHall());
      } else {
        hunts.remove(entry.getKey());
        if (retiredMaps.add(entry.getValue().mapId())) addedMaps.add(entry.getValue().mapId());
      }
    }
    halls.remove(hall.id);
    try {
      save();
    } catch (IOException | RuntimeException failure) {
      halls.put(hall.id, hall);
      hunts.putAll(affected);
      retiredMaps.removeAll(addedMaps);
      throw failure;
    }
    return affected;
  }

  void save() throws IOException {
    if (draft) return;
    flushWrites();
    writeState(gearYaml().saveToString());
  }

  private YamlConfiguration gearYaml() {
    YamlConfiguration stored = new YamlConfiguration();
    var savedGear = stored.createSection("party-gear");
    partyGear.forEach((member, item) -> savedGear.set(member.toString(), item));
    var solo = stored.createSection("solo-gear");
    soloGear.forEach((member, items) -> solo.set(member.toString(), items));
    return stored;
  }

  private void writeState(String gear) throws IOException {
    YamlConfiguration stored = new YamlConfiguration();
    var savedParties = stored.createSection("parties");
    parties.forEach(
        (leader, roster) ->
            savedParties.set(
                leader.toString(), roster.stream().map(UUID::toString).sorted().toList()));
    ConfigurationSection savedHalls = stored.createSection("halls");
    halls.forEach(
        (id, hall) -> {
          ConfigurationSection s = savedHalls.createSection(id);
          s.set("name", hall.name);
          s.set("profile", hall.profile);
          s.set("world", hall.world.toString());
          s.set("x", hall.x);
          s.set("floor", hall.floor);
          s.set("z", hall.z);
          s.set("facing", hall.facing.name());
          s.set("layout", hall.layout.id);
          s.set("requires-original-terrain", hall.requiresOriginalTerrain());
          if (hall.layout.structureVersion() > 1)
            s.set("structure-version", hall.structureVersion());
          if (hall.layout.boardVersion() > 1) s.set("board-layout-version", hall.boardVersion());
          if (hall.layout == HallLayout.FROSTLINE) {
            s.set("legacy-frostline-boards", hall.legacyFrostlineBoards());
          }
        });
    ConfigurationSection savedHunts = stored.createSection("hunts");
    hunts.forEach(
        (player, hunt) -> {
          ConfigurationSection s = savedHunts.createSection(player.toString());
          s.set("id", hunt.id.toString());
          s.set("hall", hunt.hall);
          s.set("rank", hunt.rank.name());
          hunt.contract.write(s.createSection("contract"));
          s.set("x", hunt.x);
          s.set("z", hunt.z);
          s.set("radius", hunt.radius);
          s.set("map", hunt.mapId);
          writePoint(s, "site", hunt.site);
          writePoint(s, "last-position", hunt.lastPosition);
          s.set("target", hunt.target == null ? null : hunt.target.toString());
          s.set("complete", hunt.complete);
          s.set("reinforcements", hunt.reinforcements);
          hunt.contributions.forEach(
              (index, value) -> value.write(s.createSection("contributions." + index)));
          if (hunt.contract().pack()) {
            var members = s.createSection("members");
            for (int i = 0; i < hunt.members().size(); i++) {
              MemberState m = hunt.members().get(i);
              var member = members.createSection(Integer.toString(i));
              member.set("entity", m.entity() == null ? null : m.entity().toString());
              member.set("defeated", m.defeated());
              writePoint(member, "position", m.position());
            }
            s.set(
                "participants", hunt.participants().stream().map(UUID::toString).sorted().toList());
          }
        });
    stored.set("reward-defaults-updated", true);
    stored.set("retired-maps", List.copyOf(retiredMaps));
    stored.set(
        "forfeited-deliveries", forfeitedDeliveries.stream().map(UUID::toString).sorted().toList());
    ConfigurationSection savedCooldowns = stored.createSection("cooldowns");
    long now = System.currentTimeMillis();
    var records = stored.createSection("completed-contracts");
    for (CompletedRound saved : completedRounds.values()) {
      var round = saved.round();
      if (round.expired(now)) continue;
      var entry = records.createSection(round.board());
      entry.set("index", round.index());
      entry.set("next-at", round.nextAt());
      entry.set("seed", round.seed());
      var contracts = entry.createSection("contracts");
      saved
          .huntersByContract()
          .forEach(
              (id, players) -> {
                var entries = contracts.createSection(id);
                players.forEach((player, kind) -> entries.set(player.toString(), kind.name()));
              });
    }
    ConfigurationSection savedLockouts = stored.createSection("forfeit-lockouts");
    forfeitLockouts.forEach(
        (player, until) -> {
          if (until > now) savedLockouts.set(player.toString(), until);
        });
    cooldowns.forEach(
        (player, entries) ->
            entries.forEach(
                (rank, until) -> {
                  if (until > now) {
                    savedCooldowns.set(player + "." + rank, until);
                  }
                }));
    DurableFiles.publish(
        file,
        temp -> {
          try (var out = Files.newBufferedWriter(temp)) {
            out.write(gear);
            out.write(stored.saveToString());
          }
        });
    completedRounds.values().removeIf(saved -> saved.round().expired(now));
    forfeitLockouts.values().removeIf(until -> until <= now);
    cooldowns
        .values()
        .removeIf(
            entries -> {
              entries.values().removeIf(until -> until <= now);
              return entries.isEmpty();
            });
  }

  static void saveYaml(YamlConfiguration yaml, Path destination) throws IOException {
    DurableFiles.publish(destination, temp -> yaml.save(temp.toFile()));
  }

  static ConfigurationSection optionalSection(ConfigurationSection parent, String key) {
    return parent.contains(key) ? child(parent, key) : null;
  }

  private static String field(ConfigurationSection parent, String key) {
    String path = parent.getCurrentPath();
    return path == null || path.isEmpty() ? key : path + "." + key;
  }

  static <T> List<T> savedList(ConfigurationSection parent, String key, Class<T> type) {
    if (!parent.contains(key)) return List.of();
    if (!(parent.get(key) instanceof List<?> values) || !values.stream().allMatch(type::isInstance))
      throw new IllegalArgumentException(
          field(parent, key) + " must be a list of " + type.getSimpleName());
    return values.stream().map(type::cast).toList();
  }

  private static int savedInt(ConfigurationSection parent, String key) {
    if (!parent.isInt(key))
      throw new IllegalArgumentException(field(parent, key) + " must be an integer");
    return parent.getInt(key);
  }

  private static long savedTime(ConfigurationSection parent, String key) {
    if (!parent.contains(key)) return 0;
    if (!parent.isLong(key) && !parent.isInt(key))
      throw new IllegalArgumentException(field(parent, key) + " must be an integer timestamp");
    return parent.getLong(key);
  }

  private static boolean savedBoolean(ConfigurationSection parent, String key, boolean fallback) {
    if (!parent.contains(key)) return fallback;
    if (!parent.isBoolean(key))
      throw new IllegalArgumentException(field(parent, key) + " must be true or false");
    return parent.getBoolean(key);
  }

  static ConfigurationSection child(ConfigurationSection parent, String key) {
    ConfigurationSection section = parent.getConfigurationSection(key);
    if (section == null) {
      throw new IllegalArgumentException(
          "Expected a configuration section at " + field(parent, key));
    }
    return section;
  }

  static String required(ConfigurationSection section, String key) {
    String value = section.getString(key);
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("Missing " + section.getCurrentPath() + "." + key);
    }
    return value;
  }

  private static Point readPoint(ConfigurationSection section) {
    return section == null
        ? null
        : new Point(savedInt(section, "x"), savedInt(section, "y"), savedInt(section, "z"));
  }

  private static void writePoint(ConfigurationSection section, String key, Point point) {
    if (point != null) {
      ConfigurationSection position = section.createSection(key);
      position.set("x", point.x);
      position.set("y", point.y);
      position.set("z", point.z);
    }
  }
}
