package dev.twinly.mixin.compat;

import dev.twinly.compat.MalilibSwapCompat;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "fi.dy.masa.litematica.util.SchematicWorldRefresher", remap = false)
public abstract class MalilibLitematicaRefreshMixin implements MalilibSwapCompat.Refresh {
	@Shadow public abstract void markSchematicChunksForRenderUpdate(int x, int z);

	@Inject(method = "markSchematicChunksForRenderUpdate(II)V", at = @At("HEAD"), cancellable = true)
	private void twinly$deferChunk(int x, int z, CallbackInfo ci) {
		if (MalilibSwapCompat.schematic(this, x, z)) ci.cancel();
	}

	// Native implementation reduces this position to chunk X/Z and schedules the entire chunk.
	@Inject(method = "markSchematicChunkForRenderUpdate(Lnet/minecraft/core/BlockPos;)V", at = @At("HEAD"), cancellable = true)
	private void twinly$deferBlock(BlockPos pos, CallbackInfo ci) {
		if (MalilibSwapCompat.schematic(this, pos.getX() >> 4, pos.getZ() >> 4)) ci.cancel();
	}

	@Override public void twinly$refreshChunk(int x, int z) {
		markSchematicChunksForRenderUpdate(x, z);
	}
}
