package dev.twinly.session;

import dev.twinly.L10n;
import dev.twinly.account.Account;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.MinecraftServer.MultiplayerScope;
import org.jspecify.annotations.Nullable;

/** A ticket for one already published integrated world, never a saved or editable address.
 * A new host session invalidates the ticket even if Minecraft reuses the same port. */
public record LanWorld(int hostId, int port) {
	public static boolean isHost(Session session) {
		return !session.managed && session.connection != null && session.connection.isMemoryConnection();
	}

	static @Nullable Session host() {
		for (Session session : SessionManager.sessions()) {
			if (!session.closed && isHost(session) && session.connection.isConnected()) return session;
		}
		return null;
	}

	/** Process-level ownership, not the answer scoped to whichever session is being ticked. */
	public static boolean hosting() {
		return Minecraft.getInstance().singleplayerServer != null;
	}

	public static boolean external(Session session) {
		return session.lanWorld == null && !isHost(session);
	}

	/** Do not let a server session access the private integrated server via client APIs. */
	public static boolean remoteContext(Minecraft mc) {
		if (mc.singleplayerServer == null || !mc.isSameThread()) return false;
		Session s = SessionManager.current();
		if (s == null) s = SessionManager.active();
		return s != null && external(s);
	}

	public static @Nullable LanWorld current() {
		IntegratedServer server = Minecraft.getInstance().singleplayerServer;
		if (server == null || !server.isRunning() || !server.isPublished()
				|| server.getMultiplayerScope() != MultiplayerScope.LAN) return null;
		int port = server.getPort();
		Session host = host();
		return host == null || port <= 0 || port > 65535 ? null : new LanWorld(host.id, port);
	}

	public ServerData server() {
		return new ServerData(L10n.t("twinly.sessions.singleplayer"), "127.0.0.1:" + port, ServerData.Type.LAN);
	}

	public boolean accepts(Account account) {
		return equals(current()) && acceptsIdentity(account.name, account.uuid);
	}

	boolean acceptsIdentity(String name, UUID id) {
		Session owner = host();
		return owner != null && owner.id == hostId && !owner.name().equalsIgnoreCase(name)
			&& !owner.user.getProfileId().equals(id);
	}

	static boolean canSwitchTo(Session session) {
		if (!hosting()) return external(session);
		Session owner = host();
		if (owner == null) return false;
		if (session == owner) return true; // Allow returning after Stop sharing.
		// A private world and a different server coexist without opening the private world to LAN.
		return external(session) || (session.lanWorld != null && session.lanWorld.equals(current()));
	}
}
