package dev.twinly.mixin.compat;

import dev.twinly.compat.ArtmaticaCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "ssws.artmatica.client.ArtmaticaAccurateTargetMode", remap = false)
public abstract class ArtmaticaTargetMixin {
	@Inject(method = "beforeOutgoingPacket(Lnet/minecraft/network/protocol/Packet;)Z", at = @At("HEAD"), cancellable = true)
	private static void twinly$foregroundCursor(CallbackInfoReturnable<Boolean> cir) {
		// False leaves vanilla delivery alone. Never forward packets to a different connection.
		if (!ArtmaticaCompat.observe()) cir.setReturnValue(false);
	}
}
