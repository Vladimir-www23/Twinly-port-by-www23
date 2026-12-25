package dev.twinly.ui;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import dev.twinly.TwinlyConfig;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Drives the same controls as Settings, then persists/reloads using the config JSON codec. */
public final class ExperimentalSettingsCheck {
	private static final Gson GSON = new Gson();

	private static void check(boolean ok, String what) {
		if (!ok) throw new AssertionError(what);
	}

	private static TwinlyConfig reload(TwinlyConfig c) {
		return GSON.fromJson(GSON.toJson(c), TwinlyConfig.class);
	}

	private static String configKey(SwapExperiment e) {
		return switch (e) {
			case HANDOVER -> "experimentalSwapHandover";
			case JOURNEY_MAP -> "experimentalJourneyMapSwap";
			case CHAT_PATCHES -> "experimentalChatPatchesSwap";
			case XAERO -> "experimentalXaeroSwap";
			case MALILIB -> "experimentalMalilibSwap";
			case JADE -> "experimentalJadeSwap";
			case SODIUM -> "experimentalSodiumSwap";
			case ENTITY_CULLING -> "experimentalEntityCullingSwap";
			case IMMEDIATELY_FAST -> "experimentalImmediatelyFastSwap";
		};
	}

	private static void state(TwinlyConfig c, int mask) {
		JsonObject json = GSON.toJsonTree(c).getAsJsonObject();
		for (SwapExperiment e : SwapExperiment.values()) {
			boolean selected = (mask & (1 << e.ordinal())) != 0;
			check(json.get(configKey(e)).getAsBoolean() == selected, "JSON state " + e);
			check(e.enabled(c) == selected, "UI state " + e);
		}
	}

	private static void detected(SwapExperiment e, String... ids) {
		for (String id : ids) {
			var installed = Set.of(id);
			for (SwapExperiment other : SwapExperiment.values()) {
				check(other.detected(installed::contains) == (other == e || other.general()), "mod match " + id);
			}
		}
	}

	public static void main(String[] args) throws Exception {
		state(new TwinlyConfig(), 0);
		TwinlyConfig c = GSON.fromJson("{\"hubScalePercent\":73,\"keepSessions\":false}", TwinlyConfig.class);
		state(c, 0);
		int prev = 0;
		// Gray code traverses all combinations, changing just one checkbox each time.
		for (int i = 1; i < (1 << SwapExperiment.values().length); i++) {
			int mask = i ^ (i >>> 1);
			var e = SwapExperiment.values()[Integer.numberOfTrailingZeros(mask ^ prev)];
			e.set(c, (mask & (1 << e.ordinal())) != 0);
			state(c = reload(c), mask);
			prev = mask;
		}
		for (SwapExperiment e : SwapExperiment.values()) {
			e.set(c, false);
			check(e.detected(id -> true) && e.detected(id -> false) == e.general(), "presence " + e);
		}
		state(c = reload(c), 0);
		detected(SwapExperiment.JOURNEY_MAP, "journeymap");
		detected(SwapExperiment.CHAT_PATCHES, "chatpatches");
		detected(SwapExperiment.XAERO, "xaerominimap", "xaeroworldmap", "xaerobetterpvp");
		detected(SwapExperiment.MALILIB, "litematica", "minihud");
		detected(SwapExperiment.JADE, "jade");
		detected(SwapExperiment.SODIUM, "sodium");
		detected(SwapExperiment.ENTITY_CULLING, "entityculling");
		detected(SwapExperiment.IMMEDIATELY_FAST, "immediatelyfast");
		check(c.hubScalePercent == 73 && !c.keepSessions, "existing settings preserved");

		for (String locale : List.of("en_us", "ru_ru")) {
			try (var in = ExperimentalSettingsCheck.class.getResourceAsStream("/assets/twinly/lang/" + locale + ".json");
			     var reader = new InputStreamReader(Objects.requireNonNull(in), StandardCharsets.UTF_8)) {
				JsonObject lang = GSON.fromJson(reader, JsonObject.class);
				check(!lang.get("twinly.handover.waiting").getAsString().isBlank(), "handover: " + locale);
				check(!lang.get("twinly.experiment.title").getAsString().isBlank(), "section: " + locale);
				for (String key : List.of("hint", "mods", "graphics", "missing", "missing_tip", "unsupported", "unsupported_tip")) {
					check(!lang.get("twinly.experiment." + key).getAsString().isBlank(), key + " / " + locale);
				}
				for (SwapExperiment e : SwapExperiment.values()) {
					check(!lang.get(e.key).getAsString().isBlank(), e.key + " / " + locale);
					check(!lang.get(e.key + ".tip").getAsString().isBlank(), e.key + ".tip / " + locale);
				}
			}
		}
		System.out.println("Swap experiment defaults, independent controls, round trips and locale coverage passed");
	}
}
