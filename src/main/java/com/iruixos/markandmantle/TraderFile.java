package com.iruixos.markandmantle;

import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import org.bukkit.configuration.MemoryConfiguration;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.nodes.*;

/** Only the trader schema is accepted from the network. Never deserialize a Bukkit object from a link. */
final class TraderFile {
    record Offer(String item, EmeraldPrice price) {}
    record Shop(Map<String,Offer> offers, CurrencyExchange exchange) {}
    private final Path file;

    TraderFile(Path directory) { file = directory.resolve("guild-trader.yml"); }

    String read() throws IOException {
        try (var stream = Files.newInputStream(file)) {
            byte[] bytes = stream.readNBytes(TraderCode.MAX_BYTES + 1);
            if (bytes.length > TraderCode.MAX_BYTES) throw new IOException("guild-trader.yml exceeds 256 KiB");
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        }
    }

    void save(String original, String replacement) throws IOException {
        if (!read().equals(original)) throw new IOException("The file changed during review");
        Path backup = file.resolveSibling("guild-trader.yml.bak");
        DurableFiles.publish(backup, temp -> Files.writeString(temp, original));
        Path temp = DurableFiles.prepare(file, path -> Files.writeString(path, replacement));
        try {
            if (!read().equals(original)) throw new IOException("The file changed during backup");
            DurableFiles.commitPrepared(temp, file);
        } finally { Files.deleteIfExists(temp); }
    }

    static Shop parse(String yaml) {
        if (yaml.getBytes(StandardCharsets.UTF_8).length > TraderCode.MAX_BYTES)
            throw new IllegalArgumentException("Shop exceeds 256 KiB.");
        var options = new LoaderOptions();
        options.setNestingDepthLimit(8);
        options.setMaxAliasesForCollections(0);
        options.setCodePointLimit(TraderCode.MAX_BYTES);
        Node root;
        try {
            root = new Yaml(new SafeConstructor(options)).compose(new StringReader(yaml));
        } catch (RuntimeException e) { throw new IllegalArgumentException("Invalid trader YAML. Check indentation and use one document."); }
        var top = mapping(root);
        if (!top.containsKey("wares") || !Set.of("wares", CurrencyExchange.KEY).containsAll(top.keySet()))
            throw new IllegalArgumentException("Expected wares and optional currency-exchange.");
        var exchange = exchange(top.get(CurrencyExchange.KEY));
        var records = new LinkedHashMap<String,Offer>();
        var ids = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        for (var pair : mapping(top.get("wares")).entrySet()) {
            String id = pair.getKey();
            if (!id.matches("[A-Za-z0-9_-]+") || !ids.add(id)) throw new IllegalArgumentException("Invalid or duplicate trader ID.");
            if (records.size() >= 512) throw new IllegalArgumentException("At most 512 active offers can be imported.");
            var fields = mapping(pair.getValue());
            if (!fields.keySet().equals(Set.of("item","price")))
                throw new IllegalArgumentException(id + " requires exactly item and price. Rocket flight plans must stay in comments.");
            String item = scalar(fields.get("item"), Tag.STR);
            if (item.isBlank() || item.length() > 1024 || item.contains("\n"))
                throw new IllegalArgumentException("Invalid item in " + id);
            Node amount = fields.get("price");
            Object value;
            if (amount instanceof MappingNode) {
                var prices = new MemoryConfiguration();
                for (var part : mapping(amount).entrySet()) {
                    if (!EmeraldPrice.KEYS.contains(part.getKey()))
                        throw new IllegalArgumentException("Unknown price field in " + id);
                    prices.set(part.getKey(), number(part.getValue()));
                }
                value = prices;
            } else value = number(amount);
            records.put(id, new Offer(item, EmeraldPrice.read(value)));
        }
        return new Shop(records, exchange);
    }

    private static CurrencyExchange exchange(Node node) {
        if (node == null) return CurrencyExchange.DEFAULT;
        var config = new MemoryConfiguration();
        for (var entry : mapping(node).entrySet()) {
            String key = entry.getKey();
            if (key.equals("enabled")) {
                String flag = scalar(entry.getValue(), Tag.BOOL);
                if (!flag.equalsIgnoreCase("true") && !flag.equalsIgnoreCase("false"))
                    throw new IllegalArgumentException("Use true or false for currency-exchange.enabled");
                config.set(key, Boolean.parseBoolean(flag));
            } else if (key.equals(CurrencyExchange.SELL) || key.equals(CurrencyExchange.BUY)) {
                var rate = config.createSection(key);
                for (var amount : mapping(entry.getValue()).entrySet()) {
                    if (!Set.of("emeralds", "diamonds").contains(amount.getKey()))
                        throw new IllegalArgumentException("Unknown exchange amount");
                    rate.set(amount.getKey(), number(amount.getValue()));
                }
            } else throw new IllegalArgumentException("Unknown currency-exchange setting");
        }
        return CurrencyExchange.read(config);
    }

    private static Map<String,Node> mapping(Node node) {
        if (!(node instanceof MappingNode map) || !Tag.MAP.equals(node.getTag()) || node.getAnchor() != null)
            throw new IllegalArgumentException("Expected a plain mapping without anchors or tags.");
        var result = new LinkedHashMap<String,Node>();
        for (var pair : map.getValue()) {
            String key = scalar(pair.getKeyNode(), Tag.STR);
            if (result.put(key, pair.getValueNode()) != null) throw new IllegalArgumentException("Duplicate YAML key.");
        }
        return result;
    }

    private static String scalar(Node node, Tag tag) {
        if (node instanceof ScalarNode text && text.getTag().equals(tag) && text.getAnchor() == null) return text.getValue();
        throw new IllegalArgumentException("Expected plain item text, quoted ambiguous IDs and whole number prices.");
    }

    private static int number(Node node) {
        String digits = scalar(node, Tag.INT);
        if (!digits.matches("0|[1-9][0-9]{0,4}")) throw new IllegalArgumentException("Invalid currency amount.");
        return Integer.parseInt(digits);
    }
}
