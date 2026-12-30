package com.iruixos.markandmantle;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.Keyed;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.block.BlockType;
import org.bukkit.block.banner.PatternType;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Villager;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ItemType;

import java.util.Locale;
import java.util.function.Function;

import static com.iruixos.markandmantle.FixtureServer.stub;
import static com.iruixos.markandmantle.FixtureServer.unexpected;

/** ServiceLoader provider for the lookups used by the real Contract and CombatLoadout readers. */
public final class ProfileRegistries implements RegistryAccess {
    @Override
    public <T extends Keyed> Registry<T> getRegistry(RegistryKey<T> key) {
        if (key == RegistryKey.BIOME) return namedEntries(org.bukkit.block.Biome.class);
        if (key == RegistryKey.BANNER_PATTERN) return namedEntries(PatternType.class);
        if (key == RegistryKey.VILLAGER_TYPE) return namedEntries(Villager.Type.class);
        if (key == RegistryKey.VILLAGER_PROFESSION) return namedEntries(Villager.Profession.class);
        if (key == RegistryKey.MAP_DECORATION_TYPE) return stub(Registry.class, (method, args) -> {
            if (!method.equals("getOrThrow")) return unexpected(method);
            return stub(org.bukkit.map.MapCursor.Type.class, (call, params) -> unexpected(call));
        });
        if (key == RegistryKey.ITEM) return registry(ProfileRegistries::item);
        if (key == RegistryKey.BLOCK) return registry(ProfileRegistries::block);
        if (key == RegistryKey.ENCHANTMENT) return registry(id -> {
            for (var enchantment : Enchantment.values()) {
                if (enchantment.getKey().equals(id)) return enchantment;
            }
            return null;
        });
        return registry(id -> { throw new AssertionError("Unexpected lookup in " + key + " for " + id); });
    }

    @Override
    @SuppressWarnings("removal")
    public <T extends Keyed> Registry<T> getRegistry(Class<T> type) {
        return registry(id -> { throw new AssertionError("Unexpected legacy registry lookup for " + type); });
    }

    @SuppressWarnings("unchecked")
    private static <T extends Keyed> Registry<T> registry(Function<NamespacedKey, Keyed> lookup) {
        return stub(Registry.class, (method, args) -> method.equals("get")
                ? lookup.apply((NamespacedKey) args[0]) : unexpected(method));
    }

    @SuppressWarnings("unchecked")
    private static <T extends Keyed> Registry<T> namedEntries(Class<? extends Keyed> type) {
        return stub(Registry.class, (method, args) -> switch (method) {
            case "getKeyOrThrow" -> ((Keyed) args[0]).getKey();
            case "getOrThrow" -> {
                var id = NamespacedKey.fromString(args[0].toString());
                yield stub(type, (call, params) -> call.equals("getKey") ? id : unexpected(call));
            }
            default -> unexpected(method);
        });
    }

    private static Keyed item(NamespacedKey id) {
        String name = id.getKey().toUpperCase(Locale.ROOT);
        // Bukkit declares one field per stock ItemType. Block-only materials have no such field.
        try {
            ItemType.class.getField(name);
        } catch (NoSuchFieldException missing) {
            return null;
        }
        Material material = Material.valueOf(name);
        return stub(ItemType.Typed.class, (method, args) -> switch (method) {
            case "createItemStack" -> new ItemStack() {
                @Override public Material getType() { return material; }
            };
            case "getMaxStackSize" -> switch (material) {
                case BREEZE_ROD, DIAMOND, ECHO_SHARD, EMERALD, GOLD_INGOT, IRON_INGOT, NETHERITE_SCRAP -> 64;
                case TOTEM_OF_UNDYING -> 1;
                default -> throw new AssertionError("Supply stack limit for fixture reward " + id);
            };
            default -> unexpected(method);
        });
    }

    private static Keyed block(NamespacedKey id) {
        // The only requested block property is Material.isAir().
        if (!id.equals(NamespacedKey.minecraft("air"))) return null;
        return stub(BlockType.Typed.class, (method, args) -> method.equals("isAir") ? true : unexpected(method));
    }
}
