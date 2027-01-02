package com.iruixos.markandmantle;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Set;
import java.util.zip.GZIPOutputStream;
import org.bukkit.*;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.junit.jupiter.api.Test;

class GuildSecurityTest {
  private static Player player(String name) {
    var player = mock(Player.class);
    when(player.isOnline()).thenReturn(true);
    when(player.getName()).thenReturn(name);
    when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
    when(player.hasPermission(MarkAndMantle.USE_PERMISSION)).thenReturn(true);
    return player;
  }

  @Test void partyInvitationsRequireMutualVisibilityEvenAfterAnInvitationIsSent() {
    var a = player("Alice");
    var b = player("Bob");
    when(a.canSee(b)).thenReturn(true);
    assertFalse(GuildAccess.mutual(a, b));
    assertFalse(GuildAccess.mutual(a, null));
    when(b.canSee(a)).thenReturn(true);
    assertTrue(GuildAccess.mutual(a, b));
    when(a.canSee(b)).thenReturn(false);
    assertFalse(GuildAccess.mutual(a, b));
    try (var bukkit = mockStatic(Bukkit.class)) {
      bukkit.when(Bukkit::getOnlinePlayers).thenReturn(List.of(a, b));
      assertEquals(List.of("Alice"), GuildAccess.onlineNames(a).toList());
      assertEquals(List.of("Alice", "Bob"),
          GuildAccess.onlineNames(mock(ConsoleCommandSender.class)).toList());
      var plugin = mock(MarkAndMantle.class, CALLS_REAL_METHODS);
      assertTrue(plugin.onTabComplete(a, null, "mam", new String[]{"party","invite",""}).isEmpty());
      when(a.canSee(b)).thenReturn(true);
      assertEquals(List.of("Bob"), plugin.onTabComplete(a, null, "mam", new String[]{"party","invite",""}));
    }
  }

  @Test void permissionsAreLiveAndOperatorStatusAloneIsInsufficient() {
    Player p = player("Builder");
    when(p.isOp()).thenReturn(true);
    assertFalse(GuildAccess.canManage(p));
    when(p.hasPermission(MarkAndMantle.ADMIN_PERMISSION)).thenReturn(true);
    assertTrue(GuildAccess.canManage(p));
    assertTrue(GuildAccess.canTransact(p));
    when(p.getGameMode()).thenReturn(GameMode.SPECTATOR);
    assertFalse(GuildAccess.canTransact(p));
    when(p.getGameMode()).thenReturn(GameMode.SURVIVAL);
    when(p.hasPermission(MarkAndMantle.USE_PERMISSION)).thenReturn(false);
    assertFalse(GuildAccess.canTransact(p));
    when(p.isOnline()).thenReturn(false);
    assertFalse(GuildAccess.canManage(p));
    assertFalse(TraderEditor.allowed(p));
  }

  @Test void checksWholeBountyFootprintAgainstBothWorldLimits() {
    var server = mock(Server.class);
    var world = mock(World.class);
    var border = mock(WorldBorder.class);
    when(world.getWorldBorder()).thenReturn(border);
    when(server.getSpawnRadius()).thenReturn(10);
    when(server.getRespawnWorld()).thenReturn(world);
    when(server.getOperators()).thenReturn(Set.of(mock(OfflinePlayer.class)));
    when(world.getSpawnLocation()).thenReturn(new Location(world, 0, 70, 0));
    var outside = new BoundingBox(11, 70, 0, 16, 76, 6);
    assertFalse(StructureProtection.automaticSite(server, world, outside));
    when(border.isInside(any())).thenReturn(true);
    assertTrue(StructureProtection.automaticSite(server, world, outside));
    var enclosesSpawn = new BoundingBox(-30, 15, -30, 30, 56, 30);
    assertFalse(StructureProtection.automaticSite(server, world, enclosesSpawn));
    assertFalse(StructureProtection.automaticSite(server, world, new BoundingBox(-15, 0, -4, -9, 1, -1)));
    when(server.getOperators()).thenReturn(Set.of());
    assertTrue(StructureProtection.automaticSite(server, world, enclosesSpawn));
  }

  private static byte[] record(byte[] bytes) {
    return ByteBuffer.allocate(bytes.length + 9).put((byte) 1).putInt(1).putInt(bytes.length).put(bytes).array();
  }

  @Test void recyclerRejectsTruncationInvalidHeadersAndOversizedTagsBeforePaperDecodes() throws Exception {
    var out = new ByteArrayOutputStream();
    try (var gzip = new GZIPOutputStream(out)) { gzip.write(new byte[]{10, 0, 0, 0}); }
    var valid = record(out.toByteArray());
    StoredItemData.checkDeposits(valid);
    for (byte[] malformed : new byte[][] { {}, {2,0,0,0,0}, {1,0,0,0,28}, {1,127,-1,-1,-1},
        {1,0,0,0,1,127,-1,-1,-1}, record(new byte[]{1,2,3}),
        java.util.Arrays.copyOf(valid, valid.length-1), java.util.Arrays.copyOf(valid, valid.length+1)})
      assertThrows(IllegalArgumentException.class, () -> StoredItemData.checkDeposits(malformed));
    out.reset();
    try (var gzip = new GZIPOutputStream(out)) {
      gzip.write(new byte[]{10,0,0, 7,0,0, 127,-1,-1,-1, 0});
    }
    assertThrows(IllegalArgumentException.class, () -> StoredItemData.checkDeposits(record(out.toByteArray())));
  }
}
