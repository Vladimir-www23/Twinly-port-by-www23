package dev.twinly;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.twinly.ui.MenuPalettes;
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
	/** First display column: numeric fields below the name. Keep its 1.3 JSON key. */
	public Set<String> sessionTooltip = SessionInfoField.defaults(true);
	public Set<String> sessionDetails = SessionInfoField.defaults(false);
	/** Preserve the old, separate pins when saving for a 1.3 rollback. Not a second selection in 1.4. */
	public Set<String> sessionPins = SessionInfoField.defaultPins();
	public boolean notifications = true;
	public boolean notifyMentions = true;
	public boolean mentionsEnabled() { return notifications && notifyMentions; }
	public boolean notifyJoin = false;
	public boolean notifyLeave = true;
	public boolean notifyDeaths = true;
	public boolean notifySubserver = true;
	/** ALT, CTRL, SHIFT or OFF. */
	public String switchModifier = "ALT";
	/** 0..1 of free screen space (0,0 = top-left). */
	public float hudX = 0, hudY = 0;
	/** Missing in 1.2 and earlier: defer normalization until the window exists. */
	private int uiScaleVersion;
	private int hudScalePercent = -1;
	/** Integer scale from Twinly 1.0.1. Migrated once the window dimensions are known. */
	private @Nullable Integer hudScale;
	/** Independent opt-in experiments. Missing keys in existing configs retain the previous swap behavior. */
	public boolean experimentalJourneyMapSwap;
	public boolean experimentalChatPatchesSwap;
	public boolean experimentalSwapHandover;
	public boolean experimentalXaeroSwap;
	public boolean experimentalMalilibSwap;
	public boolean experimentalJadeSwap;
	public boolean experimentalSodiumSwap;
	// Read from EntityCulling's worker too.
	public volatile boolean experimentalEntityCullingSwap;
	public boolean experimentalImmediatelyFastSwap;
	public boolean keepSessions = true;
	public boolean showChatAccounts = true;
	public boolean rememberChatAccount;
	public boolean separateCommands;
	/** Without Chat Patches, incoming chat stays in memory unless explicitly enabled. */
	public boolean saveSessionChat;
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
	/** This used to be always on. The Sessions tab has a separate, fixed ping column. */
	public boolean hudPing = true;
	private int[] hudPingThresholdsMs = PingThresholds.defaults();
	public HudAlignment hudAlignment = HudAlignment.JUSTIFIED;
	public Theme.Palette palette = Theme.Palette.BLUE;
	public MenuPalettes menuPalettes = new MenuPalettes();
	/** Only the message area of a session chat, never the HUD or vanilla chat. */
	public int chatScalePercent = 40;
	public int hubScalePercent = 100;
	public int notificationScalePercent = 100;
	/** Coordinates are fractions of the space left after fitting one toast. */
	public float notificationX = 1f, notificationY = 1f;
	public HudAlignment notificationAlignment = HudAlignment.LEFT;
	public int notificationSeconds = 5;

	/** The brief account switch notice is not the notification stack or the accounts panel. */
	public enum BannerStyle { PILL, CARD, CIRCLE }
	public BannerStyle bannerStyle = BannerStyle.PILL;
	public float bannerX = 0.5f, bannerY;
	public int bannerScalePercent = -1;

	private void normalizeBannerScale() {
		// Copy the previous size once, after any legacy scale conversion. Keep future edits separate.
		bannerScalePercent = UiScale.clampOverlay(bannerScalePercent == -1 ? notificationScalePercent : bannerScalePercent);
	}

	/** A non-finite coordinate must not make Gson reject the whole file on every future save. */
	public void normalizeHudPosition() {
		hudX = Float.isFinite(hudX) ? Math.clamp(hudX, 0f, 1f) : 0f;
		hudY = Float.isFinite(hudY) ? Math.clamp(hudY, 0f, 1f) : 0f;
	}

	public void resetBannerPosition() {
		bannerX = 0.5f;
		bannerY = 0;
	}

	public void normalizeNotifications() {
		notificationX = Float.isFinite(notificationX) ? Math.clamp(notificationX, 0f, 1f) : 1f;
		notificationY = Float.isFinite(notificationY) ? Math.clamp(notificationY, 0f, 1f) : 1f;
		notificationSeconds = Math.clamp(notificationSeconds, 1, 30);
		if (notificationAlignment == null) notificationAlignment = HudAlignment.LEFT;
		if (notificationAlignment == HudAlignment.JUSTIFIED_LEFT) notificationAlignment = HudAlignment.JUSTIFIED;
		bannerX = Float.isFinite(bannerX) ? Math.clamp(bannerX, 0f, 1f) : 0.5f;
		bannerY = Float.isFinite(bannerY) ? Math.clamp(bannerY, 0f, 1f) : 0f;
		if (bannerStyle == null) bannerStyle = BannerStyle.PILL;
		if (!needsScaleMigration()) normalizeBannerScale();
	}

	public void resetNotificationPosition() {
		notificationX = notificationY = 1f;
	}

	/** JUSTIFIED keeps the existing right-edge data layout and its saved key. */
	public enum HudAlignment {
		LEFT, RIGHT, CENTER, JUSTIFIED, JUSTIFIED_LEFT;

		public boolean justified() {
			return this == JUSTIFIED || this == JUSTIFIED_LEFT;
		}

		public boolean fitsContent() {
			return this == LEFT || this == RIGHT;
		}

		public boolean mirrored() {
			return this == RIGHT || this == JUSTIFIED_LEFT;
		}

		public int pickerIndex() {
			return justified() ? JUSTIFIED.ordinal() : ordinal();
		}
	}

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
		if (!instance.needsScaleMigration()) {
			instance.hubScalePercent = UiScale.clamp(instance.hubScalePercent);
			instance.notificationScalePercent = UiScale.clamp(instance.notificationScalePercent);
			instance.setHudScalePercent(instance.hudScalePercent);
		}
		instance.chatScalePercent = UiScale.clamp(instance.chatScalePercent);
		instance.normalizeNotifications();
		instance.normalizeHudPosition();
		if (!PingThresholds.valid(instance.hudPingThresholdsMs)) instance.hudPingThresholdsMs = PingThresholds.defaults();
		if (instance.hudAlignment == null) instance.hudAlignment = HudAlignment.JUSTIFIED;
		if (instance.menuPalettes == null) instance.menuPalettes = new MenuPalettes();
		instance.menuPalettes.load(instance);
		instance.normalizeSwitchModifier();
		save();
	}

	/** Gson preserves an explicit null even when the field has a default. */
	public void normalizeSwitchModifier() {
		if (switchModifier == null || !java.util.List.of("ALT", "CTRL", "SHIFT", "OFF").contains(switchModifier)) switchModifier = "ALT";
	}

	public boolean needsScaleMigration() {
		return uiScaleVersion < 1;
	}

	/** Called once with the real window bounds. Preserve the 1.0.1 integer HUD setting too. */
	public void migrateScales(int guiScale, UiScale menu, UiScale notifications, UiScale hud) {
		if (!needsScaleMigration()) return;
		hubScalePercent = menu.legacyInterface(hubScalePercent, guiScale);
		notificationScalePercent = notifications.legacyInterface(notificationScalePercent, guiScale);
		normalizeBannerScale();
		int panel = hudScalePercent < 0 && hudScale != null && hudScale > 0
			? hud.percent(hudScale)
			: hud.legacyHud(hudScalePercent < 0 ? 100 : hudScalePercent, guiScale);
		setHudScalePercent(panel);
		uiScaleVersion = 1;
	}

	public int hudScalePercent() {
		return UiScale.clampOverlay(hudScalePercent);
	}

	public void setHudScalePercent(int percent) {
		hudScalePercent = UiScale.clampOverlay(percent);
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
