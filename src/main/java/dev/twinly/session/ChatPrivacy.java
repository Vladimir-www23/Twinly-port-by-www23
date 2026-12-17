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
	private static final Pattern RECIPIENT = Pattern.compile(
		"(?i)/(?:[a-z0-9_.-]+:)?(?:msg|m|tell|w|whisper|pm|dm|message|privatemessage) +(?:[a-z0-9_.-]{0,16}|@[aprsen]?)");
	private static final Pattern SECRET = Pattern.compile(
		"(?iu)(?:^|[\\s/:=-])(?:[\\w.-]+:)?(?:[a-z_-]*(?:passw(?:or)?d|password|token|secret|api[-_]?key|auth|login|register|verify|verification|email|otp|captcha)|bearer|пароль|код)(?=$|[\\s=:/])"
		+ "|(?<!\\S)[^\\s@]+@[^\\s@]+\\.[^\\s@]+|(?:https?://|www\\.)\\S*[?&#]"
		+ "|[A-Za-z0-9_+-]{32,}|[.][A-Za-z0-9_-]{16,}[.][A-Za-z0-9_-]{10,}");
	private static final Pattern COMMAND = Pattern.compile("(?<![\\p{L}\\p{N}:/])/+([^\\s/]+)");
	private static final Pattern RUN = Pattern.compile("(?i)(?<!\\S)run\\s+([^\\s/]+)");

	static boolean sensitive(String text) {
		return sensitive(text, true);
	}

	/** Start of the command whose arguments might be echoed, in the client's slashless input. */
	static int credentialStart(String command) {
		if (!sensitive("/" + command, false)) return -1;
		int firstSpace = command.indexOf(' ');
		if (firstSpace < 1 || !dispatcher(root(command.substring(0, firstSpace)))) return 0;
		return Math.max(0, dispatched(command, firstSpace, false));
	}

	/** The server may ask for the entire typed prefix. Allow a whisper's recipient, never its body. */
	static boolean maySuggest(String text) {
		if (text == null || text.length() > 256 || text.chars().anyMatch(Character::isISOControl)) return false;
		if (!text.startsWith("/") || text.indexOf(' ') < 0) return true;
		return !sensitive(text) || RECIPIENT.matcher(text).matches();
	}

	private static boolean sensitive(String text, boolean privateChat) {
		if (text == null || text.isBlank() || text.length() > 8192 || text.indexOf('\0') >= 0) return true;
		if (text.indexOf('§') >= 0) text = ChatFormatting.stripFormatting(text);
		if (text == null || SECRET.matcher(text).find()) return true;
		int nested = -1;
		var matcher = COMMAND.matcher(text);
		while (matcher.find()) {
			String root = root(matcher.group(1));
			if (CREDENTIALS.contains(root) || privateChat && PRIVATE.contains(root)) return true;
			if (nested == -1 && dispatcher(root)) nested = matcher.end();
		}
		return nested >= 0 && dispatched(text, nested, privateChat) >= 0;
	}

	private static boolean dispatcher(String root) {
		return root.equals("execute") || root.equals("return");
	}

	// In an /execute or /return chain the command following "run" has no leading slash.
	private static int dispatched(String text, int from, boolean privateChat) {
		var run = RUN.matcher(text).region(from, text.length());
		while (run.find()) {
			String root = root(run.group(1));
			if (CREDENTIALS.contains(root) || privateChat && PRIVATE.contains(root)) return run.start(1);
		}
		return -1;
	}

	private static String root(String token) {
		return token.substring(token.lastIndexOf(':') + 1).toLowerCase(Locale.ROOT);
	}

	static boolean recallable(String text) {
		return text != null && text.length() <= 256 && !text.contains("\n") && !text.contains("\r")
			&& !sensitive(text) && !text.equals("/");
	}
}
