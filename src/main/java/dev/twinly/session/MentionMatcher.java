package dev.twinly.session;

import java.util.Locale;

/** Fall back to an exact account name in the visible text, never a substring or a sender tag. */
final class MentionMatcher {
	private MentionMatcher() {}

	static boolean matches(String text, String name) {
		if (name.isBlank() || text.isEmpty()) return false;
		String lower = text.toLowerCase(Locale.ROOT);
		String n = name.toLowerCase(Locale.ROOT);
		for (int from = 0; from < lower.length();) {
			int i = lower.indexOf(n, from);
			if (i < 0) return false;
			from = i + n.length();
			if (i > 0 && isNameChar(lower.codePointBefore(i))) continue;
			if (from < lower.length() && isNameChar(lower.codePointAt(from))) continue;
			if (i > 0 && lower.charAt(i - 1) == '@') return true;
			if (i > 0 && lower.charAt(i - 1) == '<') continue;
			int next = from;
			while (next < lower.length() && Character.isWhitespace(lower.charAt(next))) next++;
			if (next < lower.length() && ":>»→⇨|".indexOf(lower.charAt(next)) >= 0) continue;
			return true;
		}
		return false;
	}

	private static boolean isNameChar(int c) {
		return Character.isLetterOrDigit(c) || c == '_';
	}
}
