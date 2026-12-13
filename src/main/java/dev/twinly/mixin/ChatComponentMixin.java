package dev.twinly.mixin;

import dev.twinly.session.SessionManager;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessageSource;
import net.minecraft.client.multiplayer.chat.GuiMessageTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MessageSignature;
import org.jspecify.annotations.Nullable;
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
	@Inject(method = "addMessage", at = @At("TAIL"))
	private void twinly$onLine(Component message, @Nullable MessageSignature signature, GuiMessageSource source, @Nullable GuiMessageTag tag, CallbackInfo ci) {
		SessionManager.onChat((ChatComponent) (Object) this, message);
	}
}
