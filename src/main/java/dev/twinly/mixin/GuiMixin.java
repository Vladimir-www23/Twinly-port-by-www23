package dev.twinly.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.twinly.session.SessionManager;
import dev.twinly.ui.ChatTargetPanel;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Titles and the action bar of background sessions would show over the active one: drop them. */
@Mixin(Hud.class)
public abstract class GuiMixin {
	@ModifyReturnValue(method = "getChat", at = @At("RETURN"))
	private ChatComponent twinly$selectedChat(ChatComponent actual) {
		return ChatTargetPanel.projected(actual);
	}

	@Inject(method = {"setTitle", "setSubtitle", "setOverlayMessage", "setTimes", "clearTitles", "resetTitleTimes", "setNowPlaying"},
		at = @At("HEAD"), cancellable = true)
	private void twinly$dropInBackground(CallbackInfo ci) {
		if (SessionManager.inBackground()) ci.cancel();
	}
}
