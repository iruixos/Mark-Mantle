package com.iruixos.markandmantle;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Set;

/** Outbound only. Each browser gets a disposable capability, never the server secret. */
record TraderRelay(URI base, String key) {
    private static final SecureRandom RANDOM = new SecureRandom();

    static TraderRelay configured(String address, boolean live, String secret) {
        if (address.isBlank() && !live) return null;
        URI uri = URI.create(address.endsWith("/") ? address : address + "/");
        if (uri.getHost() == null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || uri.getUserInfo() != null || !("https".equals(uri.getScheme()) ||
                "http".equals(uri.getScheme()) && Set.of("127.0.0.1","localhost","[::1]").contains(uri.getHost())))
            throw new IllegalArgumentException("Set the HTTPS editor root, or use HTTP on loopback.");
        if (live && (secret == null || !secret.matches("[a-zA-Z0-9_-]{32,128}")))
            throw new IllegalArgumentException("Set the MAM_EDITOR_KEY environment variable.");
        return new TraderRelay(uri, live ? secret : null);
    }

    static String token(int bytes) {
        byte[] nonce = new byte[bytes];
        RANDOM.nextBytes(nonce);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(nonce);
    }

    boolean live() { return key != null; }

    @Override public String toString() { return "TraderRelay[" + base + "]"; }

    String post(String action, String token, String body) throws IOException {
        var conn = (HttpURLConnection) base.resolve("api/mam/" + action).toURL().openConnection();
        try {
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(6000);
            conn.setRequestMethod("POST");
            conn.setUseCaches(false);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
            conn.setRequestProperty("X-MAM-Key", key);
            conn.setRequestProperty("X-MAM-Session", token);
            byte[] payload = body.getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(payload.length);
            try (var stream = conn.getOutputStream()) { stream.write(payload); }
            int status = conn.getResponseCode();
            if (status == 204) return null;
            if (status != 200 || !action.equals("poll")) throw new IOException("Editor service returned HTTP " + status);
            try (var in = conn.getInputStream()) {
                byte[] bytes = in.readNBytes(TraderCode.MAX_BYTES + 1);
                if (bytes.length > TraderCode.MAX_BYTES) throw new IOException("Submission too large.");
                return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            }
        } finally { conn.disconnect(); }
    }
}
