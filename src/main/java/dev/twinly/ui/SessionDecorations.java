package dev.twinly.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;

/** Implemented on the GUI extractor only when Simple Shulker Preview is present. */
public interface SessionDecorations {
	void twinly$decorateFor(LocalPlayer player, ItemStack stack, int x, int y);

	static boolean shulker(GuiGraphicsExtractor graphics, LocalPlayer owner, ItemStack stack, int x, int y) {
		if (!(graphics instanceof SessionDecorations decorations) || !stack.is(ItemTags.SHULKER_BOXES)) return false;
		decorations.twinly$decorateFor(owner, stack, x, y);
		return true;
	}
}
