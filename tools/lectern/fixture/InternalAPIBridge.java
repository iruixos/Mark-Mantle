package io.papermc.paper;

import org.bukkit.entity.EntityType;

/** Server-provided values used during fixture registry initialization. */
public interface InternalAPIBridge {
    static InternalAPIBridge get() {
        return type -> "entity.minecraft." + type.getKey().getKey();
    }
    String getTranslationKey(EntityType type);
    default org.bukkit.block.Biome constructLegacyCustomBiome() {
        return io.papermc.paper.registry.RegistryAccess.registryAccess()
                .getRegistry(io.papermc.paper.registry.RegistryKey.BIOME)
                .getOrThrow(org.bukkit.NamespacedKey.minecraft("custom"));
    }
}
