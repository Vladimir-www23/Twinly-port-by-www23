package dev.twinly.session;

import dev.twinly.diagnostics.SwitchDiagnostics;
import dev.twinly.diagnostics.SwitchDiagnostics.Kind;
import dev.twinly.ui.Hud;
import net.minecraft.network.Connection;
import org.jspecify.annotations.Nullable;

/** Client-thread adapter. Only primitive counters and local ordinals cross into the recorder. */
public final class SessionDiagnostics {
	private SessionDiagnostics() {}

	public static int owner(@Nullable Session session) {
		if (session == null) return 0;
		return session == SessionManager.active() ? session.id : -session.id;
	}

	/** Snapshot queue depth before the world change or cleanup can discard it. */
	static void transition(Kind kind, Session s) {
		if (!SwitchDiagnostics.enabled()) return;
		int owner = owner(s);
		SwitchDiagnostics.trigger(kind, owner);
		SwitchDiagnostics.mark(Kind.CHUNK_QUEUE, s.deferredChunks(), owner);
	}

	public static void sample() {
		if (!SwitchDiagnostics.sampleDue(SessionManager.backgroundNanos())) return;
		PackReload.sampleDiagnostics();
		SwitchDiagnostics.mark(Kind.HUD_STATE, Hud.lastRenderState());
		SwitchDiagnostics.mark(Kind.HUD_CALLS, Hud.renderCalls());
		Session active = SessionManager.active();
		int count = 0;
		if (active != null && !active.closed) {
			measure(active);
			count++;
		}
		for (Session s : SessionManager.sessions()) {
			if (s == active || s.closed) continue;
			if (++count <= SwitchDiagnostics.MAX_SESSIONS) measure(s);
		}
		SwitchDiagnostics.mark(Kind.LIVE_SESSIONS, count);
	}

	private static void measure(Session s) {
		Connection connection = s.connection;
		int flags = connection != null && connection.isConnected() ? 1 : 0;
		if (s.reconfiguring) flags |= 2;
		if (LanWorld.isHost(s)) flags |= 4;
		if (s.level() != null) flags |= 8;
		if (!s.packs.isEmpty()) flags |= 16;
		if (s.searchDirty) flags |= 32;
		long rx = -1, tx = -1;
		if (connection instanceof NetworkTraffic traffic) {
			rx = traffic.twinly$receivedBytes();
			tx = traffic.twinly$sentBytes();
		}
		// Do not sample loadMetrics(): it can walk the deferred queue and loaded chunks.
		SwitchDiagnostics.session(owner(s), flags, s.packetsPerSecond(), Math.round(s.tickMicros() * 1000.0),
			s.deferredChunks(), rx, tx);
		s.latency.sample(owner(s), connection != null && connection.isConnected()
			&& !connection.isMemoryConnection() && !s.reconfiguring && s.listener() != null);
	}
}
