package org.bukkit.plugin.java;

import java.io.File;
import java.io.InputStream;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.PluginBase;
import org.bukkit.plugin.PluginDescriptionFile;
import io.papermc.paper.plugin.configuration.PluginMeta;

/** Test-only lifecycle shell. Compiled separately after production against the unmodified API. */
public abstract class JavaPlugin extends PluginBase {
    private final YamlConfiguration config = new YamlConfiguration();
    private final PluginDescriptionFile description = descriptor();

    private PluginDescriptionFile descriptor() {
        try {
            var source = new File(getClass().getProtectionDomain().getCodeSource().getLocation().toURI());
            if (source.isFile()) {
                try (var jar = new java.util.jar.JarFile(source);
                     var stream = jar.getInputStream(jar.getJarEntry("plugin.yml"))) {
                    return new PluginDescriptionFile(stream);
                }
            }
            return new PluginDescriptionFile(getClass().getSimpleName(), "fixture", getClass().getName());
        } catch (Exception failure) {
            throw new IllegalStateException("Unreadable fixture descriptor", failure);
        }
    }

    protected File getFile() {
        try { return new File(getClass().getProtectionDomain().getCodeSource().getLocation().toURI()); }
        catch (java.net.URISyntaxException failure) { throw new IllegalStateException(failure); }
    }
    public final File getDataFolder() { return new File("."); }
    public final Server getServer() { return Bukkit.getServer(); }
    public boolean isEnabled() { return true; }
    public PluginDescriptionFile getDescription() { return description; }
    public PluginMeta getPluginMeta() { return description; }
    public FileConfiguration getConfig() { return config; }
    public InputStream getResource(String name) { return getClass().getResourceAsStream("/" + name); }
    public void saveResource(String name, boolean replace) {
        var file = getDataFolder().toPath().resolve(name);
        if (!replace && java.nio.file.Files.exists(file)) return;
        try (var input = getResource(name)) {
            java.nio.file.Files.copy(input,file,java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }
    }
    public Logger getLogger() { return Logger.getLogger(getName()); }
}
