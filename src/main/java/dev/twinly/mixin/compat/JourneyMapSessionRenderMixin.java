package dev.twinly.mixin.compat;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.twinly.compat.JourneyMapCompat;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** JM checks only the dimension key. A live chunk from a different server can have the same key. */
@Pseudo
@Mixin(targets = "journeymap.client.cartography.ChunkRenderController", remap = false)
public abstract class JourneyMapSessionRenderMixin {
	@ModifyExpressionValue(method = "renderChunk", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/chunk/LevelChunk;getLevel()Lnet/minecraft/world/level/Level;"), require = 0)
	private Level twinly$observedLevel(Level owner, @Share("twinlyOwner") LocalRef<Level> ref) {
		ref.set(owner);
		return owner;
	}

	@Inject(method = "renderChunk", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/Level;dimension()Lnet/minecraft/resources/ResourceKey;",
		ordinal = 0), cancellable = true, require = 0)
	private void twinly$checkDestination(@Coerce Object region, @Coerce Object layer, @Coerce Object chunk,
			CallbackInfoReturnable<Boolean> ci, @Share("twinlyOwner") LocalRef<Level> ref) {
		// Return exactly like a normal stale chunk, before pixels or a chunk snapshot can be updated.
		if (!JourneyMapCompat.accept(ref.get(), region)) ci.setReturnValue(false);
	}
}
