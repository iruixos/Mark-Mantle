package com.iruixos.markandmantle;

import com.iruixos.markandmantle.GuildData.Point;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

/** Read committed placement history from known CoreProtect schemas. */
final class CoreProtectHistory {
    private static final Pattern PREFIX = Pattern.compile("[A-Za-z0-9_]*");
    // This query reads internal tables. API 13 alone does not guarantee the same schema.
    private static final Map<String, Set<String>> BACKENDS = Map.of(
            "24.1", Set.of("SQLITE", "MYSQL", "DUCKDB"),
            "25.0+local.060d4da.mc26.4.1", Set.of("SQLITE", "DUCKDB"));

    private static Class<?> historyConfig(Plugin plugin) throws ReflectiveOperationException {
        Set<String> supported = BACKENDS.get(plugin.getPluginMeta().getVersion());
        if (supported == null) return null;
        Object api = plugin.getClass().getMethod("getAPI").invoke(plugin);
        if (api == null || !Boolean.TRUE.equals(api.getClass().getMethod("isEnabled").invoke(api))
                || !Integer.valueOf(13).equals(api.getClass().getMethod("APIVersion").invoke(api))) return null;
        Class<?> config = plugin.getClass().getClassLoader().loadClass("net.coreprotect.config.ConfigHandler");
        return supported.contains(String.valueOf(config.getField("databaseType").get(null))) ? config : null;
    }

    static String status(boolean enabled) {
        if (!enabled) return "disabled in configuration";
        Plugin cp = Bukkit.getPluginManager().getPlugin("CoreProtect");
        if (cp == null) return "not installed";
        try {
            if (cp.isEnabled() && historyConfig(cp) != null) return "available for new bounty site surveys";
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // An incompatible installation offers no historical evidence.
        }
        return "history unavailable";
    }

    static Optional<Point> findPlacement(Plugin plugin, String world, int x, int z, int radius) {
        try {
            Class<?> config = historyConfig(plugin);
            if (config == null || !config.getField("databaseReachable").getBoolean(null)) return Optional.empty();
            String prefix = (String) config.getField("prefix").get(null);
            if (prefix == null || !PREFIX.matcher(prefix).matches()) return Optional.empty();
            Class<?> database = plugin.getClass().getClassLoader().loadClass("net.coreprotect.database.Database");
            try (Connection connection = (Connection) database.getMethod("getConnection", boolean.class, int.class)
                    .invoke(null, false, 1000)) {
                if (connection == null) return Optional.empty();
                // CoreProtect also stores fluid, growth and other environmental events as action=1.
                // Exclude only recognised causes without a UUID. Unresolved actors still protect a site.
                String sql = "SELECT b.x,b.y,b.z FROM " + prefix + "block b JOIN " + prefix + "world w ON w.id=b.wid"
                        + " WHERE w.world=? AND b.action=1 AND b.x BETWEEN ? AND ? AND b.z BETWEEN ? AND ?"
                        + " AND NOT EXISTS (SELECT 1 FROM " + prefix + "user u WHERE u.rowid=b.user"
                        + " AND (u.uuid IS NULL OR u.uuid='') AND u.user IN"
                        + " ('#water','#lava','#vine','#amethyst','#gravity','#fire','#enderman')) LIMIT 1";
                try (var query = connection.prepareStatement(sql)) {
                    query.setQueryTimeout(8);
                    query.setString(1, world);
                    query.setLong(2, (long) x - radius);
                    query.setLong(3, (long) x + radius);
                    query.setLong(4, (long) z - radius);
                    query.setLong(5, (long) z + radius);
                    try (var rows = query.executeQuery()) {
                        return rows.next() ? Optional.of(new Point(rows.getInt(1), rows.getInt(2), rows.getInt(3)))
                                : Optional.empty();
                    }
                }
            }
        } catch (ReflectiveOperationException | SQLException | RuntimeException | LinkageError unavailable) {
            return Optional.empty();
        }
    }
}
