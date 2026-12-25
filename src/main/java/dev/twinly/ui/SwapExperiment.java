package dev.twinly.ui;

import dev.twinly.TwinlyConfig;
import dev.twinly.compat.ChatPatchesCompat;
import dev.twinly.compat.JadeCompat;
import dev.twinly.compat.MalilibSwapCompat;
import dev.twinly.compat.RendererSwapCompat;
import dev.twinly.compat.XaeroCompat;
import java.util.function.Predicate;
import net.fabricmc.loader.api.FabricLoader;

/** What each experiment checkbox reads/writes; enabling one never changes another. */
enum SwapExperiment {
	HANDOVER("handover"),
	JOURNEY_MAP("journeymap", "journeymap"),
	CHAT_PATCHES("chatpatches", "chatpatches"),
	XAERO("xaero", "xaerominimap", "xaerobetterpvp", "xaeroworldmap"),
	MALILIB("malilib", "litematica", "minihud"),
	JADE("jade", "jade"),
	SODIUM("sodium", "sodium"),
	ENTITY_CULLING("entityculling", "entityculling"),
	IMMEDIATELY_FAST("immediatelyfast", "immediatelyfast");

	final String key;
	private final String[] mods;

	SwapExperiment(String key, String... mods) {
		this.key = "twinly.experiment." + key;
		this.mods = mods;
	}

	/** No mod dependency for the core account switch experiment. */
	boolean general() {
		return mods.length == 0;
	}

	boolean graphics() {
		return this == SODIUM || this == ENTITY_CULLING || this == IMMEDIATELY_FAST;
	}

	/** Presence does not certify compatibility with arbitrary versions of the other mod. */
	boolean detected(Predicate<String> modLoaded) {
		if (general()) return true;
		for (String id : mods) if (modLoaded.test(id)) return true;
		return false;
	}

	/** Reflect the adapters' compatibility gates, without starting any mod or changing its state. */
	boolean supported() {
		return switch (this) {
			case HANDOVER -> true;
			// JourneyMap's startMapping injection is enabled by TwinlyMixinPlugin only for these versions.
			case JOURNEY_MAP -> FabricLoader.getInstance().getModContainer("journeymap").map(c ->
				switch (c.getMetadata().getVersion().getFriendlyString()) {
					case "26.1-6.0.0-beta.66", "26.1-6.0.0-beta.67", "26.2-6.0.10", "26.2-6.0.12",
						"26.3-6.0.10", "26.3-6.0.12" -> true;
					default -> false;
				}).orElse(false);
			case CHAT_PATCHES -> ChatPatchesCompat.present();
			case XAERO -> XaeroCompat.experimentSupported();
			case MALILIB -> MalilibSwapCompat.experimentSupported();
			case JADE -> JadeCompat.experimentSupported();
			case SODIUM -> RendererSwapCompat.sodiumSupported();
			case ENTITY_CULLING -> RendererSwapCompat.entityCullingSupported();
			case IMMEDIATELY_FAST -> RendererSwapCompat.immediatelyFastSupported();
		};
	}

	boolean enabled(TwinlyConfig c) {
		return switch (this) {
			case HANDOVER -> c.experimentalSwapHandover;
			case JOURNEY_MAP -> c.experimentalJourneyMapSwap;
			case CHAT_PATCHES -> c.experimentalChatPatchesSwap;
			case XAERO -> c.experimentalXaeroSwap;
			case MALILIB -> c.experimentalMalilibSwap;
			case JADE -> c.experimentalJadeSwap;
			case SODIUM -> c.experimentalSodiumSwap;
			case ENTITY_CULLING -> c.experimentalEntityCullingSwap;
			case IMMEDIATELY_FAST -> c.experimentalImmediatelyFastSwap;
		};
	}

	void set(TwinlyConfig c, boolean on) {
		switch (this) {
			case HANDOVER -> c.experimentalSwapHandover = on;
			case JOURNEY_MAP -> c.experimentalJourneyMapSwap = on;
			case CHAT_PATCHES -> c.experimentalChatPatchesSwap = on;
			case XAERO -> c.experimentalXaeroSwap = on;
			case MALILIB -> c.experimentalMalilibSwap = on;
			case JADE -> c.experimentalJadeSwap = on;
			case SODIUM -> c.experimentalSodiumSwap = on;
			case ENTITY_CULLING -> c.experimentalEntityCullingSwap = on;
			case IMMEDIATELY_FAST -> c.experimentalImmediatelyFastSwap = on;
		}
	}
}
