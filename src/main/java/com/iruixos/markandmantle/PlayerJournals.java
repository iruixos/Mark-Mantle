package com.iruixos.markandmantle;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.representer.Representer;

/**
 * Only the foreground owns live player state. The history worker opens independent file
 * generations.
 */
final class PlayerJournals {
  private record Shard(YamlConfiguration state, byte[] digest, boolean normalized) {}

  static final class Unavailable extends IllegalStateException {
    Unavailable(String message, Throwable cause) {
      super(message, cause);
    }
  }

  private final Path directory, legacy, imported;
  private final Consumer<YamlConfiguration> normalize;
  private final Consumer<String> report;
  private final Set<String> reported = ConcurrentHashMap.newKeySet();
  private final Shard empty = new Shard(new YamlConfiguration(), null, true);
  private final Map<UUID, Shard> online = new HashMap<>();
  private final LinkedHashMap<UUID, Shard> recent = new LinkedHashMap<>(16, 0.75f, true);
  private static final int RECENT_LIMIT = 64;
  // Null until the legacy roster is known. A failed individual import blocks just that missing
  // shard.
  private volatile Set<UUID> missingLegacy;
  private volatile boolean importing, closed;

  PlayerJournals(Path dataFolder, Consumer<YamlConfiguration> normalize, Consumer<String> report)
      throws IOException {
    this.normalize = normalize;
    this.report = report;
    directory = DurableFiles.directory(dataFolder.resolve("guild-progress"));
    legacy = dataFolder.resolve("guild-progress.yml");
    imported = directory.resolve(".legacy-imported");
    importing =
        !Files.isRegularFile(imported) && !Files.notExists(legacy, LinkOption.NOFOLLOW_LINKS);
    missingLegacy = importing ? null : Set.of();
  }

  void join(UUID id) {
    if (!online.containsKey(id)) online.put(id, recent.remove(id));
  }

  void quit(UUID id) {
    online.remove(id);
    recent.remove(id);
  }

  boolean importing() {
    return importing;
  }

  void close() {
    closed = true;
  }

  private void cache(UUID id, Shard shard) {
    if (online.containsKey(id)) online.put(id, shard);
    else {
      recent.put(id, shard);
      if (recent.size() > RECENT_LIMIT) recent.pollFirstEntry();
    }
  }

  YamlConfiguration get(UUID id) {
    return shard(id).state();
  }

  private Shard shard(UUID id) {
    Shard cached = online.containsKey(id) ? online.get(id) : recent.get(id);
    if (cached != null) return cached;
    Path file = directory.resolve(id + ".yml");
    try {
      // Observe the import barrier before testing absence. A worker might publish this very shard.
      Set<UUID> unresolved = missingLegacy;
      if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
        if (unresolved == null || unresolved.contains(id)) {
          String reason =
              importing
                  ? "Legacy guild journals are being imported. Try again shortly."
                  : "This legacy guild journal needs an administrator's attention.";
          throw new Unavailable(reason, null);
        }
        cached = empty;
      } else {
        byte[] bytes = readShard(file);
        var reader =
            new InputStreamReader(
                new ByteArrayInputStream(bytes), StandardCharsets.UTF_8.newDecoder());
        var state = playerState(document(reader));
        cached = new Shard(state, digest(bytes), false);
        reported.remove(file.toString());
      }
    } catch (IOException failure) {
      problem(file.toString(), failure);
      throw new Unavailable(
          "Guild journal for " + id + " could not be read. Contact an administrator.", failure);
    }
    cache(id, cached);
    return cached;
  }

  private void problem(String source, Exception failure) {
    if (reported.add(source))
      report.accept("Could not read or import guild journal " + source + ": " + failure);
  }

  // Journals contain plain YAML. A worker must never invoke Bukkit's object deserializers.
  private static byte[] readShard(Path file) throws IOException {
    if (!Files.isRegularFile(file))
      throw new IOException("Expected a regular journal file at " + file);
    return Files.readAllBytes(file);
  }

  private static Map<?, ?> document(Reader reader) throws IOException {
    return document(reader, true);
  }

  private static Map<?, ?> document(Reader reader, boolean individual) throws IOException {
    var options = new LoaderOptions();
    options.setAllowDuplicateKeys(false);
    options.setCodePointLimit(
        Integer.MAX_VALUE); // Older monolithic journals can exceed SnakeYAML's default.
    try {
      var dump = new DumperOptions();
      var parser = new Yaml(new SafeConstructor(options), new Representer(dump), dump, options);
      var documents = parser.loadAll(reader).iterator();
      if (!documents.hasNext()) {
        // An override reset can legitimately empty one journal. A truncated roster
        // must never mark a migration complete and mask a subsequently restored file.
        if (individual) return Map.of();
        throw new IOException("Missing legacy players document");
      }
      Object value = documents.next();
      if (documents.hasNext()) throw new IOException("Expected a single YAML document");
      if (value instanceof Map<?, ?> map) return map;
      throw new IOException("Expected a YAML mapping");
    } catch (RuntimeException malformed) {
      throw new IOException("Invalid YAML: " + malformed.getMessage(), malformed);
    }
  }

  private static YamlConfiguration playerState(Map<?, ?> map) throws IOException {
    var state = new YamlConfiguration();
    try {
      copyMap(map, state, Collections.newSetFromMap(new IdentityHashMap<>()));
      if (state.contains("rank")) GuildData.Rank.valueOf(state.getString("rank"));
      if (state.contains("override")) GuildData.Rank.valueOf(state.getString("override"));
      if (state.contains("paperwork")) GuildProgression.Paper.valueOf(state.getString("paperwork"));
      for (String key : List.of("history", "counts", "unlocked"))
        if (state.contains(key) && !state.isConfigurationSection(key))
          throw new IllegalArgumentException(key);
      var unlocked = state.getConfigurationSection("unlocked");
      if (unlocked != null) {
        for (String key : unlocked.getKeys(false)) {
          if (!unlocked.isBoolean(key)) throw new IllegalArgumentException("unlocked." + key);
        }
      }
      nonnegativeFields(state, "reputation");
      var counts = state.getConfigurationSection("counts");
      if (counts != null)
        for (String key : counts.getKeys(false))
          nonnegativeFields(GuildData.child(counts, key), "contracts", "targets");
      var history = state.getConfigurationSection("history");
      if (history != null)
        for (String key : history.getKeys(false))
          integerFields(
              GuildData.child(history, key), "map", "x", "z", "time", "targets", "reputation");
    } catch (RuntimeException malformed) {
      throw new IOException("Invalid player journal field: " + malformed.getMessage(), malformed);
    }
    return state;
  }

  private static void nonnegativeFields(ConfigurationSection row, String... keys) {
    integerFields(row, keys);
    for (String key : keys) {
      if (row.getLong(key) < 0)
        throw new IllegalArgumentException(row.getCurrentPath() + "." + key);
    }
  }

  private static void integerFields(ConfigurationSection row, String... keys) {
    for (String key : keys) {
      if (row.contains(key) && !row.isInt(key) && !row.isLong(key))
        throw new IllegalArgumentException(row.getCurrentPath() + "." + key);
    }
  }

  private static void copyMap(Map<?, ?> from, ConfigurationSection to, Set<Map<?, ?>> ancestors)
      throws IOException {
    if (!ancestors.add(from)) throw new IOException("Recursive journal mapping");
    for (var entry : from.entrySet()) {
      if (!(entry.getKey() instanceof String key) || key.isEmpty() || key.equals("=="))
        throw new IOException("Invalid journal field " + entry.getKey());
      if (entry.getValue() instanceof Map<?, ?> child)
        copyMap(child, to.createSection(key), ancestors);
      else to.set(key, entry.getValue());
    }
    ancestors.remove(from);
  }

  private static byte[] digest(byte[] bytes) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(bytes);
    } catch (NoSuchAlgorithmException impossible) {
      throw new AssertionError(impossible);
    }
  }

  private final Map<UUID, GuildWrites.Pending> updating = new HashMap<>();

  void awaitChange(UUID id) {
    GuildWrites.Pending pending = updating.get(id);
    if (pending != null) pending.publish();
  }

  void confirm(UUID id) throws IOException {
    Path file = directory.resolve(id + ".yml");
    awaitChange(id);
    try {
      verifyCurrent(file, shard(id));
    } catch (IOException failure) {
      forget(id);
      throw failure;
    }
    DurableFiles.syncFile(file);
  }

  void change(UUID id, Consumer<YamlConfiguration> operation) throws IOException {
    changeLater(id, operation, null, () -> {}, failure -> {});
  }

  void changeLater(
      UUID id,
      Consumer<YamlConfiguration> operation,
      GuildWrites writes,
      Runnable committed,
      Consumer<Exception> failed)
      throws IOException {
    awaitChange(id);
    Shard prior = shard(id);
    Path file = directory.resolve(id + ".yml");
    var next = new YamlConfiguration();
    copy(prior.state(), next);
    operation.accept(next);
    if (!prior.normalized()) normalize.accept(next);
    // Personal journals contain only plain values. This private copy can be encoded on the worker.
    var result = new Shard[1];
    GuildWrites.Write write =
        () -> {
          byte[] bytes = next.saveToString().getBytes(StandardCharsets.UTF_8);
          if (prior.digest() == null) {
            try {
              DurableFiles.create(file, temp -> Files.write(temp, bytes));
            } catch (FileAlreadyExistsException changed) {
              throw new IOException(
                  "Guild journal appeared on disk; retry after reading " + file, changed);
            }
          } else {
            verifyCurrent(file, prior);
            DurableFiles.publish(file, temp -> Files.write(temp, bytes));
          }
          result[0] = new Shard(next, digest(bytes), true);
        };
    if (writes == null) {
      try {
        write.run();
      } catch (IOException failure) {
        forget(id);
        throw failure;
      }
      cache(id, result[0]);
      committed.run();
      return;
    }
    updating.put(
        id,
        writes.submit(
            write,
            () -> {
              updating.remove(id);
              cache(id, result[0]);
              committed.run();
            },
            failure -> {
              updating.remove(id);
              forget(id);
              failed.accept(failure);
            }));
  }

  private static void verifyCurrent(Path file, Shard prior) throws IOException {
    if (!Arrays.equals(prior.digest(), digest(readShard(file))))
      throw new IOException("Guild journal changed on disk; retry after reading " + file);
  }

  private void forget(UUID id) {
    if (online.containsKey(id)) online.put(id, null);
    else recent.remove(id);
  }

  /** Runs on the startup worker. No scanned shard is ever installed in either foreground cache. */
  void scan(Consumer<YamlConfiguration> visitor) {
    if (closed) return;
    if (importing) importLegacy();
    try (var files = Files.newDirectoryStream(directory, "*.yml")) {
      for (Path file : files) {
        if (closed) return;
        try {
          String name = file.getFileName().toString();
          UUID id = UUID.fromString(name.substring(0, name.length() - 4));
          if (!name.equals(id + ".yml")) throw new IOException("Noncanonical journal filename");
          if (!Files.isRegularFile(file)) throw new IOException("Expected a regular file");
          try (var reader = Files.newBufferedReader(file)) {
            visitor.accept(playerState(document(reader)));
            reported.remove(file.toString());
          }
        } catch (IOException | IllegalArgumentException failure) {
          problem(file.toString(), failure);
        }
      }
    } catch (IOException failure) {
      throw new UncheckedIOException("Could not enumerate " + directory, failure);
    }
  }

  private void importLegacy() {
    try {
      if (!Files.isRegularFile(legacy)) throw new IOException("Expected a regular file");
      Map<?, ?> root;
      try (var reader = Files.newBufferedReader(legacy)) {
        root = document(reader, false);
      }
      Object players = root.get("players");
      if (players == null && root.isEmpty()) players = Map.of();
      if (!(players instanceof Map<?, ?> roster))
        throw new IOException("Expected a players mapping");
      var failed = new HashSet<UUID>();
      boolean complete = true;
      for (var entry : roster.entrySet()) {
        if (closed) return;
        UUID id = null;
        try {
          id = UUID.fromString(String.valueOf(entry.getKey()));
          Path file = directory.resolve(id + ".yml");
          if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) continue;
          if (!(entry.getValue() instanceof Map<?, ?> row))
            throw new IOException("Expected a player mapping");
          var state = playerState(row);
          normalize.accept(state);
          DurableFiles.create(file, temp -> state.save(temp.toFile()));
        } catch (FileAlreadyExistsException claimed) {
          // A newer shard always takes precedence, including after an interrupted upgrade.
        } catch (IOException | IllegalArgumentException failure) {
          complete = false;
          if (id != null) failed.add(id);
          problem(legacy + " players." + entry.getKey(), failure);
        }
      }
      if (complete && !closed) DurableFiles.publish(imported, temp -> {});
      missingLegacy = Set.copyOf(failed);
    } catch (IOException failure) {
      problem(legacy.toString(), failure);
    } finally {
      importing = false;
    }
  }

  private static void copy(ConfigurationSection source, ConfigurationSection target) {
    for (var entry : source.getValues(false).entrySet()) {
      if (entry.getValue() instanceof ConfigurationSection child)
        copy(child, target.createSection(entry.getKey()));
      else target.set(entry.getKey(), entry.getValue());
    }
  }
}
