package dev.twinly.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.twinly.L10n;
import dev.twinly.ui.ChatTargetPanel;
import dev.twinly.ui.Notifications;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.chat.ChatAbilities;
import net.minecraft.network.chat.Style;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Vanilla still owns this screen, its text field, search widgets, scrollback, and normal foreground sends. */
@Mixin(ChatScreen.class)
public abstract class ChatScreenMixin implements ChatTargetPanel.Host {
	@Shadow protected EditBox input;
	@Shadow protected String initial;
	@Shadow protected boolean isDraft;
	@Shadow private String historyBuffer;
	@Shadow protected abstract boolean shouldDiscardDraft();
	@Shadow public abstract String normalizeChatMessage(String message);
	@Unique private final ChatTargetPanel twinly$selector = new ChatTargetPanel();
	@Unique private String twinly$requested = "";
	@Unique private boolean twinly$requestedDraft;
	@Unique private boolean twinly$removed;

	@Override public ChatTargetPanel twinly$panel() { return twinly$selector; }
	@Override public boolean twinly$editing(EditBox field) { return !twinly$removed && input == field; }

	@Inject(method = "<init>(Ljava/lang/String;ZZ)V", at = @At("TAIL"))
	private void twinly$requestedText(String initial, boolean draft, boolean closeOnSubmit, CallbackInfo ci) {
		twinly$requested = initial;
		twinly$requestedDraft = draft;
	}

	@WrapMethod(method = "init()V")
	private void twinly$open(Operation<Void> original) {
		twinly$removed = false;
		initial = twinly$selector.open(initial, twinly$requested, twinly$requestedDraft);
		twinly$selector.displaying(() -> original.call());
	}

	@WrapMethod(method = "removed")
	private void twinly$close(Operation<Void> original) {
		twinly$removed = true;
		twinly$selector.close(input, shouldDiscardDraft());
		twinly$selector.displaying(() -> original.call());
	}

	@WrapMethod(method = "extractRenderState")
	private void twinly$draw(GuiGraphicsExtractor g, int mx, int my, float delta, Operation<Void> original) {
		if (ChatTargetPanel.visible() && input.getValue().isEmpty()) input.setSuggestion(twinly$selector.placeholder());
		twinly$selector.displaying(() -> original.call(g, mx, my, delta));
		twinly$selector.draw(g, mx, my);
	}

	@WrapMethod(method = "mouseClicked")
	private boolean twinly$select(MouseButtonEvent mouse, boolean doubleClick, Operation<Boolean> original) {
		String next = twinly$selector.select(mouse, input);
		if (next != null) {
			initial = next;
			historyBuffer = "";
			isDraft = !next.isEmpty();
			ChatScreen screen = (ChatScreen) (Object) this;
			// Rebuild the widgets so a stale asynchronous suggestion cannot fill a new recipient's input.
			screen.init(screen.width, screen.height);
			return true;
		}
		return twinly$selector.displaying(() -> original.call(mouse, doubleClick));
	}

	@WrapMethod(method = "mouseScrolled")
	private boolean twinly$scroll(double x, double y, double dx, double dy, Operation<Boolean> original) {
		return twinly$selector.scroll(x, y, dy) || twinly$selector.displaying(() -> original.call(x, y, dx, dy));
	}

	@WrapMethod(method = "keyPressed")
	private boolean twinly$key(KeyEvent event, Operation<Boolean> original) {
		if (event.isConfirmation() && twinly$selector.managed()) {
			if (!input.isFocused()) return true;
			if (!twinly$selector.maySubmit(input.getValue())) {
				twinly$blocked();
				return true;
			}
		}
		return twinly$selector.displaying(() -> original.call(event));
	}

	@WrapMethod(method = "moveInHistory")
	private void twinly$recall(int step, Operation<Void> original) {
		twinly$selector.displaying(() -> original.call(step));
	}

	@ModifyExpressionValue(method = "init()V", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/player/LocalPlayer;chatAbilities()Lnet/minecraft/client/multiplayer/chat/ChatAbilities;"))
	private ChatAbilities twinly$targetRestrictions(ChatAbilities original) {
		var target = twinly$selector.target();
		return target == null || target.isActive() ? original : target.player().chatAbilities();
	}

	@Inject(method = "handleComponentClicked", at = @At("HEAD"), cancellable = true)
	private void twinly$chatActions(Style style, boolean insert, CallbackInfoReturnable<Boolean> cir) {
		if (twinly$selector.interceptClick(style, insert, (ChatScreen) (Object) this)) cir.setReturnValue(true);
	}

	@Inject(method = "handleChatInput", at = @At("HEAD"), cancellable = true)
	private void twinly$submit(String message, boolean addToRecent, CallbackInfo ci) {
		if (!twinly$selector.managed() || twinly$selector.active()) return;
		ci.cancel();
		String line = normalizeChatMessage(message);
		if (!line.isEmpty() && !twinly$selector.send(line, addToRecent)) twinly$blocked();
	}

	@Unique private void twinly$blocked() {
		Notifications.push(Notifications.Kind.WARN, L10n.t("twinly.chat.not_sent"), L10n.t("twinly.chat.choose_again"));
	}
}
