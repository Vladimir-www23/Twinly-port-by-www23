package dev.twinly.session;

import dev.twinly.ui.SessionAlerts;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;

final class SessionChat {
	private SessionChat() {}

	static void onChat(ChatComponent component, Component message) {
		if (component != Minecraft.getInstance().gui.hud.getChat()) return;
		Session s = SessionManager.current();
		if (s == null) {
			Session front = SessionManager.active();
			if (front == null) return;
			front.recordChat(message);
			return;
		}
		s.unreadChat++;
		s.lastChat = message;
		s.lastChatAt = System.currentTimeMillis();
		s.recordChat(message);
		SessionAlerts.backgroundChat(s, message);
	}

	/** Matches name as a standalone word, ignoring line starts and sender prefixes. */
	static boolean isMention(String text, String name) {
		String lower = text.toLowerCase(Locale.ROOT);
		String n = name.toLowerCase(Locale.ROOT);
		int from = 0;
		while (true) {
			int i = lower.indexOf(n, from);
			if (i < 0) return false;
			from = i + 1;
			int end = i + n.length();
			if (i > 0 && isNameChar(lower.charAt(i - 1))) continue;
			if (end < lower.length() && isNameChar(lower.charAt(end))) continue;
			if (lower.substring(0, i).isBlank()) continue;
			if (i > 0 && lower.charAt(i - 1) == '<') continue;
			String after = lower.substring(end, Math.min(lower.length(), end + 3)).trim();
			if (!after.isEmpty() && ":>»→⇨|".indexOf(after.charAt(0)) >= 0) continue;
			return true;
		}
	}

	private static boolean isNameChar(char c) {
		return Character.isLetterOrDigit(c) || c == '_';
	}
}
