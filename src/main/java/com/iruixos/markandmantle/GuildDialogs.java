package com.iruixos.markandmantle;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.time.Duration;
import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;

/** Render each logical chapter as a native dialog; preserve existing command validation. */
final class GuildDialogs {
  private GuildDialogs() {}

  private static final int BODY_WIDTH = 340, BUTTON_WIDTH = 160;

  record Screen(Component body, List<ActionButton> actions) {}

  static Component combine(List<Component> entries) {
    return Component.join(
        net.kyori.adventure.text.JoinConfiguration.separator(Component.text("\n\n")), entries);
  }

  static ActionButton command(String label, String command) {
    return ActionButton.builder(Component.text(label))
        .width(BUTTON_WIDTH)
        .action(DialogAction.staticAction(ClickEvent.runCommand(command)))
        .build();
  }

  static ActionButton ledgerChoice(Component label, String command) {
    return ActionButton.builder(label)
        .tooltip(label)
        .width(280)
        .action(DialogAction.staticAction(ClickEvent.runCommand(command)))
        .build();
  }

  static void showLedger(
      Player player, String title, Component introduction, List<ActionButton> choices) {
    display(
        player,
        title,
        List.of(DialogBody.plainMessage(introduction, BODY_WIDTH)),
        choices,
        close(),
        1);
  }

  private static ActionButton close() {
    return ActionButton.builder(Component.text("Close")).width(BUTTON_WIDTH).build();
  }

  static ActionButton callback(Player owner, String label, Runnable run) {
    return ActionButton.builder(Component.text(label))
        .width(BUTTON_WIDTH)
        .action(
            DialogAction.customClick(
                (response, audience) -> {
                  if (audience instanceof Player p
                      && p.getUniqueId().equals(owner.getUniqueId())
                      && p.isOnline()
                      && p.hasPermission(MarkAndMantle.USE_PERMISSION)) run.run();
                },
                ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(2)).build()))
        .build();
  }

  static Screen render(Component chapter) {
    var actions = new LinkedHashMap<ClickEvent<?>, ActionButton>();
    Component body = extract(chapter, actions);
    return new Screen(body, List.copyOf(actions.values()));
  }

  private static Component extract(Component text, Map<ClickEvent<?>, ActionButton> actions) {
    ClickEvent<?> click = text.clickEvent();
    if (click != null && click.action() == ClickEvent.Action.RUN_COMMAND) {
      String label = PlainTextComponentSerializer.plainText().serialize(text).trim();
      if (label.startsWith("[") && label.endsWith("]"))
        label = label.substring(1, label.length() - 1);
      Component displayed = Component.text(label, readable(text.color()));
      actions.putIfAbsent(
          click,
          ActionButton.builder(displayed)
              .width(BUTTON_WIDTH)
              .action(DialogAction.staticAction(click))
              .build());
      return Component.empty();
    }
    var children = text.children().stream().map(c -> extract(c, actions)).toList();
    return text.children(children).clickEvent(null).color(readable(text.color()));
  }

  private static TextColor readable(TextColor color) {
    if (NamedTextColor.BLACK.equals(color)) return NamedTextColor.WHITE;
    if (NamedTextColor.DARK_GREEN.equals(color)) return NamedTextColor.GREEN;
    if (NamedTextColor.DARK_RED.equals(color)) return NamedTextColor.RED;
    if (color != null && color.value() == 0x946000) return NamedTextColor.GOLD;
    return color;
  }

  static void show(Player p, String title, List<Component> chapters, boolean backToGuild) {
    show(p, title, List.copyOf(chapters), 0, backToGuild, List.of());
  }

  static void show(
      Player p,
      String title,
      List<Component> chapters,
      boolean backToGuild,
      List<ActionButton> persistent) {
    show(p, title, List.copyOf(chapters), 0, backToGuild, List.copyOf(persistent));
  }

  static void showAt(
      Player p, String title, List<Component> chapters, int page, boolean backToGuild) {
    show(
        p,
        title,
        List.copyOf(chapters),
        Math.clamp(page, 1, Math.max(1, chapters.size())) - 1,
        backToGuild,
        List.of());
  }

  private static void show(
      Player p,
      String title,
      List<Component> chapters,
      int index,
      boolean backToGuild,
      List<ActionButton> persistent) {
    if (chapters.isEmpty()) chapters = List.of(Component.text("Nothing available."));
    final List<Component> pages = chapters;
    int total = pages.size();
    var screen = render(pages.get(index));
    var actions = new ArrayList<>(screen.actions());
    if (index > 0)
      actions.add(
          callback(
              p,
              "Previous (" + index + "/" + total + ")",
              () -> show(p, title, pages, index - 1, backToGuild, persistent)));
    if (index + 1 < total)
      actions.add(
          callback(
              p,
              "Next (" + (index + 2) + "/" + total + ")",
              () -> show(p, title, pages, index + 1, backToGuild, persistent)));
    actions.addAll(persistent);
    ActionButton exit = backToGuild ? command("Back to Guild", "/mam guild") : close();
    var body = new ArrayList<DialogBody>();
    if (total > 1)
      body.add(
          DialogBody.plainMessage(
              Component.text("Page " + (index + 1) + " of " + total, NamedTextColor.GRAY),
              BODY_WIDTH));
    if (!PlainTextComponentSerializer.plainText().serialize(screen.body()).isBlank()) {
      body.add(DialogBody.plainMessage(screen.body(), BODY_WIDTH));
    }
    display(p, title, body, actions, exit, 2);
  }

  private static void display(
      Player p,
      String title,
      List<DialogBody> body,
      List<ActionButton> actions,
      ActionButton exit,
      int columns) {
    p.showDialog(
        Dialog.create(
            b ->
                b.empty()
                    .base(
                        DialogBase.builder(Component.text(title, NamedTextColor.GOLD))
                            .body(body)
                            .canCloseWithEscape(true)
                            .pause(false)
                            .afterAction(DialogBase.DialogAfterAction.CLOSE)
                            .build())
                    .type(
                        actions.isEmpty()
                            ? DialogType.notice(exit)
                            : DialogType.multiAction(actions, exit, columns))));
  }
}
