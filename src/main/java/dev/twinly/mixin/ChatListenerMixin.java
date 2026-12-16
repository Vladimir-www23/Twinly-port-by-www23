package dev.twinly.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.authlib.GameProfile;
import dev.twinly.session.SessionChat;
import java.time.Instant;
import java.util.function.BooleanSupplier;
import net.minecraft.client.multiplayer.chat.ChatListener;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.PlayerChatMessage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(ChatListener.class)
public abstract class ChatListenerMixin {
	@Shadow private long messageDelay;

	@ModifyVariable(method = "handleMessage", at = @At("HEAD"), argsOnly = true)
	private BooleanSupplier twinly$bindDelayed(BooleanSupplier handler) {
		return messageDelay > 0L ? SessionChat.bindDelayed(handler) : handler;
	}

	@WrapMethod(method = "showMessageToPlayer")
	private boolean twinly$author(ChatType.Bound type, PlayerChatMessage message, Component decorated,
			GameProfile sender, boolean onlySecure, Instant received, Operation<Boolean> original) {
		return SessionChat.withSender(message.sender(),
			() -> original.call(type, message, decorated, sender, onlySecure, received));
	}
}
