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

	public static @Nullable LanWorld current() {
		Minecraft mc = Minecraft.getInstance();
		IntegratedServer server = mc.getSingleplayerServer();
		if (!mc.isLocalServer() || server == null || !server.isRunning() || !server.isPublished()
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
		if (isHost(session)) return true; // Always allow returning to the owner, even after Stop sharing.
		return session.lanWorld != null && session.lanWorld.equals(current());
	}
}
