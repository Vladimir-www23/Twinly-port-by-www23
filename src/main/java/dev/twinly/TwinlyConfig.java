package dev.twinly;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.twinly.ui.Theme;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** User settings, stored in {@code <gameDir>/twinly/config.json}. */
public final class TwinlyConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static TwinlyConfig instance = new TwinlyConfig();

	public boolean hud = true;
	public Set<String> sessionTooltip = SessionInfoField.defaults(true);
	public Set<String> sessionDetails = SessionInfoField.defaults(false);
	/** Small line in Sessions only; independent of hover, expanded fields and the in-game HUD. */
	public Set<String> sessionPins = SessionInfoField.defaultPins();
	public boolean notifications = true;
	public boolean notifyMentions = true;
	public boolean notifyJoin = false;
	public boolean notifyLeave = true;
	public boolean notifyDeaths = true;
	public boolean notifySubserver = true;
	/** ALT, CTRL, SHIFT or OFF. */
	public String switchModifier = "ALT";
	/** 0..1 of free screen space (0,0 = top-left). */
	public float hudX = 0, hudY = 0;
	private int hudScalePercent = -1;
	/** Integer scale from Twinly 1.0.1. Migrated once the window dimensions are known. */
	private @Nullable Integer hudScale;
	public boolean keepSessions = true;
	public boolean hudHints = true;
	public boolean hudHorizontal;
	// Preserve the 1.1.0 JSON keys so the new display table inherits these selections verbatim.
	public boolean hudCpu;
	public boolean hudChunks;
	public boolean hudHealth;
	public boolean hudFood;
	public boolean hudChunkMemory;
	public boolean hudAllocations;
	public boolean hudPackets;
	private int[] hudPingThresholdsMs = PingThresholds.defaults();
	public HudAlignment hudAlignment = HudAlignment.JUSTIFIED;
	public Theme.Palette palette = Theme.Palette.BLUE;
	public int hubScalePercent = 100;
	public int notificationScalePercent = 100;

	public enum HudAlignment { LEFT, RIGHT, CENTER, JUSTIFIED }

	public int[] pingThresholds() {
		return hudPingThresholdsMs.clone();
	}

	public void setPingThresholds(int[] limits) {
		if (!PingThresholds.valid(limits)) throw new IllegalArgumentException("Invalid ping ranges");
		hudPingThresholdsMs = limits.clone();
	}

	public int pingBars(int ms) {
		return PingThresholds.bars(ms, hudPingThresholdsMs);
	}

	public static TwinlyConfig get() {
		return instance;
	}

	private static Path file() {
		return TwinlyClient.dataDir().resolve("config.json");
	}

	public static void load() {
		try {
			Path f = file();
			if (Files.exists(f)) {
				TwinlyConfig c = GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8), TwinlyConfig.class);
				if (c != null) instance = c;
			}
		} catch (Exception e) {
			TwinlyClient.LOGGER.warn("Failed to read config, using defaults", e);
		}
		if (instance.sessionTooltip == null) instance.sessionTooltip = SessionInfoField.defaults(true);
		if (instance.sessionDetails == null) instance.sessionDetails = SessionInfoField.defaults(false);
		if (instance.sessionPins == null) instance.sessionPins = SessionInfoField.defaultPins();
		if (instance.hudScalePercent >= 0) {
			instance.hudScalePercent = Math.clamp(instance.hudScalePercent, 0, 400);
			instance.hudScale = null;
		} else if (instance.hudScale == null || instance.hudScale <= 0) {
			instance.setHudScalePercent(100);
		}
		instance.hudX = Math.max(0, Math.min(instance.hudX, 1));
		instance.hudY = Math.max(0, Math.min(instance.hudY, 1));
		instance.hubScalePercent = Math.clamp(instance.hubScalePercent, 50, 200);
		instance.notificationScalePercent = Math.clamp(instance.notificationScalePercent, 50, 200);
		if (!PingThresholds.valid(instance.hudPingThresholdsMs)) instance.hudPingThresholdsMs = PingThresholds.defaults();
		if (instance.hudAlignment == null) instance.hudAlignment = HudAlignment.JUSTIFIED;
		if (instance.palette == null) instance.palette = Theme.Palette.BLUE;
		Theme.select(instance.palette);
		if (!java.util.List.of("ALT", "CTRL", "SHIFT", "OFF").contains(instance.switchModifier)) instance.switchModifier = "ALT";
		save();
	}

	public int hudScalePercent(float smallest, float normal, float full) {
		if (hudScalePercent >= 0) return hudScalePercent;
		if (hudScale == null || hudScale <= 0) return 100;
		float old = Math.clamp(hudScale, smallest, full);
		int percent = old <= normal
			? Math.round(100 * (old - smallest) / (normal - smallest))
			: 100 + Math.round(300 * (old - normal) / (full - normal));
		setHudScalePercent(percent);
		save();
		return hudScalePercent;
	}

	public void setHudScalePercent(int percent) {
		hudScalePercent = Math.clamp(percent, 0, 400);
		hudScale = null;
	}

	public static void save() {
		try {
			Path f = file();
			Files.createDirectories(f.getParent());
			Files.writeString(f, GSON.toJson(instance), StandardCharsets.UTF_8);
		} catch (Exception e) {
			TwinlyClient.LOGGER.warn("Failed to save config", e);
		}
	}
}
