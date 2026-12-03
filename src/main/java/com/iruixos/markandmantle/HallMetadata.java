package com.iruixos.markandmantle;

import io.papermc.paper.block.TileStateInventoryHolder;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.Nameable;
import org.bukkit.block.Banner;
import org.bukkit.block.Barrel;
import org.bukkit.block.Bell;
import org.bukkit.block.BlockState;
import org.bukkit.block.Campfire;
import org.bukkit.block.ChiseledBookshelf;
import org.bukkit.block.DaylightDetector;
import org.bukkit.block.DecoratedPot;
import org.bukkit.block.Furnace;
import org.bukkit.block.Lectern;
import org.bukkit.block.Lockable;
import org.bukkit.block.Sign;
import org.bukkit.block.Skull;
import org.bukkit.block.TileState;
import org.bukkit.block.sign.Side;
import org.bukkit.loot.Lootable;

import java.util.List;

/** Metadata written by the hall templates. Unknown tile types and player contents are preserved. */
final class HallMetadata {
    private HallMetadata() {}

    static String fingerprint(BlockState state) {
        if (!(state instanceof TileState tile)) return "";
        if (!tile.getPersistentDataContainer().isEmpty()
                || state instanceof Nameable named && named.customName() != null
                || state instanceof Lockable lock && lock.isLocked()
                || state instanceof Lootable loot && (loot.hasLootTable() || loot.getSeed() != 0)
                || state instanceof TileStateInventoryHolder holder && !(state instanceof Lectern)
                        && !holder.getSnapshotInventory().isEmpty()) return null;
        if (state instanceof Sign sign) {
            if (sign.getAllowedEditorUniqueId() != null) return null;
            return signText(sign) + "|" + sign.isOperatorFeaturesAllowed();
        }
        if (state instanceof Banner banner) {
            // Plain banners retain the exact fingerprint used by older terrain records.
            var result = new StringBuilder("banner|").append(banner.getBaseColor());
            var layers = banner.getPatterns();
            if (layers.isEmpty()) return result.toString();
            var patterns = RegistryAccess.registryAccess().getRegistry(RegistryKey.BANNER_PATTERN);
            for (var layer : layers) result.append('|').append(layer.getColor()).append('/').append(patterns.getKeyOrThrow(layer.getPattern()));
            return result.toString();
        }
        if (state instanceof Furnace furnace) {
            if (!furnace.getRecipesUsed().isEmpty()) return null;
            return "furnace|" + furnace.getCookTime() + "|" + furnace.getBurnTime() + "|"
                    + furnace.getCookTimeTotal() + "|" + furnace.getCookSpeedMultiplier();
        }
        if (state instanceof DecoratedPot pot) {
            StringBuilder sherds = new StringBuilder("pot");
            for (var side : DecoratedPot.Side.values()) sherds.append('|').append(pot.getSherd(side));
            return sherds.toString();
        }
        if (state instanceof Campfire fire) {
            StringBuilder slots = new StringBuilder("campfire");
            for (int slot = 0; slot < fire.getSize(); slot++) {
                var item = fire.getItem(slot);
                if (item != null && !item.isEmpty()) return null;
                slots.append('|').append(fire.getCookTime(slot)).append('/').append(fire.getCookTimeTotal(slot))
                        .append('/').append(fire.isCookingDisabled(slot));
            }
            return slots.toString();
        }
        if (state instanceof Skull skull) {
            return skull.getProfile() == null && skull.getNoteBlockSound() == null && skull.customName() == null ? "skull" : null;
        }
        if (state instanceof ChiseledBookshelf shelf) return "shelf|" + shelf.getLastInteractedSlot();
        if (state.getBlockData() instanceof org.bukkit.block.data.type.Bed) return "bed|" + state.getType();
        if (state instanceof Barrel || state instanceof Lectern || state instanceof Bell || state instanceof DaylightDetector) return "default";
        return null;
    }

    static boolean generatedSign(Sign sign, List<String> lines) {
        Sign expected = (Sign) sign.getBlockData().createBlockState();
        HallBuilder.label(expected, lines);
        return fingerprint(expected).equals(fingerprint(sign));
    }

    // Version 1 stored just these fields, in this order.
    static String signText(Sign sign) {
        StringBuilder result = new StringBuilder(Boolean.toString(sign.isWaxed()));
        for (Side side : Side.values()) {
            var face = sign.getSide(side);
            result.append('|').append(face.getColor()).append('|').append(face.isGlowingText());
            for (Component line : face.lines()) result.append('|').append(GsonComponentSerializer.gson().serialize(line));
        }
        return result.toString();
    }
}
