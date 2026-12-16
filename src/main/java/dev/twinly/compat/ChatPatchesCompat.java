package dev.twinly.compat;

import dev.twinly.TwinlyClient;
import dev.twinly.TwinlyConfig;
import java.lang.reflect.Field;
import net.fabricmc.loader.api.FabricLoader;

/** Optional Chat Patches 8 adapter. Never force an opt-out back on. */
public final class ChatPatchesCompat {
	private ChatPatchesCompat() {}
	private static final boolean PRESENT = FabricLoader.getInstance().getModContainer("chatpatches")
		.map(c -> c.getMetadata().getVersion().getFriendlyString().equals("8.0.0")).orElse(false);
	private static Field config, save, limit, drafts;
	private static boolean unavailable;

	public static boolean present() { return PRESENT; }

	private static Object read(int key) {
		if (!PRESENT || unavailable) return null;
		try {
			if (config == null) {
				config = Class.forName("obro1961.chatpatches.ChatPatches").getField("config");
				save = config.getType().getField("chatlog");
				limit = config.getType().getField("chatMaxMessages");
				drafts = config.getType().getField("messageDrafting");
			}
			return (key == 0 ? save : key == 1 ? limit : drafts).get(config.get(null));
		} catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
			unavailable = true;
			TwinlyClient.LOGGER.warn("Cannot read Chat Patches options, disabling persistent chat");
			return null;
		}
	}

	public static boolean saveMessages() {
		return PRESENT ? Boolean.TRUE.equals(read(0)) : TwinlyConfig.get().saveSessionChat;
	}

	public static boolean keepDrafts() {
		return Boolean.TRUE.equals(read(2));
	}

	public static int messages() {
		return read(1) instanceof Integer max ? Math.clamp(max, 1, 16_384) : 200;
	}
}
