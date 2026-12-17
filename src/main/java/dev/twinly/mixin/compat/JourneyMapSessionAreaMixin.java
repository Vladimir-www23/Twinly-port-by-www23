package dev.twinly.mixin.compat;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.twinly.compat.JourneyMapCompat;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** A second connection may briefly expose a null player while the active map is still rendering. */
@Pseudo
@Mixin(targets = "journeymap.client.task.multi.RenderSpec", remap = false)
public abstract class JourneyMapSessionAreaMixin {
	@ModifyExpressionValue(method = { "<init>", "getRenderAreaCoords" }, at = @At(value = "FIELD",
		target = "Lnet/minecraft/client/Minecraft;player:Lnet/minecraft/client/player/LocalPlayer;"), require = 0)
	private LocalPlayer twinly$mappingPlayer(LocalPlayer observed) {
		return JourneyMapCompat.selectedPlayer(observed);
	}

	@ModifyExpressionValue(method = "shouldRefresh", at = @At(value = "FIELD",
		target = "Lnet/minecraft/client/Minecraft;player:Lnet/minecraft/client/player/LocalPlayer;"), require = 0)
	private static LocalPlayer twinly$refreshPlayer(LocalPlayer observed) {
		return JourneyMapCompat.selectedPlayer(observed);
	}

	@ModifyExpressionValue(method = "getRenderAreaCoords", at = @At(value = "FIELD",
		target = "Lnet/minecraft/client/Minecraft;level:Lnet/minecraft/client/multiplayer/ClientLevel;"), require = 0)
	private ClientLevel twinly$mappingLevel(ClientLevel observed) {
		return JourneyMapCompat.selectedLevel(observed);
	}
}
