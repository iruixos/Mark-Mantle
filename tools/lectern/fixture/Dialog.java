package io.papermc.paper.dialog;

import com.iruixos.markandmantle.RecordedDialog;
import io.papermc.paper.registry.RegistryBuilderFactory;
import io.papermc.paper.registry.data.dialog.DialogRegistryEntry;
import net.kyori.adventure.dialog.DialogLike;
import org.bukkit.Keyed;
import java.util.function.Consumer;

/** The fixture captures the entry a Paper server would send to the client. */
public interface Dialog extends Keyed, DialogLike {
    static Dialog create(Consumer<RegistryBuilderFactory<Dialog, ? extends DialogRegistryEntry.Builder>> configure) {
        return RecordedDialog.capture(configure);
    }
}
