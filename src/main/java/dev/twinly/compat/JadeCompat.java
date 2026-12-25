package dev.twinly.compat;

import dev.twinly.TwinlyClient;
import dev.twinly.TwinlyConfig;
import dev.twinly.session.Session;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import org.jspecify.annotations.Nullable;

/** Jade's ordinary no-level tick clears its tooltip and progress tracker.
 * Twinly's direct handover does not necessarily run that tick. This opt-in
 * performs only those native visual resets before binding the next world.
 * No global reload, server messages, config changes or third-party classes in the jar.
 */
public final class JadeCompat implements CompatModule {
    public static final JadeCompat MODULE = new JadeCompat();
    private static boolean failed;
    private static @Nullable Hooks hooks;

    private JadeCompat() {}

    public static boolean experimentSupported() {
        return FabricLoader.getInstance().getModContainer("jade")
                .map(m -> m.getMetadata().getVersion().getFriendlyString().equals("26.3.5+fabric"))
                .orElse(false);
    }

    @Override public Set<String> namespaces() { return Set.of(); }

    @Override public void beforeSwitch(@Nullable Session previous, Session target) {
        if (previous == null || previous == target) return;
        clearVisualState();
    }

    private static void clearVisualState() {
        if (!TwinlyConfig.get().experimentalJadeSwap || !experimentSupported() || failed) return;
        try {
            if (hooks == null) hooks = Hooks.resolve(JadeCompat.class.getClassLoader());
            hooks.clear();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            hooks = null;
            failed = true;
            TwinlyClient.LOGGER.warn("Jade visual handover experiment unavailable; native behavior retained", e);
        }
    }

    record Hooks(Method tickHandler, Method clearState, Method clearLinger, Method pinned) {
        static Hooks resolve(ClassLoader loader) throws ReflectiveOperationException {
            Class<?> client = Class.forName("snownee.jade.JadeClient", false, loader);
            Class<?> handler = Class.forName("snownee.jade.overlay.WailaTickHandler", false, loader);
            Class<?> overlay = Class.forName("snownee.jade.overlay.OverlayRenderer", false, loader);
            Class<?> ui = Class.forName("snownee.jade.api.ui.JadeUI", false, loader);
            return new Hooks(expect(client, "tickHandler", handler, true),
                    expect(handler, "clearState", void.class, false),
                    expect(overlay, "clearLingerTooltip", void.class, true),
                    expect(ui, "isPinned", boolean.class, true));
        }
        static Method expect(Class<?> owner, String name, Class<?> returns, boolean isStatic)
                throws NoSuchMethodException {
            Method method = owner.getMethod(name);
            if (method.getReturnType() != returns || Modifier.isStatic(method.getModifiers()) != isStatic)
                throw new NoSuchMethodException(owner.getName() + "." + name);
            return method;
        }
        void clear() throws ReflectiveOperationException {
            // A pinned tooltip is an explicit user action; do not unpin/blank it during a swap.
            if ((boolean) pinned.invoke(null)) return;
            Object handler = tickHandler.invoke(null);
            if (handler == null) return;
            clearLinger.invoke(null);
            clearState.invoke(handler);
        }
    }
}
