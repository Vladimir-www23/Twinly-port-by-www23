package dev.twinly.mixin;

import dev.twinly.session.SessionManager;
import net.minecraft.client.particle.ParticleEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tracking emitters tick when constructed and use the foreground particle engine's level. */
@Mixin(ParticleEngine.class)
public abstract class ParticleEngineMixin {
	@Inject(method = {
		"createTrackingEmitter(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/particles/ParticleOptions;)V",
		"createTrackingEmitter(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/particles/ParticleOptions;I)V"
	}, at = @At("HEAD"), cancellable = true)
	private void twinly$skipBackgroundEmitters(CallbackInfo ci) {
		if (SessionManager.inBackground()) ci.cancel();
	}
}
