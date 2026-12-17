package dev.twinly.mixin.compat;

import dev.twinly.session.SessionManager;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A parked player's respawn/chunk drop is not an unload of the foreground map. */
@Pseudo
@Mixin(targets = "journeymap.client.event.FabricEventHandlerManager", remap = false)
public abstract class JourneyMapSessionEventsMixin {
	@Inject(method = { "onWorldUnload", "onChunkLoad", "onChunkDrop", "onChunkUpdate" },
		at = @At("HEAD"), cancellable = true, require = 0)
	private void twinly$backgroundEvent(CallbackInfo ci) {
		if (Minecraft.getInstance().isSameThread() && SessionManager.inBackground()) ci.cancel();
	}
}
