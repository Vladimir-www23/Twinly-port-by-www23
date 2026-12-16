package dev.twinly.session;

import dev.twinly.ui.SessionAlerts;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.ping.ServerboundPingRequestPacket;
import net.minecraft.util.Util;

final class BackgroundWatch {
	private static final long PING_INTERVAL_MS = 2000;

	private BackgroundWatch() {}

	static void tickPings() {
		long now = Util.getMillis();
		for (Session s : SessionManager.sessions()) {
			if (s.closed || s.reconfiguring || now - s.lastPingSent < PING_INTERVAL_MS) continue;
			Connection c = s.connection;
			if (c == null || !c.isConnected() || c.isMemoryConnection()
					|| !(c.getPacketListener() instanceof ClientPacketListener)) continue;
			s.lastPingSent = now;
			s.latency.sent(now, System.nanoTime(), SessionDiagnostics.owner(s));
			c.send(new ServerboundPingRequestPacket(now));
		}
	}

	static void watchDeath(Session s, LocalPlayer player) {
		boolean dead = player.isDeadOrDying();
		if (dead && !s.wasDead) {
			SessionAlerts.died(s);
		}
		s.wasDead = dead;
	}

	static void onDeathScreen(Session s) {
		if (!s.wasDead) {
			s.wasDead = true;
			SessionAlerts.died(s);
		}
	}
}
