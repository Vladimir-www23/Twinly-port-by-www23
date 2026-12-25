package dev.twinly.mixin.compat;

import dev.twinly.compat.MalilibSwapCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "fi.dy.masa.minihud.util.DataStorage", remap = false)
public abstract class MalilibMiniHudRefreshMixin implements MalilibSwapCompat.Refresh {
	@Shadow public abstract void markChunkForHeightmapCheck(int x, int z);

	// Native API invalidates current heightmap/light overlays, including clearing GPU buffers.
	// Its update() rebuilds the visible area and empties the dirty chunk set, so a single
	// invalidation in the new camera's chunk represents all hidden-world notifications.
	@Inject(method = "markChunkForHeightmapCheck(II)V", at = @At("HEAD"), cancellable = true)
	private void twinly$deferChunk(int x, int z, CallbackInfo ci) {
		if (MalilibSwapCompat.miniHud(this, x, z)) ci.cancel();
	}

	@Override public void twinly$refreshChunk(int x, int z) {
		markChunkForHeightmapCheck(x, z);
	}
}
