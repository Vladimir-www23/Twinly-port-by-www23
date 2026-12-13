package dev.twinly.session;

import com.google.common.net.InetAddresses;
import java.util.Locale;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

/** Logical Minecraft server, using the hostname and port the player selected. */
public record SessionEndpoint(String host, int port) {
	public static SessionEndpoint of(String address) {
		String stripped = address.strip();
		return ServerAddress.isValidAddress(stripped)
			? of(ServerAddress.parseString(stripped)) : new SessionEndpoint(stripped.toLowerCase(Locale.ROOT), -1);
	}

	public static SessionEndpoint of(ServerAddress address) {
		String host = address.getHost().toLowerCase(Locale.ROOT);
		if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
		if (InetAddresses.isInetAddress(host)) host = InetAddresses.toAddrString(InetAddresses.forString(host));
		return new SessionEndpoint(host, address.getPort());
	}
}
