package dev.twinly.mixin.compat;

import dev.twinly.session.SessionManager;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Background accounts stay out of Xaero's World Map session. */
@Pseudo
@Mixin(targets = "xaero.map.core.XaeroWorldMapCore", remap = false)
public abstract class XaeroWorldMapCoreMixin {
	@Inject(
		method = {
			"onPlayNetHandler",
			"onChunkData",
			"onHandleLevelChunkWithLight",
			"onHandleLightUpdatePacket",
			"onQueueLightRemoval",
			"onBlockChange",
			"onMultiBlockChange",
			"handlePlayerSetSpawnPacket"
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
}
