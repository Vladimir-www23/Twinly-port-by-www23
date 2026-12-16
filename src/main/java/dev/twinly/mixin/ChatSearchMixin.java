package dev.twinly.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.twinly.ui.ChatTargetPanel;
import net.minecraft.client.gui.components.EditBox;
import org.spongepowered.asm.mixin.Mixin;

/** Character input in the Chat Patches search box can arrive outside ChatScreen.keyPressed. */
@Mixin(EditBox.class)
public abstract class ChatSearchMixin {
	@WrapMethod(method = "onValueChange")
	private void twinly$searchView(String text, Operation<Void> original) {
		ChatTargetPanel.editSearch(() -> original.call(text));
	}
}
