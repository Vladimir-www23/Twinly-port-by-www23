package dev.twinly.session;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import net.minecraft.ChatFormatting;
import org.jspecify.annotations.Nullable;

/**
 * A server can echo a rejected command argument without its slash or command name.
 * Match on the sending connection only. No command text, argument or plain hash is retained.
 * Each short burst gets an independent random key; it is erased on expiry, leave or reconfiguration.
 */
final class ChatEchoGuard {
	private static final long WINDOW = TimeUnit.SECONDS.toNanos(12);
	private static final int MAX_ARGUMENTS = 16;
	private static final int MAX_WINDOWS = 2048;
	private static final int MAX_DIGESTS = 64;
	private static final SecureRandom RANDOM = new SecureRandom();
	private enum Kind { EXACT, LOCAL, SHORT_LOCAL, DOMAIN_TAIL }
	private record Trial(long until, Kind kind, int bytes, long factor, int hint, byte[] fingerprint) {}

	private final ArrayDeque<Trial> trials = new ArrayDeque<>();
	private byte @Nullable [] salt;
	private long overflowUntil;
	private long base;
	private long mask;

	boolean observe(String command, long now) {
		int start = ChatPrivacy.credentialStart(command);
		if (start < 0) return false;
		expire(now);
		// Guard the credential arguments only, not common words such as "as" and "run".
		String[] parts = command.substring(start).strip().split("\\s+", MAX_ARGUMENTS + 2);
		if (parts.length < 2) return false;
		if (salt == null) {
			salt = new byte[32];
			RANDOM.nextBytes(salt);
			base = RANDOM.nextLong() | 1L;
			mask = RANDOM.nextLong();
		}
		var digest = sha256();
		for (int i = 1; i < parts.length; i++) {
			String argument = parts[i];
			if (!watch(argument, Kind.EXACT, digest, now)) break;
			// /say can expand @e, @a etc. inside an address into one or more player names.
			// Guard both fragments as a pair, not every occurrence of a common short name.
			int at = argument.indexOf('@');
			if (at < 1 || argument.indexOf('.', at + 2) < 0 || at != argument.lastIndexOf('@')) continue;
			String local = argument.substring(0, at).toLowerCase(Locale.ROOT);
			Kind kind = local.codePointCount(0, local.length()) >= 6 ? Kind.LOCAL : Kind.SHORT_LOCAL;
			if (!watch(local, kind, digest, now)
				|| !watch(argument.substring(at + 2).toLowerCase(Locale.ROOT), Kind.DOMAIN_TAIL, digest, now)) break;
		}
		return true;
	}

	private boolean watch(String value, Kind kind, MessageDigest digest, long now) {
		if (trials.size() >= MAX_ARGUMENTS) {
			// Never evict a still-live match just because a server prompted again.
			overflowUntil = now + WINDOW;
			return false;
		}
		byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
		long hash = 0, factor = 1;
		for (byte b : bytes) {
			hash = hash * base + b;
			factor *= base;
		}
		digest.update(salt);
		trials.addLast(new Trial(now + WINDOW, kind, bytes.length, factor, hint(hash), digest.digest(bytes)));
		Arrays.fill(bytes, (byte) 0);
		return true;
	}

	boolean matches(String visible, long now) {
		if (salt == null || expire(now)) return false;
		if (overflowUntil != 0 || visible.length() > 8192) return true;
		String stripped = ChatFormatting.stripFormatting(visible);
		if (stripped == null || stripped.contains("<--[")) return true;
		byte[] original = stripped.getBytes(StandardCharsets.UTF_8), folded = null;
		try {
			int work = 0, digests = 0, localEnd = -1;
			MessageDigest digest = null;
			for (var trial : trials) {
				Kind kind = trial.kind();
				if (kind == Kind.DOMAIN_TAIL && localEnd < 0) continue;
				if (kind != Kind.DOMAIN_TAIL) localEnd = -1;
				if (kind != Kind.EXACT && folded == null) folded = stripped.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);
				byte[] bytes = kind == Kind.EXACT ? original : folded;
				int size = trial.bytes();
				if (size > bytes.length) continue;
				long hash = 0;
				for (int j = 0; j < size; j++) hash = hash * base + bytes[j];
				for (int start = 0; start + size <= bytes.length; start++) {
					if (++work > MAX_WINDOWS) return true;
					if (start > 0) hash = hash * base + bytes[start + size - 1] - trial.factor() * bytes[start - 1];
					if (hint(hash) != trial.hint()) continue;
					// Ignore UTF-8 continuation bytes. A short PIN must be a token, not part of a name.
					if ((bytes[start] & 0xc0) == 0x80) continue;
					if (kind == Kind.DOMAIN_TAIL && start < localEnd) continue;
					boolean token = !word(bytes, start - 1) && !word(bytes, start + size);
					if (kind == Kind.EXACT && size < 4 && !token) continue;
					if (++digests > MAX_DIGESTS) return true;
					if (digest == null) digest = sha256();
					digest.update(salt);
					digest.update(bytes, start, size);
					if (!MessageDigest.isEqual(digest.digest(), trial.fingerprint())) continue;
					if (kind == Kind.EXACT || kind == Kind.DOMAIN_TAIL || kind == Kind.LOCAL && token) return true;
					// The next trial is the matching domain tail. Require both in the same line, in order.
					if (localEnd < 0) localEnd = start + size;
					if (kind == Kind.SHORT_LOCAL) break;
				}
			}
			return false;
		} finally {
			Arrays.fill(original, (byte) 0);
			if (folded != null) Arrays.fill(folded, (byte) 0);
		}
	}

	// A rolling, burst-specific 8-bit hint can only reject a mismatch. Confirm hits with the salted digest.
	// An ordinary 100-byte line now costs ~100 arithmetic updates, not ~100 SHA-256 computations.
	private int hint(long hash) {
		return (int) (((hash ^ mask) * 0x9e3779b97f4a7c15L) >>> 56);
	}

	private static boolean word(byte[] bytes, int i) {
		return i >= 0 && i < bytes.length && (bytes[i] == '_' || Character.isLetterOrDigit(bytes[i]));
	}

	private static MessageDigest sha256() {
		try {
			return MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException impossible) {
			throw new AssertionError(impossible);
		}
	}

	boolean expire(long now) {
		while (!trials.isEmpty() && now - trials.getFirst().until() >= 0) {
			Arrays.fill(trials.removeFirst().fingerprint(), (byte) 0);
		}
		if (now - overflowUntil >= 0) overflowUntil = 0;
		if (!trials.isEmpty() || overflowUntil != 0) return false;
		clear();
		return true;
	}

	void clear() {
		if (salt != null) Arrays.fill(salt, (byte) 0);
		salt = null;
		base = mask = 0;
		for (var trial : trials) Arrays.fill(trial.fingerprint(), (byte) 0);
		trials.clear();
		overflowUntil = 0;
	}
}
