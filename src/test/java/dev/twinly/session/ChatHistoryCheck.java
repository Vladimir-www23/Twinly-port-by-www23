package dev.twinly.session;

import dev.twinly.TwinlyConfig;
import dev.twinly.ui.Notifications;
import net.minecraft.network.chat.Component;

/** Synthetic messages, no game, player files or account credentials. */
final class ChatHistoryCheck {
	private static void check(boolean ok, String message) {
		if (!ok) throw new AssertionError(message);
	}

	static void checkMentions(Session a, Session sameNameElsewhere) {
		var c = TwinlyConfig.get();
		boolean global = c.notifications, mentions = c.notifyMentions;
		try {
			for (boolean enabled : new boolean[]{false, true}) for (boolean perEvent : new boolean[]{false, true}) {
				c.notifications = enabled;
				c.notifyMentions = perEvent;
				boolean mark = SessionChat.shouldMarkMention(false, "@Test3", a.name());
				check(mark == (enabled && perEvent) && mark == Notifications.Event.MENTION.enabled(), "chat and toast gates disagree");
				check(!SessionChat.shouldMarkMention(true, "@Test3", a.name()), "own outgoing line marked");
				a.recordChat(Component.literal("@Test3"), mark, 3);
				check(a.unreadChat == (mark ? 1 : 0) && a.hasChat(), "disabled indicator or missing ordinary chat");
				a.clearMentions();
				check(a.hasChat() && a.unreadChat == 0 && a.nextMention() == null, "disable must clear only indicators");
				a.clearChat();
			}
		} finally {
			c.notifications = global;
			c.notifyMentions = mentions;
		}
		for (String text : new String[]{"<Other> Test3", "Test3!", "@test3: hi", "[01:02] <A> @TEST3, привет!", "<Test3> @Test3"}) {
			check(MentionMatcher.matches(text, a.name()), "missing mention: " + text);
		}
		for (String text : new String[]{"", "hello", "<Test3> other", "[01:02] Test3: hi", "test31", "aTest3", "@test3_", "ЯTest3"}) {
			check(!MentionMatcher.matches(text, a.name()), "false positive: " + text);
		}
		for (String text : new String[]{"@test3, Test3", "other", "hi Test3"}) {
			a.recordChat(Component.literal(text), MentionMatcher.matches(text, a.name()), 3);
		}
		check(a.unreadChat == 2 && sameNameElsewhere.unreadChat == 0, "session isolation / repeated name");
		var first = a.nextMention();
		var view = a.chatLog();
		check(first == view.getFirst() && a.nextMention() == first, "opening must not read");
		a.viewedMention(view.getLast());
		check(a.unreadChat == 2, "out of order");
		a.viewedMention(first);
		a.viewedMention(first);
		check(a.unreadChat == 1 && a.nextMention() == view.getLast(), "consume once in FIFO order");
		a.recordChat(Component.literal("more"), false, 3);
		check(a.unreadChat == 1 && view.getFirst() == first, "stable snapshot");
		a.recordChat(Component.literal("@test3"), true, 1);
		check(a.unreadChat == 1 && a.nextMention() == a.chatLog().getLast(), "expire unread with eviction");
		a.clearChat();
		check(!a.hasChat() && a.nextMention() == null && a.unreadChat == 0, "clear");
		System.out.println("Mention navigation OK: names, counts, isolation, order, reading, eviction, clearing");
	}
}
