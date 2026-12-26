package dev.twinly.mixin.compat;

import dev.twinly.compat.ArtmaticaCompat;
import dev.twinly.compat.ModCompat;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Pseudo
@Mixin(targets = "ssws.artmatica.client.ArtmaticaClient", remap = false)
public abstract class ArtmaticaClientMixin {
	@ModifyArg(method = "onInitializeClient", at = @At(value = "INVOKE",
		target = "Lnet/fabricmc/fabric/api/event/Event;register(Ljava/lang/Object;)V"), index = 0)
	private Object twinly$captureReset(Object callback) {
		if (callback instanceof ClientPlayConnectionEvents.Disconnect reset) {
			ModCompat.register(new ArtmaticaCompat(reset));
		}
		return callback;
	}
}
