package dev.twinly.compat;

import dev.twinly.TwinlyClient;
import dev.twinly.session.Session;
import java.lang.reflect.Method;
import java.util.Set;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.fabricmc.fabric.impl.networking.client.ClientNetworkingImpl;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jspecify.annotations.Nullable;

/** Optional handoff for Simple Voice Chat and Plasmo Voice. */
final class VoiceCompat {
	private static boolean pvChecked;
	private static @Nullable Method pvOnServerDisconnect;
	private static @Nullable Object pvInstance;

	static final CompatModule MODULE = new CompatModule() {
		@Override
		public Set<String> namespaces() {
			return Set.of("voicechat", "plasmo");
		}

		@Override
		public boolean onPayload(@Nullable Session session, ClientPacketListener listener,
				ClientPlayNetworking.PlayPayloadHandler<?> handler, CustomPacketPayload payload, boolean background) {
			if ("plasmo".equals(payload.type().id().getNamespace())) {
				if (session != null) capturePlasmo(session, listener, handler, payload);
			} else if (session != null && "secret".equals(payload.type().id().getPath())) {
				SimpleVoiceChatCompat.onSecret(session, listener, payload);
			}
			return background;
		}

		@Override
		public void beforeSwitch(@Nullable Session previous, Session target) {
			SimpleVoiceChatCompat.park(previous);
			disconnectPlasmo();
		}

		@Override
		public void onPark(Session session) {
			SimpleVoiceChatCompat.park(session);
			disconnectPlasmo();
		}

		@Override
		public void afterSwitch(Session target) {
			ClientPacketListener listener = target.listener();
			if (listener == null) return;
			ModCompat.State state = ModCompat.state(target);
			state.resetIfListenerChanged(listener);
			SimpleVoiceChatCompat.activate(target, listener);
			if (ensurePlasmo() && state.pvHandler != null && state.pvInitPayload != null) {
				try {
					replayPayload(listener, state.pvHandler, state.pvInitPayload);
				} catch (RuntimeException | LinkageError e) {
					TwinlyClient.LOGGER.warn("Failed to reconnect Plasmo Voice for {}", target.name(), e);
				}
			}
		}

		@Override
		public void tick() {
			SimpleVoiceChatCompat.tick();
		}

		@Override
		public void onSessionClosed(Session session) {
			SimpleVoiceChatCompat.onSessionClosed(session);
		}

		@Override
		public void onForegroundDisconnect() {
			SimpleVoiceChatCompat.disconnect();
			disconnectPlasmo();
		}
	};

	private VoiceCompat() {}

	private static void capturePlasmo(Session session, ClientPacketListener listener,
			ClientPlayNetworking.PlayPayloadHandler<?> handler, CustomPacketPayload payload) {
		ModCompat.State state = ModCompat.state(session);
		state.resetIfListenerChanged(listener);
		// Plasmo's first payload asks for the player's voice info. Replaying it starts a fresh handshake.
		if (state.pvInitPayload == null) {
			state.pvHandler = handler;
			state.pvInitPayload = payload;
		}
	}

	private static void disconnectPlasmo() {
		if (!ensurePlasmo()) return;
		try {
			pvOnServerDisconnect.invoke(pvInstance);
		} catch (ReflectiveOperationException | RuntimeException e) {
			TwinlyClient.LOGGER.warn("Failed to disconnect Plasmo Voice on switch", e);
		}
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	static void replayPayload(ClientPacketListener listener, ClientPlayNetworking.PlayPayloadHandler handler, CustomPacketPayload payload) {
		Minecraft mc = Minecraft.getInstance();
		PacketSender sender = ClientNetworkingImpl.getAddon(listener);
		ClientPlayNetworking.Context context = new ClientPlayNetworking.Context() {
			@Override
			public Minecraft client() {
				return mc;
			}

			@Override
			public LocalPlayer player() {
				return mc.player;
			}

			@Override
			public PacketSender responseSender() {
				return sender;
			}
		};
		handler.receive(payload, context);
	}

	private static boolean ensurePlasmo() {
		if (!pvChecked) {
			pvChecked = true;
			if (!FabricLoader.getInstance().isModLoaded("plasmovoice")) return false;
			try {
				Class<?> mod = Class.forName("su.plo.voice.client.ModVoiceClient");
				pvOnServerDisconnect = mod.getDeclaredMethod("onServerDisconnect");
				pvOnServerDisconnect.setAccessible(true);
				pvInstance = mod.getField("INSTANCE").get(null);
			} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
				TwinlyClient.LOGGER.warn("Plasmo Voice compat unavailable", e);
			}
		}
		return pvInstance != null;
	}
}
