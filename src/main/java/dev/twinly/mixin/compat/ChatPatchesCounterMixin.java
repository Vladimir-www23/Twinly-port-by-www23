package dev.twinly.mixin.compat;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.twinly.session.SessionChat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Keep the displayed, condensed line only. Remove by object identity, never by guessed text. */
@Pseudo
@Mixin(targets = "obro1961.chatpatches.util.ChatUtil", remap = false)
public abstract class ChatPatchesCounterMixin {
	@ModifyExpressionValue(method = "tryCondenseDupes", at = @At(value = "INVOKE", target = "Ljava/util/List;remove(I)Ljava/lang/Object;"))
	private static Object twinly$condensed(Object removed) {
		if (removed instanceof GuiMessage message) SessionChat.removed(Minecraft.getInstance().gui.hud.getChat(), message.content());
		return removed;
	}
}
