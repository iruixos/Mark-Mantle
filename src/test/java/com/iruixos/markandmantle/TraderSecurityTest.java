package com.iruixos.markandmantle;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class TraderSecurityTest {
  private static String offer(String id, String item) {
    return "wares:\n  " + id + ": {item: \"" + item + "\", price: 1}\n";
  }

  @Test
  void importBoundsTheTextDisplayedDuringReview() {
    String limit = "a".repeat(128);
    assertTrue(TraderFile.parse(offer(limit, "stone")).offers().containsKey(limit));
    assertThrows(IllegalArgumentException.class, () -> TraderFile.parse(offer(limit + "a", "stone")));
    for (String text : List.of("x".repeat(1025), "stone\\nextra", "stone\\rnext", "stone\\x1b")) {
      assertThrows(IllegalArgumentException.class, () -> TraderFile.parse(offer("daily", text)));
    }
  }

  @Test
  void importRejectsAmbiguousMappingsAndExtraDocuments() {
    String valid = offer("daily", "stone");
    for (String input : List.of(valid + "  DAILY: {item: dirt, price: 2}\n",
        valid + "wares: {}\n", valid + "---\n" + valid, "wares: &offers {}\n",
        "wares: {daily: {item: stone, price: 1, price: 2}}\n")) {
      assertThrows(IllegalArgumentException.class, () -> TraderFile.parse(input));
    }
  }

  @Test
  void remoteRelayRequiresHttpsAndKeepsTheKeyOutOfDiagnostics() {
    String secret = "test".repeat(8);
    assertNull(TraderRelay.configured("", false, null));
    for (String url : List.of("https://example.org/shop", "http://localhost:8080",
        "http://127.0.0.1", "http://[::1]")) {
      var relay = TraderRelay.configured(url, true, secret);
      assertTrue(relay.live());
      assertFalse(relay.toString().contains(secret));
    }
    for (String url : List.of("http://example.org", "http://localhost.example.org",
        "https://user@example.org", "https://example.org/?key=abc", "https://example.org/#text")) {
      assertThrows(IllegalArgumentException.class, () -> TraderRelay.configured(url, true, secret));
    }
    for (String key : List.of("", "short", secret + "\n")) {
      assertThrows(IllegalArgumentException.class,
          () -> TraderRelay.configured("https://example.org", true, key));
    }
  }
}
