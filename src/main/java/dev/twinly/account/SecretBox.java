package dev.twinly.account;

import com.sun.jna.Platform;
import com.sun.jna.platform.win32.Crypt32Util;
import com.sun.jna.platform.win32.WinCrypt;
import dev.twinly.TwinlyClient;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.jspecify.annotations.Nullable;

/** Encrypts saved logins (Windows DPAPI, or AES-256-GCM with twinly/secret.key elsewhere). */
public final class SecretBox {
	private static final String DPAPI = "dpapi:", AES = "aes:";
	/** Ties our blobs to the mod: another program's DPAPI data can't be passed off as ours. Never change it
	 * (it still says "haos", the old name), or saved logins stop decrypting. */
	private static final byte[] ENTROPY = "haos/accounts/v1".getBytes(StandardCharsets.US_ASCII);
	private static final int IV_BYTES = 12, TAG_BITS = 128, KEY_BYTES = 32;
	private static final SecureRandom RANDOM = new SecureRandom();
	private static byte @Nullable [] aesKey;

	private SecretBox() {}

	public static String seal(String plain) throws GeneralSecurityException, IOException {
		byte[] data = plain.getBytes(StandardCharsets.UTF_8);
		if (Platform.isWindows()) {
			try {
				return DPAPI + b64(Crypt32Util.cryptProtectData(data, ENTROPY, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, "Twinly", null));
			} catch (RuntimeException | LinkageError e) {
				// Stripped-down Windows or broken JNA: still better than plain text.
				TwinlyClient.LOGGER.warn("DPAPI unavailable, falling back to a key file", e);
			}
		}
		byte[] iv = new byte[IV_BYTES];
		RANDOM.nextBytes(iv);
		Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
		c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key(), "AES"), new GCMParameterSpec(TAG_BITS, iv));
		byte[] ct = c.doFinal(data);
		byte[] out = Arrays.copyOf(iv, IV_BYTES + ct.length);
		System.arraycopy(ct, 0, out, IV_BYTES, ct.length);
		return AES + b64(out);
	}

	/** The plain text, or null if this machine/user can't open it (wrong user, missing key, tampered). */
	public static @Nullable String open(String sealed) {
		try {
			byte[] plain;
			if (sealed.startsWith(DPAPI)) {
				if (!Platform.isWindows()) return null;
				plain = Crypt32Util.cryptUnprotectData(unb64(sealed.substring(DPAPI.length())), ENTROPY, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, null);
			} else if (sealed.startsWith(AES)) {
				byte[] in = unb64(sealed.substring(AES.length()));
				Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
				c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key(), "AES"), new GCMParameterSpec(TAG_BITS, in, 0, IV_BYTES));
				plain = c.doFinal(in, IV_BYTES, in.length - IV_BYTES);
			} else {
				return null;
			}
			return new String(plain, StandardCharsets.UTF_8);
		} catch (Exception | LinkageError e) {
			TwinlyClient.LOGGER.warn("Could not decrypt a saved login (copied from another PC or user?)", e);
			return null;
		}
	}

	private static synchronized byte[] key() throws IOException {
		if (aesKey != null) return aesKey;
		Path file = TwinlyClient.dataDir().resolve("secret.key");
		if (Files.exists(file)) {
			byte[] k = Files.readAllBytes(file);
			if (k.length == KEY_BYTES) return aesKey = k;
			// Truncated or edited key: a new one only loses logins we couldn't read anyway.
			TwinlyClient.LOGGER.warn("{} is damaged, generating a new key", file);
		}
		byte[] k = new byte[KEY_BYTES];
		RANDOM.nextBytes(k);
		Files.createDirectories(file.getParent());
		Files.write(file, k, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
		try {
			Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
		} catch (UnsupportedOperationException ignored) {
			// Not a POSIX file system: the user profile's ACL is what we get.
		}
		return aesKey = k;
	}

	private static String b64(byte[] b) {
		return Base64.getEncoder().encodeToString(b);
	}

	private static byte[] unb64(String s) {
		return Base64.getDecoder().decode(s);
	}
}
