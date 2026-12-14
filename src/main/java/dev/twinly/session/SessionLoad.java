package dev.twinly.session;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.Arrays;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.Connection;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.jspecify.annotations.Nullable;

/** Account-attributed work on the client's render thread and Minecraft TCP traffic. */
public final class SessionLoad {
	private static final long SECOND = 1_000_000_000L;
	private static final int PROCESSORS = Runtime.getRuntime().availableProcessors();
	private static final ThreadMXBean THREAD = ManagementFactory.getThreadMXBean();
	private static final boolean CPU_CLOCK = enableCpuClock();
	private static final com.sun.management.@Nullable ThreadMXBean ALLOCATIONS = enableAllocationCounter();
	private static final ThreadLocal<Scopes> SCOPES = ThreadLocal.withInitial(Scopes::new);

	public record Sample(double cpuPercent, long chunkBytes, long allocatedBytesPerSecond,
			long receivedBytesPerSecond, long sentBytesPerSecond, long bufferedBlockBytes) {}

	private long since = System.nanoTime();
	private long cpuNanos;
	private long allocatedBytes;
	private double cpuPercent = -1;
	private long allocatedRate = -1;
	private long receivedRate = -1;
	private long sentRate = -1;
	private @Nullable Connection connection;
	private long receivedBytes;
	private long sentBytes;
	private long chunkSampleAt;
	private long chunkBytes;
	private long bufferedBlockBytes;
	private boolean sampledActive;
	private boolean sampledEmpty;

	static final class Scopes {
		private @Nullable Session[] sessions = new Session[8];
		private int depth;
		private long lastCpu;
		private long lastAllocated;

		private @Nullable Session current() {
			return depth == 0 ? null : sessions[depth - 1];
		}

		private void transfer(@Nullable Session previous, @Nullable Session next) {
			if (previous == next) return;
			long cpu = CPU_CLOCK ? THREAD.getCurrentThreadCpuTime() : -1;
			long allocated = ALLOCATIONS == null ? -1 : ALLOCATIONS.getCurrentThreadAllocatedBytes();
			if (previous != null) {
				SessionLoad load = previous.load;
				if (cpu >= lastCpu && lastCpu >= 0) load.cpuNanos += cpu - lastCpu;
				if (allocated >= lastAllocated && lastAllocated >= 0) load.allocatedBytes += allocated - lastAllocated;
				load.roll(previous.connection, System.nanoTime());
			}
			lastCpu = cpu;
			lastAllocated = allocated;
		}
	}

	/** Begin a measured client operation; nested accounts receive only their exclusive work. */
	public static void begin(@Nullable Session session) {
		Scopes scopes = SCOPES.get();
		scopes.transfer(scopes.current(), session);
		if (scopes.depth == scopes.sessions.length) {
			scopes.sessions = Arrays.copyOf(scopes.sessions, scopes.sessions.length * 2);
		}
		scopes.sessions[scopes.depth++] = session;
	}

	public static void end() {
		Scopes scopes = SCOPES.get();
		if (scopes.depth == 0) return;
		Session previous = scopes.sessions[--scopes.depth];
		scopes.sessions[scopes.depth] = null;
		scopes.transfer(previous, scopes.current());
	}

	void releaseConnection() {
		connection = null;
	}

	private void roll(@Nullable Connection current, long now) {
		long elapsed = now - since;
		if (elapsed < SECOND) return;
		double seconds = elapsed / (double) SECOND;
		cpuPercent = CPU_CLOCK ? Math.min(100, 100.0 * cpuNanos / elapsed / PROCESSORS) : -1;
		allocatedRate = ALLOCATIONS == null ? -1 : Math.round(allocatedBytes / seconds);
		cpuNanos = allocatedBytes = 0;
		since = now;
		long received = -1, sent = -1;
		if (current instanceof NetworkTraffic traffic) {
			received = traffic.twinly$receivedBytes();
			sent = traffic.twinly$sentBytes();
		}
		receivedRate = current == connection && receivedBytes >= 0 && received >= receivedBytes
			? Math.round((received - receivedBytes) / seconds) : -1;
		sentRate = current == connection && sentBytes >= 0 && sent >= sentBytes
			? Math.round((sent - sentBytes) / seconds) : -1;
		connection = current;
		receivedBytes = received;
		sentBytes = sent;
	}

	Sample sample(Session session) {
		long now = System.nanoTime();
		// Counting buffered data walks the queue. Reuse the same sample for accounts, details,
		// tooltip and HUD, refreshing early on switch or when a queue fills/empties.
		boolean active = session.isActive();
		boolean empty = session.deferredChunks() == 0;
		if (now - chunkSampleAt >= 2 * SECOND || chunkSampleAt == 0 || sampledActive != active || sampledEmpty != empty) {
			sampledActive = active;
			sampledEmpty = empty;
			bufferedBlockBytes = empty ? 0 : session.bufferedBlockBytes();
			chunkBytes = estimateChunkData(session, bufferedBlockBytes);
			chunkSampleAt = now;
		}
		return new Sample(cpuPercent, chunkBytes, allocatedRate, receivedRate, sentRate, bufferedBlockBytes);
	}

	/** Buffered block bytes plus an estimate for the loaded world's packed chunk sections. */
	private static long estimateChunkData(Session session, long bytes) {
		ClientLevel level = session.level();
		LocalPlayer player = session.player();
		if (level == null || player == null) return bytes;
		ClientChunkCache chunks = level.getChunkSource();
		ChunkPos center = player.chunkPosition();
		long packed = 0;
		int samples = 0;
		for (int dz = -2; dz <= 2; dz += 2) {
			for (int dx = -2; dx <= 2; dx += 2) {
				LevelChunk chunk = chunks.getChunk(center.x() + dx, center.z() + dz, ChunkStatus.FULL, false);
				if (chunk == null) continue;
				for (LevelChunkSection section : chunk.getSections()) packed += section.getSerializedSize();
				samples++;
			}
		}
		return samples == 0 ? bytes : bytes + packed * chunks.getLoadedChunksCount() / samples;
	}

	private static boolean enableCpuClock() {
		try {
			if (!THREAD.isCurrentThreadCpuTimeSupported()) return false;
			if (!THREAD.isThreadCpuTimeEnabled()) THREAD.setThreadCpuTimeEnabled(true);
			return THREAD.isThreadCpuTimeEnabled();
		} catch (RuntimeException exception) {
			return false;
		}
	}

	private static com.sun.management.@Nullable ThreadMXBean enableAllocationCounter() {
		try {
			if (!(THREAD instanceof com.sun.management.ThreadMXBean bean) || !bean.isThreadAllocatedMemorySupported()) return null;
			if (!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
			return bean.isThreadAllocatedMemoryEnabled() ? bean : null;
		} catch (RuntimeException exception) {
			return null;
		}
	}
}
