package dev.twinly.mixin.compat;

import dev.twinly.session.SessionManager;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Background accounts stay out of Xaero's Minimap session. */
@Pseudo
@Mixin(targets = "xaero.common.core.XaeroMinimapCore", remap = false)
public abstract class XaeroMinimapCoreMixin {
	@Inject(
		method = {
			"onPlayNetHandler",
			"onChunkData",
			"onHandleLevelChunkWithLight",
			"onHandleLightUpdatePacket",
			"onQueueLightRemoval",
			"onBlockChange",
			"onMultiBlockChange",
			"onSpawn",
			"beforeRespawn"
		},
		at = @At("HEAD"),
		cancellable = true
	)
	private static void twinly$ignoreBackground(CallbackInfo ci) {
		if (SessionManager.inBackground()) ci.cancel();
	}

	@Inject(method = "onPlayNetHandlerCleanup", at = @At("HEAD"), cancellable = true)
	private static void twinly$ignoreBackgroundCleanup(ClientPacketListener handler, CallbackInfo ci) {
		if (SessionManager.inBackground() || SessionManager.isBackground(SessionManager.byListener(handler))) {
			ci.cancel();
		}
	}

	@Inject(method = "onSystemChat", at = @At("HEAD"), cancellable = true)
	private static void twinly$ignoreBackgroundChat(CallbackInfoReturnable<Boolean> cir) {
		if (SessionManager.inBackground()) cir.setReturnValue(false);
	}
}
