package dev.twinly.compat;

import dev.twinly.TwinlyClient;
import dev.twinly.TwinlyConfig;
import dev.twinly.session.Session;
import dev.twinly.session.SessionManager;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.ChunkPos;
import org.jspecify.annotations.Nullable;

/**
 * Native Litematica visual refreshes and MiniHUD height/light invalidations ordinarily use one
 * process-global renderer even while a background packet temporarily installs a different level.
 * Defer/coalesce just these renderer notifications, not world events, placement management,
 * schematic verifiers, packet handling, disk I/O, or tool interactions.
 */
public final class MalilibSwapCompat implements CompatModule {
	static final MalilibSwapCompat MODULE = new MalilibSwapCompat();
	private static final DeferredVisualUpdates<ClientLevel> pending = new DeferredVisualUpdates<>();

	public interface Refresh { void twinly$refreshChunk(int x, int z); }
	// Both audited receivers are mod-owned singletons, not per-world objects.
	private static @Nullable Refresh schematicRefresh;
	private static @Nullable Refresh miniHudRefresh;
	private static final Set<Class<?>> warnedRefreshers = new HashSet<>();

	private MalilibSwapCompat() {}

	public static boolean experimentSupported() { return MalilibSupport.available(); }
	@Override public Set<String> namespaces() { return Set.of(); }

	private static @Nullable ClientLevel backgroundLevel() {
		if (!TwinlyConfig.get().experimentalMalilibSwap) return null;
		Minecraft mc = Minecraft.getInstance();
		return mc != null && mc.isSameThread() && SessionManager.inBackground() ? mc.level : null;
	}

	public static boolean schematic(Refresh nativeRefresh, int x, int z) {
		ClientLevel level = backgroundLevel();
		if (level == null) return false;
		schematicRefresh = nativeRefresh;
		return pending.schematic(level, ChunkPos.pack(x, z));
	}

	public static boolean miniHud(Refresh nativeRefresh, int x, int z) {
		ClientLevel level = backgroundLevel();
		if (level == null) return false;
		var camera = Minecraft.getInstance().getCameraEntity();
		if (camera == null) return false;
		var pos = camera.position();
		// Exact native visibility gate. A far-away no-op need not schedule a refresh on return.
		if (Math.abs(pos.x - (x << 4) - 8.0) > 48.0 && Math.abs(pos.z - (z << 4) - 8.0) > 48.0)
			return false;
		miniHudRefresh = nativeRefresh;
		pending.miniHud(level);
		return true;
	}

	@Override
	public void afterSwitch(Session target) {
		Minecraft mc = Minecraft.getInstance();
		var level = mc.level;
		if (level == null || target.level() != level) return;
		var updates = pending.take(level);
		if (updates == null) return;
		// Replay even if the option was turned off while the account was parked. This is after
		// world/camera activation and before input control returns; no delayed tasks follow the user.
		updates.replay(chunk -> {
			if (schematicRefresh != null) refresh(schematicRefresh, ChunkPos.getX(chunk), ChunkPos.getZ(chunk));
		}, () -> {
			if (miniHudRefresh != null && mc.getCameraEntity() != null) {
				var pos = mc.getCameraEntity().chunkPosition();
				refresh(miniHudRefresh, pos.x(), pos.z());
			}
		});
	}

	private static void refresh(Refresh nativeRefresh, int x, int z) {
		try {
			nativeRefresh.twinly$refreshChunk(x, z);
		} catch (RuntimeException | LinkageError e) {
			if (warnedRefreshers.add(nativeRefresh.getClass()))
				TwinlyClient.LOGGER.warn("Deferred visual refresh failed for {} ({})", nativeRefresh.getClass().getSimpleName(), e.getClass().getSimpleName());
		}
	}

	/** Exact old world from a retired background context; never discard the new world's queue. */
	public static void worldRetired(@Nullable ClientLevel world) {
		if (world != null) pending.discard(world);
	}

	@Override
	public void onSessionClosed(Session s) {
		worldRetired(s.level());
	}
}
