package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Contract;
import com.iruixos.markandmantle.GuildData.Hall;
import com.iruixos.markandmantle.GuildData.Rank;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Hall and player catalogues can differ while sharing a profile's rank refresh. */
final class BountyRotation {
    enum Mode { GLOBAL, PER_HALL, PER_PLAYER }
    // The seed distinguishes a fresh board after restarting with persist-rotation disabled.
    record Round(String board, long index, long nextAt, long seed) {
        boolean expired(long now) { return nextAt >= 0 && nextAt <= now; }
    }
    record Window(Round round, List<Contract> contracts) {}
    private final boolean enabled, avoidRepeats, persistent;
    private final Mode mode;
    private final Map<Rank, Long> intervals = new EnumMap<>(Rank.class);
    private final Map<Rank, Integer> counts = new EnumMap<>(Rank.class);
    private final Map<String, Long> offsets = new HashMap<>();
    private final Path state;
    private final long seed;

    BountyRotation(MarkAndMantle plugin) throws IOException, InvalidConfigurationException {
        Path config = plugin.getDataFolder().toPath().resolve("config.yml");
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(config.toFile());
        var defaults = plugin.getConfig().getDefaults().getConfigurationSection("bounty-rotation");
        boolean changed = false;
        if (yaml.contains("bounty-rotation") && !yaml.isConfigurationSection("bounty-rotation"))
            throw new IllegalArgumentException("bounty-rotation must be a section");
        for (var entry : defaults.getValues(true).entrySet()) {
            if (entry.getValue() instanceof org.bukkit.configuration.ConfigurationSection) continue;
            String key = "bounty-rotation." + entry.getKey();
            if (!yaml.contains(key)) { yaml.set(key, entry.getValue()); changed = true; }
        }
        var c = GuildData.child(yaml, "bounty-rotation");
        for (String key : List.of("enabled", "avoid-consecutive-repeats", "persist-rotation")) {
            if (!c.isBoolean(key)) throw new IllegalArgumentException("bounty-rotation." + key + " must be true or false");
        }
        enabled = c.getBoolean("enabled");
        avoidRepeats = c.getBoolean("avoid-consecutive-repeats");
        persistent = c.getBoolean("persist-rotation");
        mode = Mode.valueOf(GuildData.required(c, "mode").toUpperCase(Locale.ROOT));
        for (Rank rank : Rank.values()) {
            String interval = "interval-minutes." + rank, count = "available-contracts." + rank;
            if (!c.isInt(interval) || c.getInt(interval) < 1 || c.getInt(interval) > 10080)
                throw new IllegalArgumentException("bounty-rotation." + interval + " must be 1–10080");
            if (!c.isInt(count) || c.getInt(count) < 1 || c.getInt(count) > 25)
                throw new IllegalArgumentException("bounty-rotation." + count + " must be 1–25");
            intervals.put(rank, c.getInt(interval) * 60_000L);
            counts.put(rank, c.getInt(count));
        }
        if (changed) GuildData.saveYaml(yaml, config);
        state = plugin.getDataFolder().toPath().resolve("bounty-rotation-state.yml");
        seed = persistent ? 0x4d61726b4d616e74L : new Random().nextLong();
        if (persistent && Files.exists(state)) {
            YamlConfiguration saved = new YamlConfiguration(); saved.load(state.toFile());
            var section = GuildData.optionalSection(saved, "offsets");
            if (section != null) for (String key : section.getKeys(false)) {
                if (section.isLong(key) || section.isInt(key)) offsets.put(key, section.getLong(key));
                else throw new IllegalArgumentException("Invalid rotation offset " + key);
            }
        }
    }

    Round round(String profile, Rank rank, long now) {
        long interval = intervals.get(rank);
        long epoch = enabled ? Math.floorDiv(now, interval) : 0;
        String board = key(profile, rank);
        return new Round(board, epoch + offsets.getOrDefault(board, 0L), enabled ? (epoch + 1) * interval : -1, seed);
    }

    Window window(Hall hall, Rank rank, UUID player, List<Contract> catalogue, long now) {
        Round round = round(hall.profile(), rank, now);
        long version = round.index();
        String scope = switch (mode) {
            case GLOBAL -> hall.profile();
            case PER_HALL -> hall.profile() + "/" + hall.id();
            case PER_PLAYER -> hall.profile() + "/" + player;
        };
        List<Contract> ordered = new ArrayList<>(catalogue);
        ordered.sort(Comparator.comparing(Contract::id));
        long scopeSeed = seed ^ ((long) scope.hashCode() << 32) ^ rank.ordinal();
        int count = Math.min(counts.get(rank), ordered.size());
        Collections.shuffle(ordered, new Random(avoidRepeats ? scopeSeed : scopeSeed ^ (version * 0x9E3779B97F4A7C15L)));
        int start = avoidRepeats ? (int) Math.floorMod(Math.floorMod(version, ordered.size()) * (long) count, ordered.size()) : 0;
        List<Contract> choices = new ArrayList<>(count);
        for (int i = 0; i < count; i++) choices.add(ordered.get((start + i) % ordered.size()));
        return new Window(round, List.copyOf(choices));
    }

    void refresh(String profile, Collection<Rank> ranks) throws IOException {
        Map<String, Long> edited = new HashMap<>(offsets);
        for (Rank rank : ranks) edited.merge(key(profile, rank), 1L, Long::sum);
        if (persistent) {
            YamlConfiguration saved = new YamlConfiguration();
            edited.forEach((k,v) -> saved.set("offsets." + k, v));
            GuildData.saveYaml(saved, state);
        }
        offsets.clear(); offsets.putAll(edited);
    }

    private static String key(String profile, Rank rank) { return profile + ":" + rank; }
}
