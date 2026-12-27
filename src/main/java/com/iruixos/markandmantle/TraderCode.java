package com.iruixos.markandmantle;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.DataFormatException;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.Inflater;

/** Offline shop snapshots. Never fetch a URL supplied through a command. */
final class TraderCode {
    static final int MAX_CODE = 65533;
    static final int MAX_BYTES = 262144;
    private static final int MAX_JSON = 2 * MAX_BYTES;
    private static final String[] PHRASES = {":\\n    item: ", "\\n    price: ", "{blocks: ", ", emeralds: ",
            "\\n  ", "\\n# Custom ", "\\n# Suggested ", "# --- Mark & Mantle editor notes (ignored by Paper) ---"};
    // Published ranges never change. A run must stay inside a single dictionary.
    private static final int V1_END = 170;
    private static final List<String> LINES = java.util.stream.Stream.concat(
            dictionary("/trader-share-v1.json").stream(), dictionary("/trader-share-currency.json").stream()).toList();
    private static final String STOCK = String.join("\n", LINES.subList(52, V1_END));
    private static final String EXAMPLES = String.join("\n", LINES.subList(0, 52));

    private static List<String> dictionary(String name) {
        try (var stream = TraderCode.class.getResourceAsStream(name);
             var reader = new InputStreamReader(Objects.requireNonNull(stream), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonArray().asList().stream().map(JsonElement::getAsString).toList();
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    static String decode(String input) {
        int fragment = input.indexOf("#s=");
        String code = fragment < 0 ? input : input.substring(fragment + 3);
        if (code.equals("G")) return STOCK;
        if (code.equals("E")) return EXAMPLES;
        if (code.length() > MAX_CODE || !code.matches("[12][A-Za-z0-9_-]+")) throw invalid();
        try {
            String packed = inflate(Base64.getUrlDecoder().decode(code.substring(1)));
            StringBuilder json = new StringBuilder();
            for (int i = 0; i < packed.length(); i++) {
                char c = packed.charAt(i);
                if (c > 0 && c <= PHRASES.length) json.append(PHRASES[c - 1]);
                else json.append(c);
                if (json.length() > MAX_JSON) throw invalid();
            }
            var reader = new JsonReader(new StringReader(json.toString()));
            reader.setStrictness(Strictness.STRICT);
            reader.setNestingLimit(6);
            JsonArray parts = JsonParser.parseReader(reader).getAsJsonArray();
            if (reader.peek() != com.google.gson.stream.JsonToken.END_DOCUMENT) throw invalid();
            if (code.charAt(0) == '1') {
                if (parts.size() != 4) throw invalid();
                var file = parts.get(0).getAsJsonPrimitive();
                if ((!file.isString() && index(file) > 3) || file.getAsString().length() > 1024) throw invalid();
                var rate = parts.get(1).getAsJsonPrimitive();
                if (!rate.isNumber() || !(rate.getAsDouble() > 0) || !Double.isFinite(rate.getAsDouble())
                        || !Double.isFinite(21312 / rate.getAsDouble()) || index(parts.get(2)) > 10) throw invalid();
                parts = parts.get(3).getAsJsonArray();
            }
            StringBuilder yaml = new StringBuilder();
            boolean first = true;
            for (var part : parts) {
                if (!first) yaml.append('\n');
                first = false;
                if (part.isJsonArray()) {
                    var run = part.getAsJsonArray();
                    if (run.size() != 2) throw invalid();
                    int start = index(run.get(0)), end = index(run.get(1));
                    if (end <= start || end > (start < V1_END ? V1_END : LINES.size())) throw invalid();
                    yaml.append(String.join("\n", LINES.subList(start, end)));
                } else if (part.isJsonPrimitive() && part.getAsJsonPrimitive().isString()) yaml.append(part.getAsString());
                else throw invalid();
                if (yaml.length() > MAX_BYTES) throw invalid();
            }
            String text = yaml.toString();
            if (text.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES || !StandardCharsets.UTF_8.newEncoder().canEncode(text))
                throw invalid();
            return text;
        } catch (RuntimeException | IOException | DataFormatException bad) { throw invalid(); }
    }

    private static int index(JsonElement value) {
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber() || !value.getAsString().matches("[0-9]{1,3}"))
            throw invalid();
        return value.getAsInt();
    }

    private static String inflate(byte[] data) throws DataFormatException, IOException {
        try (var decoder = new Inflater()) {
            decoder.setInput(data);
            byte[] buffer = new byte[MAX_JSON + 1];
            int length = 0;
            while (!decoder.finished()) {
                int count = decoder.inflate(buffer, length, buffer.length - length);
                length += count;
                if (count == 0 || length > MAX_JSON) throw invalid();
            }
            if (decoder.getRemaining() != 0) throw invalid();
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(buffer, 0, length)).toString();
        }
    }

    /** v2 carries only the YAML. No browser-only fields are needed for a trader. */
    static String encode(String yaml) throws IOException {
        if (yaml.equals(STOCK)) return "G";
        var parts = new JsonArray();
        List<String> lines = Arrays.asList(yaml.split("\n", -1));
        int from = 0;
        for (int i = 0; i < lines.size();) {
            int start = LINES.indexOf(lines.get(i)), n = 0;
            while (start >= 0 && start+n < (start < V1_END ? V1_END : LINES.size()) && i+n < lines.size()
                    && LINES.get(start+n).equals(lines.get(i+n))) n++;
            if (n < 2) { i++; continue; }
            if (from < i) parts.add(String.join("\n", lines.subList(from, i)));
            var run = new JsonArray();
            run.add(start);
            run.add(start+n);
            parts.add(run);
            i += n;
            from = i;
        }
        if (from < lines.size()) parts.add(String.join("\n", lines.subList(from, lines.size())));
        String packed = parts.toString();
        for (int i = 0; i < PHRASES.length; i++) packed = packed.replace(PHRASES[i], Character.toString(i + 1));
        var out = new ByteArrayOutputStream();
        try (var deflate = new DeflaterOutputStream(out)) { deflate.write(packed.getBytes(StandardCharsets.UTF_8)); }
        String code = "2" + Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray());
        if (code.length() > MAX_CODE || !decode(code).equals(yaml)) throw invalid();
        return code;
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid or oversized shop code. Copy the entire code from Share.");
    }
}
