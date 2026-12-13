package dev.twinly.mixin;

import dev.twinly.session.SessionManager;
import java.util.List;
import net.minecraft.client.multiplayer.SessionSearchTrees;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Creative search index: a full pass over every item per account on every tag update. Nobody
 * searches in a background account, so it is built when the player switches to it.
 */
@Mixin(SessionSearchTrees.class)
public abstract class SessionSearchTreesMixin {
	@Inject(method = "updateCreativeTags", at = @At("HEAD"), cancellable = true)
	private void twinly$deferCreativeTags(List<ItemStack> items, CallbackInfo ci) {
		if (SessionManager.markSearchDirty()) ci.cancel();
	}
}
