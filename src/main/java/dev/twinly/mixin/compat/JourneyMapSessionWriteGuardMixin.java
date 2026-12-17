package dev.twinly.mixin.compat;

import dev.twinly.compat.JourneyMapCompat;
import java.nio.file.Path;
import net.minecraft.core.RegistryAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A worker can be paused after dequeuing a snapshot and resume after the cache changes world. */
@Pseudo
@Mixin(targets = "journeymap.common.chunk.JMChunkStorage", remap = false)
public abstract class JourneyMapSessionWriteGuardMixin {
	@Shadow @Final private Path folderPath;

	@Inject(method = "write", at = @At("HEAD"), cancellable = true, require = 0)
	private void twinly$check(@Coerce Object snapshot, RegistryAccess registry, CallbackInfo ci) {
		if (snapshot instanceof JourneyMapCompat.Origin origin && !origin.twinly$acceptsFolder(folderPath)) {
			ci.cancel();
		}
	}
}
