package io.papermc.paper;

import com.iruixos.markandmantle.RecyclingCheck.Stack;
import org.bukkit.inventory.ItemStack;

/** Substitute only the game server's native item deserializer. Paper's array framing runs unchanged. */
public interface InternalAPIBridge {
    static InternalAPIBridge get() { return Stack::decode; }
    ItemStack deserializeItem(byte[] bytes);
}
