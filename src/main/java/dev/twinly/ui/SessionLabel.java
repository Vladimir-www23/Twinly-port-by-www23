package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.session.LanWorld;
import dev.twinly.session.Session;

/** Only for local display. Never resolve the hostname or derive it from the active connection. */
final class SessionLabel {
	private SessionLabel() {}

	static int color() {
		return Theme.destination;
	}

	static boolean hasDuplicates(java.util.List<Session> all) {
		int shown = 0;
		for (Session session : all) {
			if (session.closed) continue;
			if (duplicate(session, all)) return true;
			if (++shown == HudLayout.LIMIT) break;
		}
		return false;
	}

	static boolean duplicate(Session session, java.util.List<Session> all) {
		if (session.closed) return false;
		for (Session other : all) {
			if (other == session || other.closed) continue;
			if (session.account.id.equals(other.account.id) || session.account.uuid.equals(other.account.uuid)
					|| session.name().equalsIgnoreCase(other.name())) return true;
		}
		return false;
	}

	static String destination(Session s) {
		// Only an integrated host or its own Twinly LAN ticket; private IPs alone are not evidence.
		return LanWorld.external(s) ? address(s.serverAddress()) : L10n.t("twinly.sessions.solo_world");
	}

	static String address(String raw) {
		String s = raw.strip();
		// Keep the IPv6 brackets when a non-default port follows. A bare ':' may be part of the host.
		if (s.endsWith(":25565") && (s.indexOf(':') == s.lastIndexOf(':') || s.endsWith("]:25565"))) {
			s = s.substring(0, s.length() - 6);
		}
		if (s.startsWith("[") && s.endsWith("]")) return s.substring(1, s.length() - 1);
		return s;
	}

	/** Keep explicit ports legible when two accounts use different ports on the same long host. */
	static String fit(String address, float width) {
		int port = address.lastIndexOf(':');
		if (port > 0 && (address.indexOf(':') == port || address.charAt(port - 1) == ']')
				&& Gfx.width(address, Gfx.S, 7) > width) {
			int split = address.charAt(port - 1) == ']' ? port - 1 : port;
			String suffix = address.substring(split);
			float left = width - Gfx.width(suffix, Gfx.S, 7);
			if (left >= 16) return Gfx.ellipsize(address.substring(0, split), Gfx.S, 7, left) + suffix;
		}
		return Gfx.ellipsize(address, Gfx.S, 7, width);
	}
}
