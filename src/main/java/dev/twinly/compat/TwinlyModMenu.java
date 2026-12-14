package dev.twinly.compat;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import dev.twinly.ui.HubScreen;

/** Loaded by Mod Menu only. Twinly itself has no runtime dependency on Mod Menu. */
public final class TwinlyModMenu implements ModMenuApi {
	@Override
	public ConfigScreenFactory<HubScreen> getModConfigScreenFactory() {
		return parent -> new HubScreen(parent, HubScreen.Tab.SETTINGS);
	}
}
