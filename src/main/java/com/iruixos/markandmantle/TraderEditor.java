package com.iruixos.markandmantle;

import static net.kyori.adventure.text.format.NamedTextColor.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;

final class TraderEditor implements AutoCloseable {
  static final List<String> ACTIONS = List.of("import", "review", "confirm", "cancel", "reload");
  private static final String USAGE =
      "/mam editor or /mam trader import <code> | review | confirm <id> | cancel | reload";
  private static final long LIFETIME = TimeUnit.MINUTES.toNanos(10);
  private final TraderFile file;
  private final GuildTraders traders;
  private final GuildWrites writes;
  private final Logger log;
  private final TraderRelay relay;
  private final ExecutorService worker =
      Executors.newFixedThreadPool(
          2, Thread.ofPlatform().daemon().name("Mark and Mantle editor-", 0).factory());
  private final Map<CommandSender, Session> sessions = new HashMap<>();
  private boolean publishing;
  // Only the most recent save or reload may decide which prices are live.
  private long shopRevision;

  // Only the main thread touches sessions, Bukkit objects and the active shop.
  private static final class Session {
    final String id = TraderRelay.token(6);
    long expires = System.nanoTime() + LIFETIME;
    String token;
    long nextPoll;
    Future<?> job;
    Runnable finish;
    String original;
    String candidate;
    List<String> changes;
    int nextPart = 1, total;
    final StringBuilder code = new StringBuilder();
  }

  TraderEditor(MarkAndMantle plugin, GuildTraders traders) {
    this.file = new TraderFile(plugin.getDataFolder().toPath());
    this.traders = traders;
    this.writes = plugin.guildWrites();
    this.log = plugin.getLogger();
    var config = plugin.getConfig();
    TraderRelay site = null;
    try {
      site =
          TraderRelay.configured(
              config.getString("trader-editor.url", "").strip(),
              config.getBoolean("trader-editor.live", false),
              System.getenv("MAM_EDITOR_KEY"));
    } catch (IllegalArgumentException bad) {
      log.warning(
          "Check trader-editor.url and MAM_EDITOR_KEY. Browser sessions disabled. Offline trader commands still work.");
    }
    this.relay = site;
  }

  static boolean allowed(CommandSender sender) {
    return (sender instanceof Player || sender instanceof ConsoleCommandSender)
        && sender.hasPermission(MarkAndMantle.ADMIN_PERMISSION);
  }

  void command(CommandSender sender, boolean editor, String[] args) {
    if (!allowed(sender)) {
      tell(sender, RED, "Only a trader administrator or the console can use this command.");
      return;
    }
    if (publishing) {
      tell(sender, YELLOW, "A trader save is in progress. Try again shortly.");
      return;
    }
    Session s = sessions.get(sender);
    if (s != null && expired(s)) {
      disconnect(sender);
      s = null;
    }
    String action = editor ? "editor" : args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
    String arg = args.length == 2 ? args[1] : "";
    if (action.equals("cancel")
        && (args.length == 1 || args.length == 2 && s != null && s.id.equals(arg))) {
      disconnect(sender);
      tell(sender, YELLOW, "Trader edit cancelled. No changes saved.");
      return;
    }
    if (s != null && s.job != null && s.token == null) {
      tell(sender, YELLOW, "Checking the shop. Use /mam trader cancel to stop.");
      return;
    }
    switch (action) {
      case "editor" -> {
        if (!editor || args.length != 0) tell(sender, YELLOW, USAGE);
        else if (relay == null)
          tell(
              sender,
              YELLOW,
              "Configure trader-editor.url in config.yml first. You can still use /mam trader import <code>.");
        else open(sender, begin(sender));
      }
      case "import" -> {
        if (args.length != 2) tell(sender, YELLOW, "Use /mam trader import <code>.");
        else receive(sender, s, arg);
      }
      case "review" -> {
        if (s != null
            && s.candidate != null
            && args.length <= 2
            && (arg.isEmpty() || arg.matches("[1-9][0-9]{0,3}")))
          review(sender, s, arg.isEmpty() ? 1 : Integer.parseInt(arg));
        else
          tell(
              sender, YELLOW, "No matching review. Use /mam trader review [page] after importing.");
      }
      case "confirm" -> {
        if (s == null || s.candidate == null || !s.id.equals(arg))
          tell(
              sender,
              RED,
              "That confirmation is not yours or has expired. Review the current edit first.");
        else save(sender, s);
      }
      case "later" ->
          tell(sender, YELLOW, "Live offers unchanged. Run /mam trader reload when ready.");
      case "reload" -> {
        if (args.length > 2) tell(sender, YELLOW, "Use /mam trader reload.");
        else reload(sender, begin(sender), arg);
      }
      default -> tell(sender, YELLOW, USAGE);
    }
  }

  private Session begin(CommandSender sender) {
    disconnect(sender);
    var session = new Session();
    sessions.put(sender, session);
    return session;
  }

  private record EditorLink(String original, String url) {}

  private void open(CommandSender sender, Session s) {
    String token = relay.live() ? TraderRelay.token(24) : null;
    s.token = token;
    tell(sender, GOLD, "Preparing guild-trader.yml…");
    run(
        sender,
        s,
        () -> {
          String original = file.read();
          TraderFile.parse(original);
          if (token == null)
            return new EditorLink(original, relay.base() + "#s=" + encode(original));
          relay.post("start", token, original);
          return new EditorLink(original, relay.base() + "#edit=" + token);
        },
        link -> {
          s.original = link.original();
          String url = link.url();
          if (token != null) {
            s.nextPoll = System.nanoTime();
            tell(
                sender,
                YELLOW,
                "Private link, valid for 10 minutes. Submit once and return here to review.");
          } else {
            sessions.remove(sender);
            tell(sender, YELLOW, "In Share, copy the trader command and paste it here to review.");
          }
          if (sender instanceof Player)
            sender.sendMessage(
                Component.text("[Open Guild Shop Editor]", AQUA)
                    .clickEvent(ClickEvent.openUrl(url))
                    .append(
                        Component.text(" [Copy URL]", GOLD)
                            .clickEvent(ClickEvent.copyToClipboard(url))));
          else tell(sender, AQUA, url);
        });
  }

  private static String encode(String yaml) {
    try {
      return TraderCode.encode(yaml);
    } catch (IOException e) {
      throw new IllegalArgumentException("Could not encode the shop. Use YAML import.");
    }
  }

  private void receive(CommandSender sender, Session current, String value) {
    int colon = value.indexOf(':');
    if (colon > 0
        && colon <= 7
        && value.substring(0, colon).matches("[1-9][0-9]{0,2}/[1-9][0-9]{0,2}")) {
      String[] indexes = value.substring(0, colon).split("/");
      int number = Integer.parseInt(indexes[0]), total = Integer.parseInt(indexes[1]);
      String chunk = value.substring(colon + 1);
      if (number == 1) {
        current = begin(sender);
        current.total = total;
      }
      if (current == null
          || current.total != total
          || current.nextPart != number
          || number > total
          || chunk.isEmpty()
          || !chunk.matches("[A-Za-z0-9_-]+")
          || current.code.length() + chunk.length() > TraderCode.MAX_CODE) {
        tell(
            sender,
            RED,
            "Invalid or out-of-order part. Paste the numbered commands in order from part 1.");
        return;
      }
      current.code.append(chunk);
      current.nextPart++;
      if (number < total) {
        tell(
            sender,
            GOLD,
            "Received " + number + "/" + total + ". Paste part " + (number + 1) + " next.");
        return;
      }
      value = current.code.toString();
    }
    String code = value;
    Session s = begin(sender);
    run(
        sender,
        s,
        () -> prepare(file.read(), TraderCode.decode(code)),
        proposal -> stage(sender, s, proposal));
  }

  private record Proposal(
      String original, String yaml, TraderFile.Shop shop, List<String> changes) {}

  private static Proposal prepare(String original, String yaml) {
    var shop = TraderFile.parse(yaml);
    var offers = shop.offers();
    var changes = new ArrayList<String>();
    Map<String, TraderFile.Offer> before;
    try {
      var previous = TraderFile.parse(original);
      before = previous.offers();
      if (!previous.exchange().equals(shop.exchange()))
        changes.add(
            "Exchange: " + previous.exchange().display() + " → " + shop.exchange().display());
    } catch (IllegalArgumentException invalid) {
      before = Map.of();
      changes.add(
          "Existing file is invalid. This will replace it. Exchange: " + shop.exchange().display());
    }
    for (var id : before.keySet()) if (!offers.containsKey(id)) changes.add("Remove " + id);
    for (var entry : offers.entrySet()) {
      var previous = before.get(entry.getKey());
      var next = entry.getValue();
      if (!next.equals(previous))
        changes.add(
            entry.getKey()
                + ": "
                + (previous == null ? "add " : describe(previous) + " → ")
                + describe(next));
    }
    if (changes.isEmpty())
      changes.add(
          original.equals(yaml) ? "No changes." : "Only ordering, formatting or comments changed.");
    return new Proposal(original, yaml, shop, changes);
  }

  private static String describe(TraderFile.Offer offer) {
    return offer.item() + " for " + offer.price().display();
  }

  private void stage(CommandSender sender, Session s, Proposal p) {
    GuildTraderShop.validated(p.shop());
    s.original = p.original();
    s.candidate = p.yaml();
    s.expires = System.nanoTime() + TimeUnit.MINUTES.toNanos(5);
    s.changes = p.changes();
    tell(
        sender,
        p.shop().offers().isEmpty() ? RED : GOLD,
        p.shop().offers().isEmpty()
            ? "Warning! This removes all wares in every guild hall."
            : "Proposed trader config · "
                + p.shop().offers().size()
                + " active offers. Comments and flight plans are inactive.");
    review(sender, s, 1);
  }

  private void review(CommandSender sender, Session s, int page) {
    int pages = Math.ceilDiv(s.changes.size(), 5);
    if (page > pages) {
      tell(sender, RED, "Last review page is " + pages + ".");
      return;
    }
    tell(
        sender,
        GOLD,
        "Trader review "
            + page
            + "/"
            + pages
            + " · Confirm within 5 minutes. No changes written yet.");
    s.changes.stream().skip((page - 1) * 5L).limit(5).forEach(line -> tell(sender, GRAY, line));
    if (page < pages) button(sender, "Next page", "review " + (page + 1), AQUA);
    button(sender, "Confirm save", "confirm " + s.id, GREEN);
    button(sender, "Discard", "cancel " + s.id, RED);
  }

  private void save(CommandSender sender, Session s) {
    sessions.remove(sender);
    publishing = true;
    shopRevision++;
    writes.submit(
        () -> file.save(s.original, s.candidate),
        () -> {
          publishing = false;
          log.info(
              sender.getName() + " saved guild-trader.yml. Previous file is guild-trader.yml.bak.");
          if (!allowed(sender)) return;
          tell(
              sender,
              GREEN,
              "Saved with a backup. Reload trader offers now or keep current prices until a later reload or restart?");
          button(sender, "Reload now", "reload " + revision(s.candidate), AQUA);
          button(sender, "Later", "later", YELLOW);
        },
        error -> {
          publishing = false;
          tell(
              sender,
              RED,
              "Save failed or file changed. Live offers are unchanged. Check disk and reopen the editor.");
          log.warning(
              "Trader save failed. Check guild-trader.yml and its backup. " + error.getCause());
        });
  }

  private static String revision(String text) {
    try {
      byte[] hash =
          MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(hash, 0, 10);
    } catch (NoSuchAlgorithmException impossible) {
      throw new AssertionError(impossible);
    }
  }

  private void reload(CommandSender sender, Session s, String expected) {
    long request = ++shopRevision;
    run(
        sender,
        s,
        () -> {
          String yaml = file.read();
          if (!expected.isEmpty() && !revision(yaml).equals(expected))
            throw new IllegalArgumentException(
                "The saved file changed. Check guild-trader.yml before using /mam trader reload.");
          return TraderFile.parse(yaml);
        },
        shop -> {
          if (request != shopRevision) {
            sessions.remove(sender);
            tell(sender, YELLOW, "A newer trader save or reload superseded this request.");
            return;
          }
          var replacement = GuildTraderShop.validated(shop);
          var offers = shop.offers();
          traders.install(replacement);
          sessions.remove(sender);
          log.info(sender.getName() + " reloaded " + offers.size() + " trader offers.");
          tell(
              sender,
              GREEN,
              "Reloaded "
                  + offers.size()
                  + " offers across all guild halls. Exchange: "
                  + shop.exchange().display()
                  + ".");
        });
  }

  private <T> void run(CommandSender sender, Session s, Callable<T> task, Consumer<T> success) {
    Future<T> result = worker.submit(task);
    s.job = result;
    s.finish =
        () -> {
          try {
            success.accept(result.get());
          } catch (Exception e) {
            disconnect(sender);
            Throwable cause = e instanceof ExecutionException ? e.getCause() : e;
            String reason =
                cause instanceof IllegalArgumentException
                    ? cause.getMessage()
                    : "Check guild-trader.yml and the editor service, then try again.";
            tell(sender, RED, "Trader unchanged. " + reason);
          }
        };
  }

  private static boolean expired(Session s) {
    return System.nanoTime() - s.expires >= 0;
  }

  void tick() {
    if (sessions.isEmpty()) return;
    for (var entry : Map.copyOf(sessions).entrySet()) {
      CommandSender sender = entry.getKey();
      Session s = entry.getValue();
      if (!allowed(sender) || expired(s)) {
        disconnect(sender);
        tell(sender, YELLOW, "Trader edit expired or permission lost. No changes saved.");
      } else if (s.job != null) {
        if (!s.job.isDone()) continue;
        s.job = null;
        var done = s.finish;
        s.finish = null;
        done.run();
      } else if (s.token != null && System.nanoTime() - s.nextPoll >= 0) {
        String token = s.token, original = s.original;
        run(
            sender,
            s,
            () -> {
              String response = relay.post("poll", token, "");
              return response == null ? null : prepare(original, response);
            },
            proposal -> {
              if (proposal == null) s.nextPoll = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
              else {
                s.token = null;
                stage(sender, s, proposal);
              }
            });
      }
    }
  }

  void disconnect(CommandSender sender) {
    Session s = sessions.remove(sender);
    if (s == null) return;
    if (s.job != null) s.job.cancel(true);
    String token = s.token;
    if (token != null)
      worker.submit(
          () -> {
            try {
              relay.post("cancel", token, "");
            } catch (IOException ignored) {
              /* Relay expiry is the fallback for a disconnected server. */
            }
          });
  }

  @Override
  public void close() {
    sessions.clear();
    worker.shutdownNow();
  }

  private static void button(
      CommandSender sender, String title, String command, NamedTextColor color) {
    String value = "/mam trader " + command;
    if (sender instanceof Player)
      sender.sendMessage(
          Component.text("[" + title + "]", color).clickEvent(ClickEvent.runCommand(value)));
    else tell(sender, color, title + " · " + value);
  }

  private static void tell(CommandSender sender, NamedTextColor color, String text) {
    sender.sendMessage(Component.text(text, color));
  }
}
