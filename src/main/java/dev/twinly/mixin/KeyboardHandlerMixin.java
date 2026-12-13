package dev.twinly.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import dev.twinly.TwinlyConfig;
import dev.twinly.session.SessionManager;
import dev.twinly.ui.Hud;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Modifier+1..9 (Alt by default, see settings) in game switches to the account with that number, before the hotbar sees the digit. */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerMixin {
	@Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
	private void twinly$altDigit(long window, int action, KeyEvent event, CallbackInfo ci) {
		Minecraft mc = Minecraft.getInstance();
		if (window != mc.getWindow().handle() || mc.gui.screen() != null || mc.level == null) return;
		int slot = Hud.altDigit(event.key(), event.modifiers());
		if (slot < 0 || SessionManager.liveCount() < 2) return;
		ci.cancel();
		if (action != InputConstants.PRESS) return; // press only; swallow repeats and releases
		if (SessionManager.switchToSlot(slot) && TwinlyConfig.get().hudHints) {
			TwinlyConfig.get().hudHints = false;
			TwinlyConfig.save();
		}
	}
}
