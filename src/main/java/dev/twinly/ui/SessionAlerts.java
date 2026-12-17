package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.TwinlyConfig;
import dev.twinly.session.Session;
import dev.twinly.session.SessionManager;
import net.minecraft.network.chat.Component;

public final class SessionAlerts {
	private SessionAlerts() {}

	public static void joined(Session s) {
		Notifications.event(Notifications.Event.JOIN, L10n.t("twinly.alert.joined", s.name()), SessionLabel.destination(s), "join");
	}

	public static void reconfigured(Session s) {
		if (TwinlyConfig.get().notifications && TwinlyConfig.get().notifySubserver) {
			Notifications.push(Notifications.Kind.INFO, L10n.t("twinly.alert.server_reconfigured", s.name()), SessionLabel.destination(s));
		}
	}

	public static void disconnected(Session s, Component reason) {
		Notifications.event(Notifications.Event.LEAVE, L10n.t("twinly.alert.disconnected", s.name()), flat(reason), null);
	}

	public static void connectFailed(Session s, String reason) {
		Notifications.event(Notifications.Event.LEAVE, L10n.t("twinly.alert.connect_failed", s.name()), reason.replace('\n', ' '), null);
	}

	public static void crashed(Session s) {
		Notifications.push(Notifications.Kind.DANGER, L10n.t("twinly.alert.crashed", s.name()), L10n.t("twinly.alert.crashed_sub"));
	}

	public static void died(Session s) {
		String what = L10n.t("twinly.alert.died_manual");
		Notifications.event(Notifications.Event.DEATH, L10n.t("twinly.alert.died", s.name()), what, null);
	}

	public static void backgroundChat(Session s, Component message) {
		String text = message.getString();
		if (SessionManager.isMention(text, s.name())) {
			Notifications.event(Notifications.Event.MENTION, L10n.t("twinly.alert.mention", s.name()), text, null);
		}
	}

	private static String flat(Component c) {
		return c.getString().replace('\n', ' ');
	}
}
