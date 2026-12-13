package dev.twinly.mixin;

import dev.twinly.session.SessionManager;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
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
		}
	}
}
