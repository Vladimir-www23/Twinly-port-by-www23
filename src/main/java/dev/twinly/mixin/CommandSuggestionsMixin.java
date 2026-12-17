package dev.twinly.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.suggestion.Suggestions;
import dev.twinly.session.Session;
import dev.twinly.session.SessionChat;
import dev.twinly.session.SessionManager;
import dev.twinly.ui.ChatTargetPanel;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import net.minecraft.util.FormattedCharSequence;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keep vanilla Brigadier parsing, styling, Tab cycling and custom server suggestions on the selected connection. */
@Mixin(CommandSuggestions.class)
public abstract class CommandSuggestionsMixin {
	@Shadow @Final private Minecraft minecraft;
	@Shadow @Final private Screen screen;
	@Shadow @Final private EditBox input;
	@Shadow @Final private List<FormattedCharSequence> commandUsage;
	@Shadow private @Nullable ParseResults<ClientSuggestionProvider> currentParse;
	@Shadow private @Nullable CompletableFuture<Suggestions> pendingSuggestions;
	@Shadow private boolean currentParseIsCommand;
	@Shadow private boolean currentParseIsMessage;
	@Shadow public abstract void hide();

	@Unique private void twinly$discard() {
		pendingSuggestions = null;
		currentParse = null;
		currentParseIsCommand = currentParseIsMessage = false;
		commandUsage.clear();
		hide();
		input.setSuggestion(null);
	}

	@WrapMethod(method = "updateCommandInfo")
	private void twinly$complete(Operation<Void> original) {
		if (!(screen instanceof ChatTargetPanel.Host host) || !host.twinly$panel().managed()) {
			original.call();
			return;
		}
		Session owner = host.twinly$panel().target();
		if (owner == null || !host.twinly$editing(input)) {
			twinly$discard();
			return;
		}
		// Vanilla reads minecraft.player.connection, and providers may also read hitResult/level.
		// Scope those reads like a background packet; never activate the session or change input focus.
		SessionManager.runIn(owner, () -> {
			if (minecraft.getConnection() == owner.listener() && host.twinly$panel().target() == owner) original.call();
			else twinly$discard();
		});
	}

	@WrapOperation(method = "updateCommandInfo", at = @At(value = "INVOKE",
		target = "Lcom/mojang/brigadier/CommandDispatcher;getCompletionSuggestions(Lcom/mojang/brigadier/ParseResults;I)Ljava/util/concurrent/CompletableFuture;"))
	private CompletableFuture<Suggestions> twinly$privateInput(CommandDispatcher<ClientSuggestionProvider> tree,
			ParseResults<ClientSuggestionProvider> parse, int cursor, Operation<CompletableFuture<Suggestions>> original) {
		// Still parse locally: vanilla uses the parsed message argument for the player's chat restrictions.
		// Only withhold the lookup, which may send the entire command prefix to a server.
		if (!(screen instanceof ChatTargetPanel.Host host) || !host.twinly$panel().managed())
			return original.call(tree, parse, cursor);
		if (!SessionChat.maySuggest(input.getValue())) return Suggestions.empty();
		var request = original.call(tree, parse, cursor);
		return request.isDone() ? request : request.thenApply(reply -> SessionChat.forCursor(reply, cursor));
	}

	@WrapOperation(method = "updateCommandInfo", at = @At(value = "INVOKE",
		target = "Ljava/util/concurrent/CompletableFuture;thenAccept(Ljava/util/function/Consumer;)Ljava/util/concurrent/CompletableFuture;"))
	private CompletableFuture<Void> twinly$await(CompletableFuture<Suggestions> request, Consumer<Suggestions> accept,
			Operation<CompletableFuture<Void>> original) {
		if (request.isDone() || !(screen instanceof ChatTargetPanel.Host host) || !host.twinly$panel().managed()) {
			return original.call(request, accept);
		}
		Session owner = host.twinly$panel().target();
		int cursor = input.getCursorPosition();
		String text = input.getValue();
		Consumer<Suggestions> guarded = result -> minecraft.execute(() -> {
			// A new recipient, resize or close retires this field. A new edit supersedes the request.
			if (owner == null || !host.twinly$editing(input) || host.twinly$panel().target() != owner
					|| request != pendingSuggestions || cursor != input.getCursorPosition() || !text.equals(input.getValue())) return;
			SessionManager.runIn(owner, () -> accept.accept(result));
		});
		return original.call(request, guarded);
	}

	@Unique private void twinly$dropStale() {
		if (pendingSuggestions != null && screen instanceof ChatTargetPanel.Host host && host.twinly$panel().managed()
				&& (!host.twinly$editing(input) || host.twinly$panel().target() == null || pendingSuggestions.isCompletedExceptionally())) {
			twinly$discard();
		}
	}

	// A recipient can disconnect without the player editing the input. Don't keep offering its old list.
	@Inject(method = {"keyPressed", "mouseClicked", "mouseScrolled"}, at = @At("HEAD"))
	private void twinly$beforeInput(CallbackInfoReturnable<Boolean> cir) { twinly$dropStale(); }

	@Inject(method = {"extractRenderState", "showSuggestions"}, at = @At("HEAD"))
	private void twinly$beforeDisplay(CallbackInfo ci) { twinly$dropStale(); }
}
