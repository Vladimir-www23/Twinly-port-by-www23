package dev.twinly.compat;

import dev.twinly.TwinlyClient;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import net.fabricmc.loader.api.FabricLoader;
import org.jspecify.annotations.Nullable;

/** Flashback keeps one recorder (and registry context) for the process, even when paused. */
public final class FlashbackCompat {
	private static volatile @Nullable Field recorderField = findRecorder();

	private FlashbackCompat() {}

	private static @Nullable Field findRecorder() {
		if (!FabricLoader.getInstance().isModLoaded("flashback")) return null;
		try {
			Class<?> type = Class.forName("com.moulberry.flashback.Flashback", false, FlashbackCompat.class.getClassLoader());
			Field field = type.getField("RECORDER");
			if (!Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) {
				throw new NoSuchFieldException("Expected public static Flashback.RECORDER");
			}
			return field;
		} catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
			TwinlyClient.LOGGER.warn("Flashback recording guard unavailable", ex);
			return null;
		}
	}

	/** Read the live field only; never pause, finish, discard or retain a replay. */
	public static boolean recording() {
		Field field = recorderField;
		if (field == null) return false;
		try {
			return field.get(null) != null;
		} catch (IllegalAccessException | RuntimeException | LinkageError ex) {
			recorderField = null;
			TwinlyClient.LOGGER.warn("Cannot read Flashback recording status", ex);
			return false;
		}
	}
}
