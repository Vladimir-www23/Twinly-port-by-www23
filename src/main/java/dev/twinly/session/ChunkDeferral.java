package dev.twinly.session;

import dev.twinly.compat.JourneyCache;
import dev.twinly.diagnostics.SwitchDiagnostics;
import dev.twinly.diagnostics.SwitchDiagnostics.Kind;
import dev.twinly.TwinlyClient;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundChunksBiomesPacket;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.world.level.ChunkPos;
import org.jspecify.annotations.Nullable;

/**
 * "Network only" mode for background sessions: chunk data is not parsed, lit or stored in
 * the background world. The packets are kept per chunk (a newer full chunk replaces
 * everything before it) and replayed in order when the player switches to the session.
 */
public final class ChunkDeferral {
	/** More updates than this for one chunk: apply them right away instead of keeping them. */
	private static final int MAX_PER_CHUNK = 1024;

	/** Kept packets are being applied: let them through to vanilla. */
	private static boolean applying;

	private final Long2ObjectLinkedOpenHashMap<ArrayDeque<Packet<ClientGamePacketListener>>> chunks = new Long2ObjectLinkedOpenHashMap<>();

	boolean hasPending(ChunkPos center) {
		return chunks.containsKey(center.pack());
	}

	public int size() {
		return chunks.size();
	}

	long bufferedBlockBytes() {
		long bytes = 0;
		for (var packets : chunks.values()) {
			if (packets.getFirst() instanceof ClientboundLevelChunkWithLightPacket chunk) {
				bytes += chunk.chunkData().getReadBuffer().readableBytes();
			}
		}
		return bytes;
	}

	void clear() {
		chunks.clear();
	}

	/** A disconnected hub row never replays again: don't retain the peak size of its hash table. */
	void release() {
		chunks.clear();
		chunks.trim(0);
	}

	/** Restore the visible surroundings first after a switch. */
	void prioritize(ChunkPos center) {
		for (int dz = -1; dz <= 1; dz++) {
			for (int dx = -1; dx <= 1; dx++) {
				chunks.getAndMoveToFirst(ChunkPos.pack(center.x() + dx, center.z() + dz));
			}
		}
		chunks.getAndMoveToFirst(center.pack());
		SwitchDiagnostics.mark(Kind.CHUNK_PRIORITY, chunks.size());
	}

	public static void replayFrame(Minecraft mc) {
		Session session = SessionManager.active();
		ClientPacketListener listener = mc.getConnection();
		if (session == null || session.closed || listener == null || session.deferred.chunks.isEmpty()) return;
		long replayStart = SwitchDiagnostics.startTimer();
		SessionLoad.begin(session);
		try {
			session.deferred.drain(listener);
		} finally {
			SessionLoad.end();
			SwitchDiagnostics.finishTimer(Kind.CHUNK_REPLAY, replayStart);
		}
	}

	private void drain(ClientPacketListener listener) {
		if (chunks.isEmpty()) return;
		long until = System.nanoTime() + 2_000_000L;
		boolean was = applying;
		applying = true;
		try {
			for (int i = 0; i < 16 && !chunks.isEmpty(); i++) {
				long key = chunks.firstLongKey();
				var queue = chunks.get(key);
				var packet = queue.removeFirst();
				if (queue.isEmpty()) chunks.remove(key);
				handle(packet, listener);
				if (System.nanoTime() >= until) break;
			}
		} finally {
			applying = was;
		}
	}

	private static void apply(Collection<? extends Packet<ClientGamePacketListener>> list, ClientPacketListener listener) {
		boolean was = applying;
		applying = true;
		try {
			for (Packet<ClientGamePacketListener> p : list) {
				handle(p, listener);
			}
		} finally {
			applying = was;
		}
	}

	private static void handle(Packet<ClientGamePacketListener> packet, ClientPacketListener listener) {
		try {
			packet.handle(listener);
		} catch (RuntimeException | LinkageError error) {
			TwinlyClient.LOGGER.warn("Failed to replay deferred {}", packet.type(), error);
		}
	}

	/** The session whose play packet is being handled on the client thread, or null. */
	private static @Nullable Session target() {
		if (applying) return null;
		Minecraft mc = Minecraft.getInstance();
		if (!mc.isSameThread()) return null;
		Session background = SessionManager.current();
		return background != null ? background : SessionManager.active();
	}

	private static boolean loaded(int x, int z) {
		ClientLevel level = Minecraft.getInstance().level;
		return level != null && level.getChunkSource().hasChunk(x, z);
	}

	// called from ClientPacketListenerMixin

	public static boolean onChunk(ClientboundLevelChunkWithLightPacket p) {
		Session s = target();
		if (s == null) return false;
		long key = ChunkPos.pack(p.x(), p.z());
		if (!SessionManager.inBackground()) {
			s.deferred.chunks.remove(key);
			SwitchDiagnostics.mark(Kind.CHUNK_FOREGROUND, 0, s.id);
			return false;
		}
		var list = new ArrayDeque<Packet<ClientGamePacketListener>>(2);
		list.add(p);
		s.deferred.chunks.putAndMoveToLast(key, list);
		SwitchDiagnostics.mark(Kind.CHUNK_DEFERRED, s.deferred.chunks.size(), -s.id);
		return true;
	}

	public static boolean onForget(ClientboundForgetLevelChunkPacket p) {
		Session s = target();
		if (s == null) return false;
		ChunkPos pos = p.pos();
		if (!SessionManager.inBackground()) {
			s.deferred.chunks.remove(pos.pack());
			return false;
		}
		if (loaded(pos.x(), pos.z())) {
			// The world still holds an old copy of this chunk: unload it when replaying.
			var list = new ArrayDeque<Packet<ClientGamePacketListener>>(1);
			list.add(p);
			s.deferred.chunks.putAndMoveToLast(pos.pack(), list);
		} else {
			s.deferred.chunks.remove(pos.pack());
		}
		return true;
	}

	/** Block, block entity and light updates. */
	public static boolean onUpdate(Packet<ClientGamePacketListener> p, int chunkX, int chunkZ) {
		Session s = target();
		if (s == null) return false;
		long key = ChunkPos.pack(chunkX, chunkZ);
		var list = s.deferred.chunks.get(key);
		if (list == null) {
			if (!SessionManager.inBackground()) return false;
			if (!loaded(chunkX, chunkZ)) return true; // no such chunk on our side: nothing to update
			list = new ArrayDeque<>();
			s.deferred.chunks.put(key, list);
		}
		if (list.size() >= MAX_PER_CHUNK) {
			ClientPacketListener listener = Minecraft.getInstance().getConnection();
			s.deferred.chunks.remove(key);
			if (listener != null) apply(list, listener);
			return false;
		}
		list.add(p);
		return true;
	}

	public static boolean onBiomes(ClientboundChunksBiomesPacket p) {
		Session s = target();
		if (s == null || (!SessionManager.inBackground() && s.deferred.chunks.isEmpty())) return false;
		ClientPacketListener listener = Minecraft.getInstance().getConnection();
		for (ClientboundChunksBiomesPacket.ChunkBiomeData data : p.chunkBiomeData()) {
			ClientboundChunksBiomesPacket one = new ClientboundChunksBiomesPacket(List.of(data));
			if (!onUpdate(one, data.pos().x(), data.pos().z()) && listener != null) apply(List.of(one), listener);
		}
		return true;
	}

	/** New world (login, respawn, reconfiguration): what was kept belongs to the old one. */
	public static void onNewWorld() {
		Session s = target();
		if (s != null) {
			JourneyCache.forget(s.id);
			s.deferred.clear();
		}
	}
}
