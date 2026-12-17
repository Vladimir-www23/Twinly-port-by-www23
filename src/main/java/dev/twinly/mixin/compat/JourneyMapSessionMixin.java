package dev.twinly.mixin.compat;

import dev.twinly.compat.JourneyMapCompat;
import java.nio.file.Path;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Record the selected folder, without ever picking or modifying it. */
@Pseudo
@Mixin(targets = "journeymap.client.JourneymapClient", remap = false)
public abstract class JourneyMapSessionMixin implements JourneyMapCompat.Client {
	@Inject(method = "<init>", at = @At("RETURN"), require = 0)
	private void twinly$installed(CallbackInfo ci) {
		JourneyMapCompat.attached(this);
	}

	// The next native monitor tick retries. Starting while writes are still pending would
	// clear the previous world's textures before its own IO worker could save them.
	@Inject(method = "startMapping()V", at = @At("HEAD"), cancellable = true, require = 0)
	private void twinly$deferPurge(CallbackInfo ci) {
		if (JourneyMapCompat.postponeStart()) ci.cancel();
	}

	@ModifyArg(method = "startMapping()V", at = @At(value = "INVOKE",
		target = "Ljourneymap/common/chunk/JMChunkCache;open(Ljava/nio/file/Path;)V"), index = 0, require = 0)
	private Path twinly$bind(Path directory) {
		JourneyMapCompat.opened(directory);
		return directory;
	}

	@Inject(method = "stopMapping(Z)V", at = @At("RETURN"), require = 0)
	private void twinly$unbind(boolean async, CallbackInfo ci) {
		JourneyMapCompat.stopped();
	}

	@Inject(method = "setCurrentWorldId(Ljava/lang/String;)V", at = @At("HEAD"), cancellable = true, require = 0)
	private void twinly$deferBackgroundId(String id, CallbackInfo ci) {
		if (JourneyMapCompat.backgroundId(id)) ci.cancel();
	}
}
