package com.iruixos.markandmantle;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.RegistryBuilderFactory;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.DialogRegistryEntry;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import org.bukkit.NamespacedKey;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

public record RecordedDialog(DialogBase base, DialogType type) implements Dialog {
    @Override public NamespacedKey getKey() { throw new UnsupportedOperationException("Inline dialog"); }

    public static RecordedDialog capture(Consumer<RegistryBuilderFactory<Dialog, ? extends DialogRegistryEntry.Builder>> configure) {
        var fields = new HashMap<String, Object>();
        var entry = setters(DialogRegistryEntry.Builder.class, fields, DialogRegistryEntry.class);
        @SuppressWarnings("unchecked")
        RegistryBuilderFactory<Dialog, DialogRegistryEntry.Builder> factory = FixtureServer.stub(RegistryBuilderFactory.class,
                (method, args) -> method.equals("empty") ? entry : FixtureServer.unexpected(method));
        configure.accept(factory);
        return new RecordedDialog((DialogBase) fields.get("base"), (DialogType) fields.get("type"));
    }

    public static <B,T> B builder(Class<B> builder, Class<T> result, String key, Object initial) {
        return setters(builder, new HashMap<>(Map.of(key, initial)), result);
    }

    private static <B,T> B setters(Class<B> builder, Map<String, Object> fields, Class<T> result) {
        return builder.cast(Proxy.newProxyInstance(builder.getClassLoader(), new Class<?>[] {builder}, (self, method, args) -> {
            if (method.getName().equals("build")) {
                var snapshot = Map.copyOf(fields);
                return FixtureServer.stub(result, (name, ignored) -> snapshot.get(name));
            }
            if (args == null || args.length != 1) throw new AssertionError(method);
            fields.put(method.getName(), args[0]);
            return self;
        }));
    }
}
