package dev.twinly.compat;

import dev.twinly.TwinlyClient;
import dev.twinly.session.Session;
import dev.twinly.session.SessionManager;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.EntrypointContainer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundSetDefaultSpawnPositionPacket;
import org.jspecify.annotations.Nullable;

/**
 * Runs the {@link CompatModule}s: routes mod payloads to the module that owns their namespace and
 * tells every module about switches, ticks and closed sessions.
 */
public final class ModCompat {
	/** Login packet of the vanilla connection, seen before adoptForeground made a Session for it. */
	private static @Nullable ClientboundLoginPacket pendingForegroundLogin;
	private static final Map<Session, State> STATES = new WeakHashMap<>();
	private static final List<CompatModule> MODULES = new ArrayList<>();
	private static final Map<String, CompatModule> BY_NAMESPACE = new HashMap<>();

	static final class State {
		@Nullable ClientPacketListener listener;
		@Nullable ClientboundLoginPacket loginPacket;
		@Nullable Object svcSecret;
		ClientPlayNetworking.@Nullable PlayPayloadHandler<?> pvHandler;
		@Nullable CustomPacketPayload pvInitPayload;
		final List<SavedPayload> xaeroPayloads = new ArrayList<>();
		final XaeroSpawnSnapshot<ClientPacketListener, ClientLevel, ClientboundSetDefaultSpawnPositionPacket> xaeroSpawn =
			new XaeroSpawnSnapshot<>();

		void resetIfListenerChanged(ClientPacketListener l) {
			if (listener == l) return;
			listener = l;
			loginPacket = null;
			svcSecret = null;
			pvHandler = null;
			pvInitPayload = null;
			xaeroPayloads.clear();
			xaeroSpawn.clear();
		}
	}

	record SavedPayload(ClientPlayNetworking.PlayPayloadHandler<?> handler, CustomPacketPayload payload) {}

	private ModCompat() {}

	static State state(Session s) {
		return STATES.computeIfAbsent(s, k -> new State());
	}

	public static void onLoginPacket(ClientPacketListener listener, ClientboundLoginPacket packet) {
		Session s = SessionManager.byConnection(listener.getConnection());
		if (s == null) {
			if (!SessionManager.inBackground()) pendingForegroundLogin = packet;
			return;
		}
		State st = state(s);
		st.resetIfListenerChanged(listener);
		st.loginPacket = packet;
	}

	/** Observe the vanilla packet only after processing, while its actual level is selected. */
	public static void onSpawnPacket(ClientPacketListener listener, ClientboundSetDefaultSpawnPositionPacket packet) {
		Minecraft mc = Minecraft.getInstance();
		if (!mc.isSameThread() || !XaeroCompat.experimentSupported() || mc.level == null
				|| mc.level != listener.getLevel() || mc.getConnection() != listener) return;
		Session s = SessionManager.byListener(listener);
		if (s == null || s.closed || s.listener() != listener
				|| s != (SessionManager.inBackground() ? SessionManager.current() : SessionManager.active())) return;
		State st = state(s);
		st.resetIfListenerChanged(listener);
		st.xaeroSpawn.capture(listener, mc.level, packet);
	}

	public static void onAdoptForeground(Session s, ClientPacketListener listener) {
		State st = state(s);
		st.resetIfListenerChanged(listener);
		if (pendingForegroundLogin != null) {
			st.loginPacket = pendingForegroundLogin;
			pendingForegroundLogin = null;
		}
	}

	/** Registers the built-in modules and the ones other mods ship. Called once at startup. */
	public static void init() {
		register(VoiceCompat.MODULE);
		if (FabricLoader.getInstance().isModLoaded("journeymap")) register(JourneyMapCompat.MODULE);
		register(XaeroCompat.MODULE);
		register(JadeCompat.MODULE);
		if (MalilibSupport.available()) register(MalilibSwapCompat.MODULE);
		for (EntrypointContainer<CompatModule> e : FabricLoader.getInstance().getEntrypointContainers("twinly:compat", CompatModule.class)) {
			try {
				register(e.getEntrypoint());
				TwinlyClient.LOGGER.info("Compat module from {} loaded", e.getProvider().getMetadata().getId());
			} catch (Throwable t) {
				TwinlyClient.LOGGER.warn("Compat module from {} failed to load", e.getProvider().getMetadata().getId(), t);
			}
		}
	}

	public static void register(CompatModule module) {
		MODULES.add(module);
		for (String ns : module.namespaces()) BY_NAMESPACE.putIfAbsent(ns, module);
	}

	/**
	 * Fabric play payloads go through here. Returns true if the payload must not be delivered now
	 * (a voice or map packet for a background account, for example).
	 */
	public static boolean onPlayPayload(ClientPacketListener listener, ClientPlayNetworking.PlayPayloadHandler<?> handler, CustomPacketPayload payload) {
		CompatModule module = BY_NAMESPACE.get(payload.type().id().getNamespace());
		if (module == null) return false;
		Session s = SessionManager.byConnection(listener.getConnection());
		boolean bg = SessionManager.inBackground() || SessionManager.isBackground(s);
		Session session = s == null && !bg ? SessionManager.active() : s;
		return guard(module, () -> module.onPayload(session, listener, handler, payload, bg), bg);
	}

	/** Called in SessionManager.switchTo before the target is applied to Minecraft. */
	public static void beforeSwitch(@Nullable Session prev, Session target) {
		each(m -> m.beforeSwitch(prev, target));
	}

	/** Called in SessionManager.switchTo once the target is on screen, before deferred chunks replay. */
	public static void afterSwitch(Session target) {
		// set up in reverse order of teardown
		for (CompatModule m : MODULES.reversed()) {
			try {
				m.afterSwitch(target);
			} catch (RuntimeException | LinkageError e) {
				TwinlyClient.LOGGER.warn("Compat module {} failed", m.getClass().getName(), e);
			}
		}
	}

	public static void tick() {
		each(CompatModule::tick);
	}

	public static void onSessionClosed(Session s) {
		STATES.remove(s);
		each(m -> m.onSessionClosed(s));
	}

	public static void onPark(Session session) {
		pendingForegroundLogin = null;
		each(m -> m.onPark(session));
	}

	public static void onForegroundDisconnect() {
		pendingForegroundLogin = null;
		each(CompatModule::onForegroundDisconnect);
	}

	// One broken module shouldn't take switching down with it
	private static void each(Consumer<CompatModule> action) {
		for (CompatModule m : MODULES) {
			try {
				action.accept(m);
			} catch (RuntimeException | LinkageError e) {
				TwinlyClient.LOGGER.warn("Compat module {} failed", m.getClass().getName(), e);
			}
		}
	}

	private static boolean guard(CompatModule m, BooleanSupplier action, boolean fallback) {
		try {
			return action.getAsBoolean();
		} catch (RuntimeException | LinkageError e) {
			TwinlyClient.LOGGER.warn("Compat module {} failed", m.getClass().getName(), e);
			return fallback;
		}
	}
}
