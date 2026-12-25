package dev.twinly.compat;

import dev.twinly.TwinlyClient;
import dev.twinly.TwinlyConfig;
import dev.twinly.session.Session;
import dev.twinly.session.SessionManager;
import java.lang.reflect.Method;
import java.util.Set;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundSetDefaultSpawnPositionPacket;
import org.jspecify.annotations.Nullable;

/**
 * Xaero's Minimap and World Map have one global session each: on a switch it's moved to the new
 * account. Keeping background accounts out of it is done in {@code mixin.compat.Xaero*}.
 */
public final class XaeroCompat {
	private static final int MAX_SAVED_PAYLOADS = 16;

	private static boolean mmChecked;
	private static boolean mmReady;
	private static @Nullable Method mmOnPlayNetHandler;
	private static @Nullable Method mmOnCleanup;

	private static boolean wmChecked;
	private static boolean wmReady;
	private static @Nullable Method wmOnPlayNetHandler;
	private static @Nullable Method wmOnCleanup;

	static final CompatModule MODULE = new CompatModule() {
		@Override
		public Set<String> namespaces() {
			return Set.of("xaerominimap", "xaeroworldmap", "xaerobetterpvp");
		}

		@Override
		public boolean onPayload(@Nullable Session s, ClientPacketListener listener,
				ClientPlayNetworking.PlayPayloadHandler<?> handler, CustomPacketPayload payload, boolean background) {
			if (s != null) XaeroCompat.onPayload(s, listener, handler, payload);
			return background;
		}

		@Override
		public void beforeSwitch(@Nullable Session prev, Session target) {
			onSwitchAway(prev);
		}

		@Override
		public void onPark(Session session) {
			onSwitchAway(session);
		}

		@Override
		public void afterSwitch(Session target) {
			onSwitchTo(target);
		}
	};

	private XaeroCompat() {}

	// Allow enabling during an existing session. This is one packet per session (weak world/listener),
	// not a full map snapshot. Unsupported versions have no extra work.
	public static boolean experimentSupported() {
		return minimapExperimentSupported() || worldMapExperimentSupported();
	}

	private static boolean minimapExperimentSupported() {
		return verifiedVersion("xaerominimap", Set.of("26.6.2", "26.6.3"));
	}

	private static boolean worldMapExperimentSupported() {
		return verifiedVersion("xaeroworldmap", Set.of("1.47.2", "1.47.3"));
	}

	private static boolean verifiedVersion(String id, Set<String> versions) {
		return FabricLoader.getInstance().getModContainer(id)
			.map(mod -> versions.contains(mod.getMetadata().getVersion().getFriendlyString())).orElse(false);
	}

	static void onPayload(Session s, ClientPacketListener listener, ClientPlayNetworking.PlayPayloadHandler<?> handler, CustomPacketPayload payload) {
		ModCompat.State st = ModCompat.state(s);
		st.resetIfListenerChanged(listener);
		if (st.xaeroPayloads.size() < MAX_SAVED_PAYLOADS) {
			st.xaeroPayloads.add(new ModCompat.SavedPayload(handler, payload));
		}
	}

	static void onSwitchAway(@Nullable Session prev) {
		if (prev == null) return;
		ClientPacketListener pl = prev.listener();
		if (pl == null) return;
		if (ensureMinimap()) {
			try {
				mmOnCleanup.invoke(null, pl);
			} catch (Throwable t) {
				TwinlyClient.LOGGER.warn("Failed to cleanup Xaero's Minimap session on switch", t);
			}
		}
		if (ensureWorldMap()) {
			try {
				wmOnCleanup.invoke(null, pl);
			} catch (Throwable t) {
				TwinlyClient.LOGGER.warn("Failed to cleanup Xaero's World Map session on switch", t);
			}
		}
	}

	static void onSwitchTo(Session target) {
		ClientPacketListener tl = target.listener();
		if (tl == null) return;
		ModCompat.State st = ModCompat.state(target);
		if (st.listener != tl) st.resetIfListenerChanged(tl);
		ClientboundLoginPacket login = st.loginPacket;
		if (login == null) return;

		if (ensureMinimap()) {
			try {
				mmOnPlayNetHandler.invoke(null, tl, login);
			} catch (Throwable t) {
				TwinlyClient.LOGGER.warn("Failed to init Xaero's Minimap session for {}", target.name(), t);
			}
		}
		if (ensureWorldMap()) {
			try {
				wmOnPlayNetHandler.invoke(null, tl, login);
			} catch (Throwable t) {
				TwinlyClient.LOGGER.warn("Failed to init Xaero's World Map session for {}", target.name(), t);
			}
		}
		if (!st.xaeroPayloads.isEmpty()) {
			for (ModCompat.SavedPayload saved : st.xaeroPayloads) {
				try {
					VoiceCompat.replayPayload(tl, saved.handler(), saved.payload());
				} catch (Throwable t) {
					TwinlyClient.LOGGER.warn("Failed to replay Xaero payload for {}", target.name(), t);
				}
			}
		}
		if (TwinlyConfig.get().experimentalXaeroSwap) replaySpawnBeforeControl(target, tl, st);
	}

	private static void replaySpawnBeforeControl(Session target, ClientPacketListener listener, ModCompat.State st) {
		Minecraft mc = Minecraft.getInstance();
		if (!mc.isSameThread() || SessionManager.inBackground() || SessionManager.active() != target
				|| target.closed || mc.level == null || mc.player == null || mc.player.connection != listener
				|| mc.level != listener.getLevel() || mc.getConnection() != listener) return;
		ClientboundSetDefaultSpawnPositionPacket spawn = st.xaeroSpawn.match(listener, mc.level);
		if (spawn == null) return; // Never fabricate a spawn or use a packet from a prior backend/dimension.
		long start = System.nanoTime();
		boolean minimap = false, world = false;
		if (mmReady && minimapExperimentSupported()) {
			try {
				Class<?> core = Class.forName("xaero.common.core.XaeroMinimapCore");
				Class<?> type = Class.forName("xaero.common.XaeroMinimapSession");
				if (nativeOwner(type, mc.player) != null) {
					core.getMethod("onSpawn", ClientboundSetDefaultSpawnPositionPacket.class).invoke(null, spawn);
					minimap = true;
				}
			} catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
				TwinlyClient.LOGGER.warn("Xaero minimap spawn replay unavailable", e);
			}
		}
		if (wmReady && worldMapExperimentSupported()) {
			try {
				Class<?> core = Class.forName("xaero.map.core.XaeroWorldMapCore");
				Class<?> type = Class.forName("xaero.map.WorldMapSession");
				Object owner = nativeOwner(type, mc.player);
				if (owner != null && Boolean.TRUE.equals(type.getMethod("isUsable").invoke(owner))) {
					// Native spawn method populates latestSpawn. Without that packet the new processor
					// may not find an automatic world id on a vanilla server. Native server-level ids
					// are still preferred by Xaero itself.
					core.getMethod("handlePlayerSetSpawnPacket", ClientboundSetDefaultSpawnPositionPacket.class)
						.invoke(null, spawn);
					// Move the normal first-render binding to the handover, using Xaero's own sync.
					// Do this once, no renderer/tick calls, no waiting on workers or bypassing any saves.
					Object processor = type.getMethod("getMapProcessor").invoke(owner);
					if (processor != null) processor.getClass().getMethod("setMainValues").invoke(processor);
					world = true;
				}
			} catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
				TwinlyClient.LOGGER.warn("Xaero world-map spawn replay unavailable", e);
			}
		}
		if (minimap || world) TwinlyClient.LOGGER.info(
			"Experimental Xaero handover: minimap={}, worldMap={}, elapsedMs={}",
			minimap, world, (System.nanoTime() - start) / 1_000_000L);
	}

	private static @Nullable Object nativeOwner(Class<?> type, LocalPlayer player) throws ReflectiveOperationException {
		Object bound = type.getMethod("getForPlayer", LocalPlayer.class).invoke(null, player);
		Object current = type.getMethod("getCurrentSession").invoke(null);
		return bound != null && bound == current ? bound : null;
	}

	private static boolean ensureMinimap() {
		if (mmChecked) return mmReady;
		mmChecked = true;
		FabricLoader loader = FabricLoader.getInstance();
		if (!loader.isModLoaded("xaerominimap") && !loader.isModLoaded("xaerobetterpvp")) return false;
		try {
			Class<?> core = Class.forName("xaero.common.core.XaeroMinimapCore");
			mmOnPlayNetHandler = core.getMethod("onPlayNetHandler", ClientPacketListener.class, ClientboundLoginPacket.class);
			mmOnCleanup = core.getMethod("onPlayNetHandlerCleanup", ClientPacketListener.class);
			mmReady = true;
		} catch (Throwable t) {
			TwinlyClient.LOGGER.warn("Xaero's Minimap compat unavailable", t);
			mmReady = false;
		}
		return mmReady;
	}

	private static boolean ensureWorldMap() {
		if (wmChecked) return wmReady;
		wmChecked = true;
		if (!FabricLoader.getInstance().isModLoaded("xaeroworldmap")) return false;
		try {
			Class<?> fabricCore = Class.forName("xaero.map.core.XaeroWorldMapCoreFabric");
			Class<?> core = Class.forName("xaero.map.core.XaeroWorldMapCore");
			wmOnPlayNetHandler = fabricCore.getMethod("onPlayNetHandler", ClientPacketListener.class, ClientboundLoginPacket.class);
			wmOnCleanup = core.getMethod("onPlayNetHandlerCleanup", ClientPacketListener.class);
			wmReady = true;
		} catch (Throwable t) {
			TwinlyClient.LOGGER.warn("Xaero's World Map compat unavailable", t);
			wmReady = false;
		}
		return wmReady;
	}
}
