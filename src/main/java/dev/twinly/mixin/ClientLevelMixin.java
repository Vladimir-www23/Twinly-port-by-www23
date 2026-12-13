package dev.twinly.mixin;

import dev.twinly.session.SessionManager;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** No particles or visual level events for worlds nobody is looking at. */
@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
	@Inject(method = {"doAddParticle", "levelEvent", "globalLevelEvent"}, at = @At("HEAD"), cancellable = true)
	private void twinly$skipEffects(CallbackInfo ci) {
		if (SessionManager.inBackground()) ci.cancel();
	}
}
