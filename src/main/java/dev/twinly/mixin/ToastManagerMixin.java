package dev.twinly.mixin;

import dev.twinly.session.SessionManager;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Advancement/recipe toasts of a background account are not about the player in front. */
@Mixin(ToastManager.class)
public abstract class ToastManagerMixin {
	@Inject(method = "addToast", at = @At("HEAD"), cancellable = true)
	private void twinly$dropInBackground(Toast toast, CallbackInfo ci) {
		if (SessionManager.inBackground()) ci.cancel();
	}
}
