package dev.twinly.compat;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.twinly.TwinlyClient;
import dev.twinly.TwinlyConfig;
import dev.twinly.diagnostics.SwitchDiagnostics;
import dev.twinly.diagnostics.SwitchDiagnostics.Kind;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.jspecify.annotations.Nullable;

/** Exact-version, independent experiments. Never change another mod's settings or shut its workers down. */
public final class RendererSwapCompat {
    private RendererSwapCompat() {}
    private static boolean entityUnavailable, immediatelyFastUnavailable, sodiumUnavailable;

    public interface DisplayedLevel {
        @Nullable ClientLevel twinly$displayedLevel();
    }
    public interface PendingGeometry {
        void twinly$prepareGeometry(ClientLevel level);
    }

    private static boolean version(String id, String version) {
        return FabricLoader.getInstance().getModContainer(id)
            .map(c -> version.equals(c.getMetadata().getVersion().getFriendlyString())).orElse(false);
    }
    public static boolean sodiumSupported() {
        return version("minecraft", "26.3") && version("sodium", "0.9.2+mc26.3");
    }
    public static boolean entityCullingSupported() {
        return version("minecraft", "26.3") && version("entityculling", "1.11.3");
    }
    public static boolean immediatelyFastSupported() {
        return version("minecraft", "26.3") && version("immediatelyfast", "1.17.1+26.3");
    }

    public static @Nullable ClientLevel cullingWorld(Minecraft mc) {
        // Called by Provider.prepareChunk on EntityCulling's worker. No lock, config I/O,
        // session lookup, or temporarily installed background ClientLevel on this path.
        if (TwinlyConfig.get().experimentalEntityCullingSwap
                && mc.levelExtractor instanceof DisplayedLevel visible) return visible.twinly$displayedLevel();
        return mc.level;
    }

    /** Exactly the same snapshot release as EntityCulling uses upon leaving a world.
     * Its worker may still finish a previous iteration; no waits or thread interruptions. */
    public static void clearCullingSnapshot(Object task) throws ReflectiveOperationException {
        Class<?> type = task.getClass();
        var ingame = type.getMethod("setIngame", boolean.class);
        var entities = type.getMethod("setEntitiesForRendering", List.class);
        var blocks = type.getMethod("setBlockEntities", List.class);
        ingame.invoke(task, false);
        // Replace snapshots rather than mutating lists the asynchronous worker may be iterating.
        entities.invoke(task, List.of());
        blocks.invoke(task, List.of());
    }

    /** The intentional world swap bypasses Minecraft.setLevel. Reproduce only known lifecycle hooks. */
    public static void beforeWorldChange(Minecraft mc) {
        if (!mc.isSameThread()) return;
        if (TwinlyConfig.get().experimentalEntityCullingSwap && !entityUnavailable && entityCullingSupported()) {
            long start = SwitchDiagnostics.startTimer();
            try {
                Class<?> base = Class.forName("dev.tr7zw.entityculling.EntityCullingModBase");
                Object mod = base.getField("instance").get(null);
                if (mod != null) {
                    Object task = base.getField("cullTask").get(mod);
                    if (task != null) clearCullingSnapshot(task);
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                entityUnavailable = true;
                TwinlyClient.LOGGER.warn("EntityCulling handover experiment unavailable", e);
            } finally {
                SwitchDiagnostics.finishTimer(Kind.ENTITY_CULLING_HANDOVER, start);
            }
        }
        if (TwinlyConfig.get().experimentalImmediatelyFastSwap && !immediatelyFastUnavailable
                && immediatelyFastSupported() && RenderSystem.isOnRenderThread()) {
            long start = SwitchDiagnostics.startTimer();
            try {
                Class.forName("net.raphimc.immediatelyfast.ImmediatelyFast").getMethod("onLevelChange").invoke(null);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                immediatelyFastUnavailable = true;
                TwinlyClient.LOGGER.warn("ImmediatelyFast handover experiment unavailable", e);
            } finally {
                SwitchDiagnostics.finishTimer(Kind.IMMEDIATELYFAST_HANDOVER, start);
            }
        }
    }

    /** Finish the already pending level-reset/terrain-invalidate work on the render thread. */
    public static void prepareTerrain(Minecraft mc) {
        if (!TwinlyConfig.get().experimentalSodiumSwap || sodiumUnavailable || !sodiumSupported()
                || !mc.isSameThread() || !RenderSystem.isOnRenderThread() || mc.level == null || mc.player == null
                || !(mc.levelExtractor instanceof PendingGeometry pending)) return;
        long start = SwitchDiagnostics.startTimer();
        try {
            pending.twinly$prepareGeometry(mc.level);
        } catch (RuntimeException | LinkageError e) {
            sodiumUnavailable = true;
            TwinlyClient.LOGGER.warn("Sodium handover experiment unavailable; normal rendering remains scheduled", e);
        } finally {
            SwitchDiagnostics.finishTimer(Kind.SODIUM_HANDOVER, start);
        }
    }
}
