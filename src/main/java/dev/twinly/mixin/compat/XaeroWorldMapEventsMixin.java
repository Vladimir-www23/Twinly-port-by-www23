package dev.twinly.mixin.compat;

import dev.twinly.session.SessionManager;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Level/screen swaps of background accounts must not unload Xaero's World Map world. */
@Pseudo
@Mixin(targets = "xaero.map.events.ClientEvents", remap = false)
public abstract class XaeroWorldMapEventsMixin {
	@Inject(method = "handleWorldUnload", at = @At("HEAD"), cancellable = true)
	private void twinly$ignoreBackgroundUnload(CallbackInfo ci) {
		if (SessionManager.inBackground()) ci.cancel();
	}

	@Inject(method = "handleGuiOpen", at = @At("HEAD"), cancellable = true)
	private void twinly$ignoreBackgroundGui(Screen screen, CallbackInfoReturnable<Screen> cir) {
		if (SessionManager.inBackground()) cir.setReturnValue(screen);
	}
}
