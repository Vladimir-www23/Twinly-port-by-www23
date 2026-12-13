package dev.twinly.session;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import dev.twinly.TwinlyClient;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Explicitly sent messages and commands saved in the local game directory. */
public final class BroadcastPresets {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static @Nullable List<Preset> presets;

	public record Preset(String name, String text) {}

	private BroadcastPresets() {}

	public static List<Preset> all() {
		if (presets == null) presets = load();
		return presets;
	}

	public static boolean nameAvailable(@Nullable Preset current, String name) {
		return !name.isBlank() && all().stream().noneMatch(p -> p != current && p.name().equalsIgnoreCase(name.strip()));
	}

	public static boolean save(@Nullable Preset current, String name, String text) {
		if (!nameAvailable(current, name) || text.isBlank() || text.length() > 256) return false;
		List<Preset> updated = new ArrayList<>(all());
		Preset preset = new Preset(name.strip(), text.strip());
		if (current == null) updated.add(preset);
		else {
			int index = updated.indexOf(current);
			if (index < 0) return false;
			updated.set(index, preset);
		}
		return persist(updated);
	}

	public static boolean remove(Preset preset) {
		List<Preset> updated = new ArrayList<>(all());
		return updated.remove(preset) && persist(updated);
	}

	private static Path file() {
		return TwinlyClient.dataDir().resolve("broadcast-presets.json");
	}

	private static List<Preset> load() {
		Path file = file();
		if (!Files.exists(file)) return List.of();
		try {
			List<Preset> read = GSON.fromJson(Files.readString(file), new TypeToken<List<Preset>>() {}.getType());
			if (read == null) return List.of();
			return read.stream().filter(p -> p != null && p.name() != null && !p.name().isBlank()
				&& p.text() != null && !p.text().isBlank() && p.text().length() <= 256).toList();
		} catch (IOException | JsonParseException e) {
			TwinlyClient.LOGGER.error("Failed to read {}", file, e);
			return List.of();
		}
	}

	private static boolean persist(List<Preset> updated) {
		Path file = file();
		try {
			Files.createDirectories(file.getParent());
			Path tmp = file.resolveSibling("broadcast-presets.json.tmp");
			Files.writeString(tmp, GSON.toJson(updated));
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			presets = List.copyOf(updated);
			return true;
		} catch (IOException e) {
			TwinlyClient.LOGGER.error("Failed to save broadcast presets", e);
			return false;
		}
	}
}
