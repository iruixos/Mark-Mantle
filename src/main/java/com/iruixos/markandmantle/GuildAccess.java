package com.iruixos.markandmantle;

import java.util.stream.Stream;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

final class GuildAccess {
  private GuildAccess() {}

  static boolean visible(CommandSender sender, Player target) {
    return target != null && target.isOnline()
        && (!(sender instanceof Player player) || player == target || player.canSee(target));
  }

  static boolean mutual(Player a, Player b) {
    return visible(a, b) && visible(b, a);
  }

  static Stream<String> onlineNames(CommandSender sender) {
    return Bukkit.getOnlinePlayers().stream().filter(p -> visible(sender, p)).map(Player::getName);
  }

  static boolean canTransact(Player player) {
    return player.isOnline() && !player.isDead() && player.getGameMode() != GameMode.SPECTATOR
        && player.hasPermission(MarkAndMantle.USE_PERMISSION);
  }

  static boolean canManage(CommandSender sender) {
    return (!(sender instanceof Player player) || player.isOnline())
        && sender.hasPermission(MarkAndMantle.ADMIN_PERMISSION);
  }
}
