package dev.twinly.compat;

import dev.twinly.TwinlyClient;
import dev.twinly.session.Session;
import java.lang.reflect.Method;
import java.util.Set;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import org.jspecify.annotations.Nullable;

/**
 * Xaero's Minimap and World Map have one global session each: on a switch it's moved to the new
 * account. Keeping background accounts out of it is done in {@code mixin.compat.Xaero*}.
 */
final class XaeroCompat {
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
