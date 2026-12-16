package dev.twinly.session;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;

/** A recall entry is not a delivery receipt. Never share sign-in or private-message arguments. */
final class ChatPrivacy {
	private ChatPrivacy() {}

	private static final Set<String> CREDENTIALS = Set.of(
		"l", "log", "login", "logon", "signin", "auth", "authme", "authenticate", "register", "reg", "unregister", "signup", "sign-in", "sign-up", "sign_in", "sign_up",
		"unreg", "changepw", "changepass", "changepassword", "change_password", "cpw", "password", "passwd", "pass",
		"setpass", "setpassword", "resetpass", "resetpassword", "recover", "recovery", "restorepassword",
		"email", "mail", "verification", "verify", "twofactor", "2fa", "tfa", "otp", "totp", "code", "pin", "captcha", "authcode", "recoverycode",
		"token", "apikey", "secret", "link", "discord", "premium", "account", "accounts");
	private static final Set<String> PRIVATE = Set.of(
		"msg", "m", "me", "tell", "r", "reply", "w", "whisper", "pm", "dm", "message", "privatemessage");
	private static final Pattern SECRET = Pattern.compile(
		"(?iu)(?:^|[\\s/:=-])(?:[\\w.-]+:)?(?:[a-z_-]*(?:passw(?:or)?d|password|token|secret|api[-_]?key|auth|login|register|verify|verification|email|otp|captcha)|bearer|пароль|код)(?=$|[\\s=:/])"
		+ "|(?<!\\S)[^\\s@]+@[^\\s@]+\\.[^\\s@]+|(?:https?://|www\\.)\\S*[?&#]"
		+ "|[A-Za-z0-9_+-]{32,}|[.][A-Za-z0-9_-]{16,}[.][A-Za-z0-9_-]{10,}");
	private static final Pattern COMMAND = Pattern.compile("(?<![\\p{L}\\p{N}:/])/+([^\\s/]+)");

	static boolean sensitive(String text) {
		return sensitive(text, true);
	}

	static boolean credentials(String text) {
		return sensitive(text, false);
	}

	private static boolean sensitive(String text, boolean privateChat) {
		if (text == null || text.isBlank() || text.length() > 8192 || text.indexOf('\0') >= 0) return true;
		if (text.indexOf('§') >= 0) text = ChatFormatting.stripFormatting(text);
		if (text == null || SECRET.matcher(text).find()) return true;
		var matcher = COMMAND.matcher(text);
		while (matcher.find()) {
			String command = matcher.group(1).toLowerCase(Locale.ROOT);
			String root = command.substring(command.lastIndexOf(':') + 1);
			if (CREDENTIALS.contains(root) || privateChat && PRIVATE.contains(root)) return true;
		}
		return false;
	}

	static boolean recallable(String text) {
		return text != null && text.length() <= 256 && !text.contains("\n") && !text.contains("\r")
			&& !sensitive(text) && !text.equals("/");
	}
}
