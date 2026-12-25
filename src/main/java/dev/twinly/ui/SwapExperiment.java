package dev.twinly.ui;

import dev.twinly.TwinlyConfig;

/** What each experiment checkbox reads/writes; enabling one never changes another. */
enum SwapExperiment {
	JOURNEY_MAP("journeymap"),
	CHAT_PATCHES("chatpatches");

	final String key;

	SwapExperiment(String key) {
		this.key = "twinly.experiment." + key;
	}

	boolean enabled(TwinlyConfig c) {
		return switch (this) {
			case JOURNEY_MAP -> c.experimentalJourneyMapSwap;
			case CHAT_PATCHES -> c.experimentalChatPatchesSwap;
		};
	}

	void set(TwinlyConfig c, boolean on) {
		switch (this) {
			case JOURNEY_MAP -> c.experimentalJourneyMapSwap = on;
			case CHAT_PATCHES -> c.experimentalChatPatchesSwap = on;
		}
	}
}
