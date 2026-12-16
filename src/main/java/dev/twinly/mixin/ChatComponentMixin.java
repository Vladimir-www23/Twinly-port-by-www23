package dev.twinly.mixin;

import dev.twinly.session.ChatAccess;
import dev.twinly.session.SessionChat;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChatComponent.class)
public abstract class ChatComponentMixin implements ChatAccess {
	@Shadow @Final private List<GuiMessage> allMessages;
	@Shadow @Final private List<GuiMessage.Line> trimmedMessages;
	@Shadow private Predicate<GuiMessage> visibleMessageFilter;
	@Shadow protected abstract int getWidth();
	@Shadow protected abstract double getScale();

	// Already decorated and filtered, including any Chat Patches timestamp or counter.
	@Inject(method = "addMessageToQueue", at = @At("TAIL"))
	private void twinly$onLine(GuiMessage line, CallbackInfo ci) {
		SessionChat.onChat((ChatComponent) (Object) this, line.content());
	}

	// Keep vanilla's one logger invocation, timestamp, level and [CHAT] marker intact.
	@ModifyVariable(method = "logChatMessage", at = @At("STORE"), ordinal = 0)
	private String twinly$label(String value, GuiMessage message) {
		return SessionChat.tag((ChatComponent) (Object) this, message, value);
	}

	@Inject(method = "addRecentChat", at = @At("HEAD"), cancellable = true)
	private void twinly$remember(String message, CallbackInfo ci) {
		if (SessionChat.addRecent((ChatComponent) (Object) this, message)) ci.cancel();
	}

	@Override
	public void twinly$restore(GuiMessage row, int limit) {
		if (allMessages.size() >= limit) return;
		allMessages.add(row);
		if (trimmedMessages.size() >= limit || !visibleMessageFilter.test(row)) return;
		// Oldest lines go at the end. Do not rewrap all newer messages every tick or touch the scroll position.
		var lines = row.splitLines(Minecraft.getInstance().font, (int) Math.floor(getWidth() / getScale()));
		for (int i = lines.size() - 1; i >= 0 && trimmedMessages.size() < limit; i--) {
			trimmedMessages.add(new GuiMessage.Line(row, lines.get(i), i == lines.size() - 1));
		}
	}

	@Override
	public void twinly$clearLocal() {
		allMessages.clear();
		trimmedMessages.clear();
		((ChatComponent) (Object) this).resetChatScroll();
	}
}
