package dev.twinly.compat;

import dev.twinly.TwinlyClient;
import dev.twinly.session.Session;
import dev.twinly.session.SessionManager;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jspecify.annotations.Nullable;

/** Keeps Simple Voice Chat's UDP endpoint per play listener and gives audio devices to the foreground. */
public final class SimpleVoiceChatCompat {
	private static final String PREFIX = "de.maxhenkel.voicechat.";
	private static final Object VOICE_EVENTS = new Object();
	private static final long FALLBACK_NANOS = 550_000_000L;
	private static final Map<Session, Parked> PARKED = new IdentityHashMap<>();
	private static final Map<Object, Boolean> SILENT_CLIENTS = new ConcurrentHashMap<>();
	private static final Map<Object, Boolean> SILENT_CONNECTIONS = new ConcurrentHashMap<>();
	private static final Map<UUID, Preferences> PREFERENCES = new HashMap<>();
	private static volatile @Nullable Bindings bindings;
	private static boolean checked;
	private static @Nullable Retry retry;

	private record Preferences(boolean muted, boolean disabled) {}
	private record PlayerStates(@Nullable Object group, Map<?, ?> players, Map<?, ?> groups) {}
	private record Parked(ClientPacketListener listener, Object client, Object connection, PlayerStates states) {}
	private record Retry(Session session, ClientPacketListener listener, Object secret, long at) {}

	private SimpleVoiceChatCompat() {}

	static void onSecret(Session session, ClientPacketListener listener, CustomPacketPayload payload) {
		ModCompat.State state = ModCompat.state(session);
		state.resetIfListenerChanged(listener);
		Object previous = state.svcSecret;
		state.svcSecret = payload;
		if (retry != null && retry.session == session) retry = null;
		Parked parked = PARKED.get(session);
		if (parked == null) return;
		Bindings api = bindings();
		if (api == null) return;
		try {
			if (parked.listener != listener || previous == null || !api.sameEndpoint(previous, payload)) {
				dispose(session, parked, api);
			}
		} catch (ReflectiveOperationException | RuntimeException e) {
			report("could not update a parked voice endpoint", e);
		}
	}

	static void park(@Nullable Session session) {
		retry = null;
		Bindings api = bindings();
		if (api == null) return;
		synchronized (VOICE_EVENTS) {
			try {
				Object manager = api.manager();
				Object client = api.client.get(manager);
				if (client == null) return;
				ClientPacketListener listener = session == null ? null : session.listener();
				if (session != null) PREFERENCES.put(session.account.uuid, api.preferences());
				Object connection = api.connection.invoke(client);
				if (session == null || listener == null || !api.live(connection)) {
					api.worldDisconnected.invoke(api.compat);
					return;
				}

				Parked parked = new Parked(listener, client, connection, api.playerStates());
				SILENT_CLIENTS.put(client, Boolean.TRUE);
				SILENT_CONNECTIONS.put(connection, Boolean.TRUE);
				api.client.set(manager, null);
				PARKED.put(session, parked);

				try {
					api.stopAudio(client);
					// Report the temporary disable to this Minecraft listener without changing either saved setting.
					api.worldDisconnected.invoke(api.compat);
					api.sendDisabled(listener);
				} catch (ReflectiveOperationException | RuntimeException e) {
					dispose(session, parked, api);
					throw e;
				}
			} catch (ReflectiveOperationException | RuntimeException e) {
				report("could not suspend Simple Voice Chat", e);
			}
		}
	}

	static void activate(Session session, ClientPacketListener listener) {
		Bindings api = bindings();
		if (api == null) return;
		synchronized (VOICE_EVENTS) {
			try {
				Object manager = api.manager();
				Parked parked = PARKED.get(session);
				Preferences preferences = PREFERENCES.computeIfAbsent(session.account.uuid, key -> api.preferencesUnchecked());
				if (parked != null && parked.listener == listener && api.live(parked.connection)) {
					api.restorePreferences(preferences);
					api.restorePlayerStates(parked.states);
					api.client.set(manager, parked.client);
					api.reloadSound.invoke(parked.client);
					PARKED.remove(session);
					SILENT_CLIENTS.remove(parked.client);
					SILENT_CONNECTIONS.remove(parked.connection);
					if ((boolean) api.initialized.invoke(parked.connection)) {
						api.connectedEvent.invoke(api.compat, parked.connection);
					}
					return;
				}
				if (parked != null) dispose(session, parked, api);
				api.join.invoke(manager);
				api.restorePreferences(preferences);
				ModCompat.State state = ModCompat.state(session);
				if (state.listener == listener && state.svcSecret != null) {
					retry = new Retry(session, listener, state.svcSecret, System.nanoTime() + FALLBACK_NANOS);
				}
			} catch (ReflectiveOperationException | RuntimeException e) {
				report("could not activate Simple Voice Chat", e);
			}
		}
	}

	static void disconnect() {
		retry = null;
		Bindings api = bindings();
		if (api == null) return;
		synchronized (VOICE_EVENTS) {
			try {
				if (api.client.get(api.manager()) != null) api.worldDisconnected.invoke(api.compat);
			} catch (ReflectiveOperationException | RuntimeException e) {
				report("could not close foreground voice", e);
			}
		}
	}

	static void onSessionClosed(Session session) {
		if (retry != null && retry.session == session) retry = null;
		Parked parked = PARKED.get(session);
		Bindings api = bindings;
		if (parked == null || api == null) return;
		synchronized (VOICE_EVENTS) {
			try {
				dispose(session, parked, api);
			} catch (ReflectiveOperationException | RuntimeException e) {
				report("could not close parked voice", e);
			}
		}
	}

	static void tick() {
		Bindings api = bindings;
		if (api == null) return;
		synchronized (VOICE_EVENTS) {
			var it = PARKED.entrySet().iterator();
			while (it.hasNext()) {
				var entry = it.next();
				Session session = entry.getKey();
				Parked parked = entry.getValue();
				try {
					api.timeout.invoke(parked.connection);
					if (session.closed || session.listener() != parked.listener || !api.live(parked.connection)) {
						it.remove();
						close(parked, api);
					}
				} catch (ReflectiveOperationException | RuntimeException e) {
					report("could not check a parked voice endpoint", e);
				}
			}
			Retry pending = retry;
			if (pending == null || System.nanoTime() - pending.at < 0) return;
			retry = null;
			if (pending.session != SessionManager.active() || pending.session.closed || pending.session.listener() != pending.listener) return;
			try {
				Object manager = api.manager();
				Object client = api.client.get(manager);
				if (client != null && api.connection.invoke(client) == null) api.authenticate.invoke(manager, pending.secret);
			} catch (ReflectiveOperationException | RuntimeException e) {
				report("could not reuse the current listener's voice secret", e);
			}
		}
	}

	public static boolean isSilent(Object client) {
		return SILENT_CLIENTS.containsKey(client);
	}

	public static boolean blockMicrophone(Object connection, Object message) {
		if (!SILENT_CONNECTIONS.containsKey(connection)) return false;
		Bindings api = bindings;
		if (api == null) return true;
		try {
			return api.microphonePacket.isInstance(api.networkPacket.invoke(message));
		} catch (ReflectiveOperationException | RuntimeException e) {
			return true;
		}
	}

	/** A timed-out parked socket must not emit the singleton's disconnected event. */
	public static boolean handleDisconnect(Object connection) {
		Bindings api = bindings;
		if (api == null) return false;
		synchronized (VOICE_EVENTS) {
			try {
				if (api.isForeground(connection)) return false;
				api.closeConnection.invoke(connection);
				return true;
			} catch (ReflectiveOperationException | RuntimeException e) {
				report("could not handle a detached voice socket", e);
				return true;
			}
		}
	}

	/** The acknowledgement arrives on a UDP thread, possibly after the user switched away. */
	public static void emitConnected(Object manager, Object connection) {
		Bindings api = bindings();
		synchronized (VOICE_EVENTS) {
			try {
				if (api == null) {
					manager.getClass().getMethod("emitVoiceChatConnectedEvent", connection.getClass()).invoke(manager, connection);
				} else if (api.isForeground(connection)) {
					api.connectedEvent.invoke(manager, connection);
				}
			} catch (ReflectiveOperationException | RuntimeException e) {
				report("could not finish the voice handshake", e);
			}
		}
	}

	private static void dispose(Session session, Parked parked, Bindings api) throws ReflectiveOperationException {
		PARKED.remove(session);
		close(parked, api);
	}

	private static void close(Parked parked, Bindings api) throws ReflectiveOperationException {
		try {
			api.closeClient.invoke(parked.client);
		} finally {
			SILENT_CLIENTS.remove(parked.client);
			SILENT_CONNECTIONS.remove(parked.connection);
		}
	}

	private static @Nullable Bindings bindings() {
		synchronized (VOICE_EVENTS) {
			if (checked) return bindings;
			checked = true;
			if (!FabricLoader.getInstance().isModLoaded("voicechat")) return null;
			try {
				bindings = new Bindings();
			} catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
				report("could not load the Simple Voice Chat bridge", e);
			}
			return bindings;
		}
	}

	private static void report(String message, Throwable cause) {
		TwinlyClient.LOGGER.warn("Simple Voice Chat: {}", message, cause);
	}

	private static Field field(Class<?> type, String name) throws ReflectiveOperationException {
		Field field = type.getDeclaredField(name);
		field.setAccessible(true);
		return field;
	}

	private static Method method(Class<?> type, String name, Class<?>... args) throws ReflectiveOperationException {
		Method method = type.getDeclaredMethod(name, args);
		method.setAccessible(true);
		return method;
	}

	private static final class Bindings {
		final Method instance, join, authenticate, connection, closeClient, closeConnection, timeout, connected, initialized;
		final Method closeMic, getChannels, closeChannel, reloadSound, closeSound, submitSoundTask, getRecorder, setRecording;
		final Object compat, muted, disabled;
		final Method worldDisconnected, connectedEvent, configGet, configSet, secret, secretPort, secretHost;
		final Field client, group, states, groups;
		final Method playerStateManager, groupManager, networkPacket;
		final Class<?> microphonePacket;
		final Constructor<?> updateState;

		Bindings() throws ReflectiveOperationException {
			Class<?> manager = Class.forName(PREFIX + "voice.client.ClientManager");
			Class<?> voiceClient = Class.forName(PREFIX + "voice.client.ClientVoicechat");
			Class<?> voiceConnection = Class.forName(PREFIX + "voice.client.ClientVoicechatConnection");
			Class<?> audioChannel = Class.forName(PREFIX + "voice.client.AudioChannel");
			Class<?> compatibility = Class.forName(PREFIX + "intercompatibility.ClientCompatibilityManager");
			Class<?> secretPacket = Class.forName(PREFIX + "net.SecretPacket");
			Class<?> voiceChat = Class.forName(PREFIX + "VoicechatClient");
			Class<?> entry = Class.forName(PREFIX + "configbuilder.entry.ConfigEntry");
			Class<?> playerState = Class.forName(PREFIX + "voice.client.ClientPlayerStateManager");
			Class<?> groupState = Class.forName(PREFIX + "voice.client.ClientGroupManager");
			Object config = voiceChat.getField("CLIENT_CONFIG").get(null);
			muted = config.getClass().getField("muted").get(config);
			disabled = config.getClass().getField("disabled").get(config);
			configGet = entry.getMethod("get");
			configSet = entry.getMethod("set", Object.class);
			client = field(manager, "client");
			instance = manager.getMethod("instance");
			join = method(manager, "onJoinWorld");
			authenticate = method(manager, "authenticate", secretPacket);
			connection = voiceClient.getMethod("getConnection");
			closeClient = voiceClient.getMethod("close");
			closeConnection = voiceConnection.getMethod("close");
			timeout = voiceConnection.getMethod("checkTimeout");
			connected = voiceConnection.getMethod("isConnected");
			initialized = voiceConnection.getMethod("isInitialized");
			closeMic = voiceClient.getMethod("closeMicThread");
			getChannels = voiceClient.getMethod("getAudioChannels");
			closeChannel = audioChannel.getMethod("closeAndKill");
			reloadSound = voiceClient.getMethod("reloadSoundManager");
			closeSound = method(voiceClient, "closeSoundManager");
			submitSoundTask = method(voiceClient, "submitSoundManagerTask", Runnable.class);
			getRecorder = voiceClient.getMethod("getRecorder");
			setRecording = voiceClient.getMethod("setRecording", boolean.class);
			compat = compatibility.getField("INSTANCE").get(null);
			worldDisconnected = compatibility.getMethod("emitDisconnectedEvent");
			connectedEvent = compatibility.getMethod("emitVoiceChatConnectedEvent", voiceConnection);
			playerStateManager = manager.getMethod("getPlayerStateManager");
			groupManager = manager.getMethod("getGroupManager");
			group = field(playerState, "group");
			states = field(playerState, "states");
			groups = field(groupState, "groups");
			secret = secretPacket.getMethod("getSecret");
			secretPort = secretPacket.getMethod("getServerPort");
			secretHost = secretPacket.getMethod("getVoiceHost");
			updateState = Class.forName(PREFIX + "net.UpdateStatePacket").getConstructor(boolean.class);
			networkPacket = Class.forName(PREFIX + "voice.common.NetworkMessage").getMethod("getPacket");
			microphonePacket = Class.forName(PREFIX + "voice.common.MicPacket");
		}

		Object manager() throws ReflectiveOperationException {
			return instance.invoke(null);
		}

		boolean isForeground(Object candidate) throws ReflectiveOperationException {
			Object current = client.get(manager());
			return current != null && connection.invoke(current) == candidate;
		}

		boolean live(@Nullable Object socket) throws ReflectiveOperationException {
			return socket instanceof Thread thread && thread.isAlive() && (boolean) connected.invoke(socket);
		}

		boolean sameEndpoint(Object before, Object after) throws ReflectiveOperationException {
			return java.util.Objects.equals(secret.invoke(before), secret.invoke(after))
				&& java.util.Objects.equals(secretPort.invoke(before), secretPort.invoke(after))
				&& java.util.Objects.equals(secretHost.invoke(before), secretHost.invoke(after));
		}

		Preferences preferences() throws ReflectiveOperationException {
			return new Preferences((boolean) configGet.invoke(muted), (boolean) configGet.invoke(disabled));
		}

		Preferences preferencesUnchecked() {
			try {
				return preferences();
			} catch (ReflectiveOperationException e) {
				throw new IllegalStateException(e);
			}
		}

		void restorePreferences(Preferences preferences) throws ReflectiveOperationException {
			// In-memory values only: parking/switching never writes the user's voice settings file.
			configSet.invoke(muted, preferences.muted);
			configSet.invoke(disabled, preferences.disabled);
		}

		PlayerStates playerStates() throws ReflectiveOperationException {
			Object manager = playerStateManager.invoke(null);
			return new PlayerStates(group.get(manager), new HashMap<>((Map<?, ?>) states.get(manager)),
				new HashMap<>((Map<?, ?>) groups.get(groupManager.invoke(null))));
		}

		@SuppressWarnings("unchecked")
		void restorePlayerStates(PlayerStates snapshot) throws ReflectiveOperationException {
			Object manager = playerStateManager.invoke(null);
			group.set(manager, snapshot.group);
			states.set(manager, new HashMap<>(snapshot.players));
			Map<Object, Object> groupMap = (Map<Object, Object>) groups.get(groupManager.invoke(null));
			groupMap.clear();
			groupMap.putAll(snapshot.groups);
		}

		void stopAudio(Object client) throws ReflectiveOperationException {
			closeMic.invoke(client);
			Map<?, ?> channels = (Map<?, ?>) getChannels.invoke(client);
			synchronized (channels) {
				for (Object channel : channels.values()) closeChannel.invoke(channel);
				channels.clear();
			}
			if (getRecorder.invoke(client) != null) setRecording.invoke(client, false);
			submitSoundTask.invoke(client, (Runnable) () -> {
				try {
					closeSound.invoke(client);
				} catch (ReflectiveOperationException | RuntimeException e) {
					report("could not release the parked speaker", e);
				}
			});
		}

		void sendDisabled(ClientPacketListener listener) throws ReflectiveOperationException {
			CustomPacketPayload packet = (CustomPacketPayload) updateState.newInstance(true);
			if (ClientPlayNetworking.canSend(packet.type())) {
				listener.send(ClientPlayNetworking.createServerboundPacket(packet));
			}
		}
	}
}
