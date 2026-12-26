package dev.twinly.compat;

import dev.twinly.session.Session;
import dev.twinly.session.SessionManager;
import java.util.Set;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;
import org.jspecify.annotations.Nullable;

/** Emerald observes a process-wide cursor, even on packets with no rotation. */
public final class ArtmaticaCompat implements CompatModule {
	private static final ScopedValue<Connection> SENDER = ScopedValue.newInstance();
	private final ClientPlayConnectionEvents.Disconnect reset;

	public ArtmaticaCompat(ClientPlayConnectionEvents.Disconnect reset) {
		this.reset = reset;
	}

	public static void sending(Connection connection, Runnable send) {
		// Nested sends and exceptions must restore the outer connection.
		ScopedValue.where(SENDER, connection).run(send);
	}

	public static boolean observe() {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null || !mc.isSameThread() || SessionManager.inBackground()) return false;
		Session active = SessionManager.active();
		return active != null && mc.player != null && mc.level != null
			&& mc.player.level() == mc.level && mc.player.connection != null
			&& SENDER.isBound() && active.connection == SENDER.get()
			&& mc.player.connection.getConnection() == active.connection;
	}

	@Override public Set<String> namespaces() { return Set.of(); }

	@Override public void beforeSwitch(@Nullable Session prev, Session target) {
		if (prev != null) onPark(prev);
	}

	@Override public void onPark(Session session) {
		// Only Emerald's own local cleanup. Neither socket is closed and Fabric
		// must not broadcast a disconnect to other mods during a switch.
		Minecraft mc = Minecraft.getInstance();
		if (mc.player != null && mc.player.connection.getConnection() == session.connection) {
			reset.onPlayDisconnect(mc.player.connection, mc);
		}
	}
}
