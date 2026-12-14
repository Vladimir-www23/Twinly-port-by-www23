package dev.twinly.mixin;

import dev.twinly.session.SessionManager;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Every chat line of a session passes here: background chat lands in the session's own
 * ChatComponent, the on-screen account's in the HUD one. Feeds unread badges, mention alerts and the hub chat.
 */
@Mixin(ChatComponent.class)
public abstract class ChatComponentMixin {
	// Capture the same filtered, decorated object that the HUD keeps. For example, Chat
	// Patches can prepend a styled timestamp after the original packet has been received.
	@Inject(method = "addMessageToQueue", at = @At("TAIL"))
	private void twinly$onLine(GuiMessage line, CallbackInfo ci) {
		SessionManager.onChat((ChatComponent) (Object) this, line.content());
	}
}
