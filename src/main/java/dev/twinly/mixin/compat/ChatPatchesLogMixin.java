package dev.twinly.mixin.compat;

import dev.twinly.session.SessionChat;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Chat Patches 8 has one process-global chatlog.json, load queue and message list.
 * Replacing just this storage boundary avoids a second archive and never assigns
 * the old unowned log to whichever session happened to connect first.
 */
@Pseudo
@Mixin(targets = "obro1961.chatpatches.ChatLog", remap = false)
public abstract class ChatPatchesLogMixin {
	@Inject(method = {"load", "serialize", "addMessage", "addHistory"}, at = @At("HEAD"), cancellable = true)
	private static void twinly$scopedStorage(CallbackInfo ci) {
		ci.cancel();
	}

	@Inject(method = "removeMessage", at = @At("HEAD"), cancellable = true)
	private static void twinly$removed(Component message, CallbackInfo ci) {
		SessionChat.removed(Minecraft.getInstance().gui.hud.getChat(), message);
		ci.cancel();
	}
}
