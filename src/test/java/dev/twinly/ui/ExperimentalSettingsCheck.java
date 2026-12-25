package dev.twinly.ui;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import dev.twinly.TwinlyConfig;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

/** Drives the same controls as Settings, then persists/reloads using the config JSON codec. */
public final class ExperimentalSettingsCheck {
	private static final Gson GSON = new Gson();

	private static void check(boolean ok, String what) {
		if (!ok) throw new AssertionError(what);
	}

	private static TwinlyConfig reload(TwinlyConfig c) {
		return GSON.fromJson(GSON.toJson(c), TwinlyConfig.class);
	}

	private static void state(TwinlyConfig c, boolean journey, boolean chat) {
		check(c.experimentalJourneyMapSwap == journey && SwapExperiment.JOURNEY_MAP.enabled(c) == journey, "JourneyMap control");
		check(c.experimentalChatPatchesSwap == chat && SwapExperiment.CHAT_PATCHES.enabled(c) == chat, "Chat Patches control");
	}

	public static void main(String[] args) throws Exception {
		state(new TwinlyConfig(), false, false);
		TwinlyConfig c = GSON.fromJson("{\"hubScalePercent\":73,\"keepSessions\":false}", TwinlyConfig.class);
		state(c, false, false);
		SwapExperiment.JOURNEY_MAP.set(c, true);
		state(c = reload(c), true, false);
		SwapExperiment.CHAT_PATCHES.set(c, true);
		state(c = reload(c), true, true);
		SwapExperiment.JOURNEY_MAP.set(c, false);
		state(c = reload(c), false, true);
		SwapExperiment.CHAT_PATCHES.set(c, false);
		state(c = reload(c), false, false);
		check(c.hubScalePercent == 73 && !c.keepSessions, "existing settings preserved");

		for (String locale : List.of("en_us", "ru_ru")) {
			try (var in = ExperimentalSettingsCheck.class.getResourceAsStream("/assets/twinly/lang/" + locale + ".json");
			     var reader = new InputStreamReader(Objects.requireNonNull(in), StandardCharsets.UTF_8)) {
				JsonObject lang = GSON.fromJson(reader, JsonObject.class);
				check(!lang.get("twinly.experiment.title").getAsString().isBlank(), "section: " + locale);
				check(!lang.get("twinly.experiment.hint").getAsString().isBlank(), "instructions: " + locale);
				for (SwapExperiment e : SwapExperiment.values()) {
					check(!lang.get(e.key).getAsString().isBlank(), e.key + " / " + locale);
					check(!lang.get(e.key + ".tip").getAsString().isBlank(), e.key + ".tip / " + locale);
				}
			}
		}
		System.out.println("Swap experiment defaults, independent controls, round trips and locale coverage passed");
	}
}
