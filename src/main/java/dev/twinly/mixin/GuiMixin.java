package dev.twinly.mixin;

import dev.twinly.session.SessionManager;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Titles and the action bar of background sessions would show over the active one: drop them. */
@Mixin(Hud.class)
public abstract class GuiMixin {
	@Inject(method = {"setTitle", "setSubtitle", "setOverlayMessage", "setTimes", "clearTitles", "resetTitleTimes", "setNowPlaying"},
		at = @At("HEAD"), cancellable = true)
	private void twinly$dropInBackground(CallbackInfo ci) {
		if (SessionManager.inBackground()) ci.cancel();
	}
}
