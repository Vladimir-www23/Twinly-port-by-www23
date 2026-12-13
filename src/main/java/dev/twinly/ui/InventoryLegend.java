package dev.twinly.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.twinly.L10n;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** The shortcuts belong to this session's expanded inventory, not to the player's HUD. */
record InventoryLegend(int width, int offset, int height) {
	private static final int ROW = 12, ROWS = 2, GAP = 9, MIN_WIDTH = 90;
	private static final int BLOCK = ROW * ROWS + 4;

	static InventoryLegend layout(int available, int gridWidth, int gridHeight) {
		// Preserve the centred grid and all slot hitboxes. On narrow screens the left column
		// becomes a left-aligned list below the slots, inside the same scrolling card.
		int left = (available - gridWidth) / 2 - GAP;
		if (left >= MIN_WIDTH) return new InventoryLegend(left, 0, Math.max(gridHeight, BLOCK));
		return new InventoryLegend(available, gridHeight + 4, gridHeight + 4 + BLOCK);
	}

	void draw(HubScreen hub, GuiGraphicsExtractor g, int x, int y, boolean editable) {
		int mid = y + offset + 7;
		line(hub, g, x, mid, L10n.t("twinly.inventory.preview"));
		String action;
		if (!editable) {
			action = L10n.t("twinly.inventory.read_only");
		} else {
			var drop = hub.mc().options.keyDrop;
			// Left/right mouse clicks are already consumed by the slot itself.
			boolean available = !drop.isUnbound()
				&& !drop.matches(InputConstants.Type.MOUSE.getOrCreate(InputConstants.MOUSE_BUTTON_LEFT))
				&& !drop.matches(InputConstants.Type.MOUSE.getOrCreate(InputConstants.MOUSE_BUTTON_RIGHT));
			action = available ? L10n.t("twinly.inventory.drop", Hud.keyName(drop))
				: L10n.t("twinly.inventory.drop_unavailable");
		}
		line(hub, g, x, mid + ROW, action);
	}

	private void line(HubScreen hub, GuiGraphicsExtractor g, int x, int mid, String text) {
		String shown = Gfx.ellipsize(text, Gfx.R, 7, width);
		Gfx.textMid(g, shown, Gfx.R, 7, x, mid, Theme.TEXT_DIM);
		if (!shown.equals(text) && !hub.hasModal() && hub.hovered(x, mid - 5, width, 10)) hub.tooltip(text);
	}
}
