package dev.twinly;

import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

public final class L10n {
	private L10n() {}

	public static String t(String key) {
		return I18n.get(key);
	}

	public static String t(String key, Object... args) {
		return I18n.get(key, args);
	}

	public static Component c(String key) {
		return Component.translatable(key);
	}

	public static Component c(String key, Object... args) {
		return Component.translatable(key, args);
	}

	public static String accounts(int n) {
		if ("slavic".equals(I18n.get("twinly.meta.plural"))) {
			int m10 = n % 10;
			int m100 = n % 100;
			if (m10 == 1 && m100 != 11) return I18n.get("twinly.count.accounts.one", n);
			if (m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14)) return I18n.get("twinly.count.accounts.few", n);
			return I18n.get("twinly.count.accounts.many", n);
		}
		return I18n.get(n == 1 ? "twinly.count.accounts.one" : "twinly.count.accounts.many", n);
	}
}
