package dev.twinly.mixin.compat;

import dev.twinly.compat.JourneyCache;
import java.util.Objects;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only an effective change matters. JourneyMap reasserts the same (often null) ID on ordinary swaps. */
@Pseudo
@Mixin(targets = "journeymap.client.JourneymapClient", remap = false)
public abstract class JourneyMapWorldIdMixin {
	@Unique private String twinly$observedMapId;

	@Inject(method = "setCurrentWorldId(Ljava/lang/String;)V",
		at = @At(value = "FIELD", target = "Ljourneymap/client/JourneymapClient;currentWorldId:Ljava/lang/String;",
			opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER), require = 0)
	private void twinly$invalidateMapIdentity(String worldId, CallbackInfo ci) {
		// The setter is synchronized; do not invalidate on its early-return path or a duplicate assignment.
		// Even with the same ID, a different selected file or a change to its bytes always forces a reparse.
		if (!Objects.equals(twinly$observedMapId, worldId)) {
			twinly$observedMapId = worldId;
			JourneyCache.worldIdChanged();
		}
	}
}
