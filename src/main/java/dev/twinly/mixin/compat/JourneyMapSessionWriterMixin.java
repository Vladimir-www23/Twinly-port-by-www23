package dev.twinly.mixin.compat;

import dev.twinly.compat.JourneyMapCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "journeymap.client.model.region.RegionImageCache", remap = false)
public abstract class JourneyMapSessionWriterMixin implements JourneyMapCompat.Writer {
	@Shadow abstract void submitWrite(Runnable task);

	@Override
	public void twinly$enqueue(Runnable done) {
		submitWrite(done);
	}

	@Inject(method = "flushToDiskAsync(Z)V", at = @At("RETURN"), require = 0)
	private void twinly$observeQueue(boolean force, CallbackInfo ci) {
		if (force) JourneyMapCompat.flushing(this);
	}
}
