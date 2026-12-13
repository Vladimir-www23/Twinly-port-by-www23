package dev.twinly.mixin.compat;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.twinly.ui.SessionDecorations;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Use the installed preview mod's normal decoration hook, not a second icon or a copied capacity formula. */
@Mixin(GuiGraphicsExtractor.class)
public abstract class SimpleShulkerDecorationsMixin implements SessionDecorations {
	@Unique private @Nullable LocalPlayer twinly$decorationOwner;

	@Override
	public void twinly$decorateFor(LocalPlayer player, ItemStack stack, int x, int y) {
		LocalPlayer previous = twinly$decorationOwner;
		twinly$decorationOwner = player;
		try {
			((GuiGraphicsExtractor) (Object) this).itemDecorations(Minecraft.getInstance().font, stack, x, y, null);
		} finally {
			twinly$decorationOwner = previous;
		}
	}

	// Never paint the foreground player's cooldown on a parked player's item. No global client swap.
	@ModifyExpressionValue(method = "itemCooldown", at = @At(value = "FIELD",
		target = "Lnet/minecraft/client/Minecraft;player:Lnet/minecraft/client/player/LocalPlayer;"))
	private @Nullable LocalPlayer twinly$cooldownOwner(@Nullable LocalPlayer foreground) {
		return twinly$decorationOwner == null ? foreground : twinly$decorationOwner;
	}
}
