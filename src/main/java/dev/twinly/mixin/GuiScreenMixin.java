package dev.twinly.mixin;

import com.mojang.realmsclient.RealmsMainScreen;
import dev.twinly.session.LanWorld;
import dev.twinly.session.SessionManager;
import dev.twinly.ui.HubScreen;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
public abstract class GuiScreenMixin {
	@Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
	private void twinly$setScreen(@Nullable Screen screen, CallbackInfo ci) {
		if (SessionManager.inBackground()) {
			SessionManager.onBackgroundScreen(screen);
			ci.cancel();
		} else if ((screen instanceof SelectWorldScreen || screen instanceof RealmsMainScreen)
				&& SessionManager.active() == null && LanWorld.hosting()) {
			// Parking a server can now reach the title with a live world. Never replace that save.
			ci.cancel();
			Gui gui = (Gui) (Object) this;
			gui.setScreen(new HubScreen(gui.screen(), HubScreen.Tab.SESSIONS));
		}
	}
}
