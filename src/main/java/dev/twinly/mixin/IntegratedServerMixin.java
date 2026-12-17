package dev.twinly.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.twinly.session.ParkedWorld;
import net.minecraft.client.server.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Let vanilla perform the same save, connection ticks and time resync as an Escape pause. */
@Mixin(IntegratedServer.class)
abstract class IntegratedServerMixin implements ParkedWorld {
	@Shadow public abstract boolean isPublished();

	@Unique private volatile boolean twinly$ownerParked;

	@Override
	public void twinly$setOwnerParked(boolean parked) {
		twinly$ownerParked = parked;
	}

	@Override
	public boolean twinly$pauseOwner() {
		return twinly$ownerParked && !isPublished();
	}

	// Never change Minecraft.pause or install a screen on the foreground account.
	@ModifyExpressionValue(method = "tickServer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;isPaused()Z"))
	private boolean twinly$pausePrivateWorld(boolean vanillaPause) {
		return vanillaPause || twinly$pauseOwner();
	}
}
