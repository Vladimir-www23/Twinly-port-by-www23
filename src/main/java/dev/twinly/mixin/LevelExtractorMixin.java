package dev.twinly.mixin;

import dev.twinly.diagnostics.SwitchDiagnostics;
import dev.twinly.diagnostics.SwitchDiagnostics.Kind;
import dev.twinly.session.SessionManager;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The renderer only ever shows the active world. Chunk/block updates of background worlds
 * must not mark its sections dirty; switching sessions rebuilds everything anyway.
 */
@Mixin(value = LevelExtractor.class, priority = 1100)
public abstract class LevelExtractorMixin {
	@Inject(method = "allChanged", at = @At("HEAD"))
	private void twinly$invalidate(CallbackInfo ci) {
		SwitchDiagnostics.mark(Kind.RENDER_INVALIDATE);
	}

	@Inject(method = {
		"blockChanged", "setBlocksDirty", "setSectionDirtyWithNeighbors", "setSectionRangeDirty",
		"setBlockDirty(Lnet/minecraft/core/BlockPos;Z)V",
		"setBlockDirty(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;)V",
		"setSectionDirty(III)V", "setSectionDirty(IIIZ)V"
	}, at = @At("HEAD"), cancellable = true)
	private void twinly$ignoreBackground(CallbackInfo ci) {
		if (SessionManager.inBackground()) ci.cancel();
	}
}
