package io.papermc.paper.registry.data.dialog;

import com.iruixos.markandmantle.RecordedDialog;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.PlainMessageDialogBody;
import io.papermc.paper.registry.data.dialog.type.MultiActionType;
import io.papermc.paper.registry.data.dialog.type.NoticeType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import java.util.List;

/** Server-side values consumed by the Paper API's actual action, body and layout factories. */
public interface DialogInstancesProvider {
    static DialogInstancesProvider instance() { return new DialogInstancesProvider() {}; }

    default DialogBase.Builder dialogBaseBuilder(Component title) {
        return RecordedDialog.builder(DialogBase.Builder.class, DialogBase.class, "title", title);
    }
    default ActionButton.Builder actionButtonBuilder(Component label) {
        return RecordedDialog.builder(ActionButton.Builder.class, ActionButton.class, "label", label);
    }
    default DialogAction.StaticAction staticAction(ClickEvent<?> event) { return () -> event; }
    default PlainMessageDialogBody plainMessageDialogBody(Component contents, int width) {
        record Message(Component contents, int width) implements PlainMessageDialogBody {}
        return new Message(contents, width);
    }
    default MultiActionType.Builder multiAction(List<ActionButton> buttons) {
        return RecordedDialog.builder(MultiActionType.Builder.class, MultiActionType.class, "actions", List.copyOf(buttons));
    }
    default NoticeType notice(ActionButton exit) { return () -> exit; }
}
