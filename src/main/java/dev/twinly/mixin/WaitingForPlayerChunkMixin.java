package dev.twinly.mixin;

import dev.twinly.session.SessionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Vanilla waits until the renderer has compiled the player's chunk. A background world keeps
 * no chunks at all (network-only mode), so it is ready as soon as the server says so.
 */
@Mixin(targets = "net.minecraft.client.multiplayer.LevelLoadTracker$WaitingForPlayerChunk")
public abstract class WaitingForPlayerChunkMixin {
	@Inject(method = "isReady", at = @At("HEAD"), cancellable = true)
	private void twinly$readyInBackground(CallbackInfoReturnable<Boolean> cir) {
		if (SessionManager.inBackground()) cir.setReturnValue(true);
	}
}
