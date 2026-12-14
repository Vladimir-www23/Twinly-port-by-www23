package dev.twinly.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.twinly.L10n;
import dev.twinly.SessionInfoField;
import dev.twinly.session.InventoryActions.Target;
import dev.twinly.session.InventoryActions;
import dev.twinly.session.Session;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.ItemContainerContents;
import org.jspecify.annotations.Nullable;

/** Survival inventory in one expanded session row. All input is scoped to the owning hub. */
final class SessionInventory {
	private static final int SLOT = 19, GRID = SLOT * 9, CELL = SLOT - 1;
	private @Nullable Target hovered;
	private @Nullable Target editing;
	private record SlotHit(LocalPlayer player, int index, int x, int y) {}
	private final List<SlotHit> cells = new ArrayList<>();
	private int viewX, viewY, viewRight, viewBottom, dragButton;
	private InventoryActions.@Nullable Distribution draft;

	void viewport(int x, int y, int width, int height) {
		viewX = x;
		viewY = y;
		viewRight = x + width;
		viewBottom = y + height;
	}


	private final InventoryGestureSettings.Steps scrollSteps = new InventoryGestureSettings.Steps();
	private @Nullable Target scrollOrigin;
	private InventoryGestureSettings.@Nullable Wheel scrollMode;
	private boolean gridVisible, hotbarVisible;

	boolean scroll(HubScreen hub, double delta) {
		if (dragging()) return true;
		if (!pointed(hub) || !gridVisible || !SessionTransfers.supported(hovered.slot()) || delta == 0) {
			scrollOrigin = null;
			return false;
		}
		var mode = InventoryGestureSettings.wheel();
		if (mode == null) {
			scrollOrigin = null;
			return false;
		}
		Target target = hovered;
		if (!SessionTransfers.ready(target) || carrying()) {
			scrollOrigin = null;
			return true;
		}
		if (scrollOrigin == null || scrollOrigin.player() != target.player() || scrollOrigin.slot() != target.slot()
				|| !scrollOrigin.current() || !mode.equals(scrollMode)) scrollSteps.reset();
		scrollMode = mode;
		scrollOrigin = target;
		int steps = scrollSteps.take(delta, mode.alwaysOne());
		if (steps != 0) {
			transfer(target, Math.abs(steps), mode.push(steps, !SessionTransfers.inGrid(target.slot())), mode.reverseSearch());
		}
		return true;
	}

	private void transfer(Target target, int count, boolean push, boolean reverseSearch) {
		if (!SessionTransfers.ready(target) || carrying()) return;
		if (editing != null && editing.player() != target.player()) {
			// Do not implicitly close a different account's crafting grid on a wheel event.
			if (!editing.player().inventoryMenu.getCraftSlots().isEmpty()) return;
		}
		editing = target;
		for (int i = 0; i < count; i++) {
			if (!SessionTransfers.moveOne(target, push, reverseSearch, hotbarVisible)) break;
			target = Target.capture(target.session(), target.player(), target.slot());
		}
		// A second wheel event may arrive before the next rendered frame.
		hovered = scrollOrigin = target;
	}
	static int height(EnumSet<SessionInfoField> fields, int width) {
		int gridHeight = gridHeight(fields);
		if (!fields.contains(SessionInfoField.INVENTORY) && !fields.contains(SessionInfoField.HOTBAR)) return gridHeight;
		return InventoryLegend.layout(width, GRID, gridHeight).height();
	}

	private static int gridHeight(EnumSet<SessionInfoField> fields) {
		int h = upperHeight(fields);
		if (fields.contains(SessionInfoField.INVENTORY)) h += 12 + 3 * SLOT;
		if (fields.contains(SessionInfoField.HOTBAR)) h += 12 + SLOT;
		return h == 0 ? 0 : h + 1;
	}

	private static int upperHeight(EnumSet<SessionInfoField> fields) {
		if (fields.contains(SessionInfoField.ARMOR)) return 87;
		if (fields.contains(SessionInfoField.INVENTORY)) return 60;
		return fields.contains(SessionInfoField.OFFHAND) ? 31 : 0;
	}

	void beginFrame() {
		cells.clear();
		hovered = null;
		if (draft != null && !draft.current()) draft = null;
		if (editing != null && !InventoryActions.available(editing.session(), editing.player())) editing = null;
	}

	static void draw(HubScreen hub, GuiGraphicsExtractor g, Session session, EnumSet<SessionInfoField> fields,
			int x, int y, int width) {
		LocalPlayer player = session.player();
		if (player == null || !session.isPlayable()) return;
		int left = x + (width - GRID) / 2;
		int upper = upperHeight(fields);
		boolean armor = fields.contains(SessionInfoField.ARMOR);
		boolean main = fields.contains(SessionInfoField.INVENTORY);
		boolean hotbar = fields.contains(SessionInfoField.HOTBAR);
		boolean offhand = fields.contains(SessionInfoField.OFFHAND);

		if (armor) {
			label(g, SessionInfoField.ARMOR, left, y + 5);
			for (int i = 0; i < 4; i++) {
				slot(hub, g, session, player, InventoryMenu.ARMOR_SLOT_START + i, left, y + 11 + i * SLOT, false);
			}
		}
		if (offhand) {
			int sx = left + (armor ? 43 : main ? 22 : (GRID - SLOT) / 2);
			int sy = y + upper - SLOT;
			Gfx.textCenter(g, L10n.t(SessionInfoField.OFFHAND.key), Gfx.S, 7, sx + 9, sy - 6, Theme.TEXT_DIM);
			slot(hub, g, session, player, InventoryMenu.SHIELD_SLOT, sx, sy, false);
		}
		if (main) {
			Gfx.textMid(g, L10n.t("container.crafting"), Gfx.S, 7, left + 93, y + 12, Theme.TEXT_DIM);
			for (int i = 0; i < 4; i++) {
				slot(hub, g, session, player, InventoryMenu.CRAFT_SLOT_START + i,
					left + 93 + i % 2 * SLOT, y + 19 + i / 2 * SLOT, false);
			}
			Gfx.icon(g, Icon.CHEVRON_RIGHT, 10, left + 141, y + 37, Theme.TEXT_DIM);
			slot(hub, g, session, player, InventoryMenu.RESULT_SLOT, left + 152, y + 28, false);
		}

		int top = y + upper;
		if (main) {
			label(g, SessionInfoField.INVENTORY, left, top + 6);
			for (int i = 0; i < 27; i++) {
				slot(hub, g, session, player, InventoryMenu.INV_SLOT_START + i,
					left + i % 9 * SLOT, top + 12 + i / 9 * SLOT, false);
			}
			top += 12 + 3 * SLOT;
		}
		if (hotbar) {
			label(g, SessionInfoField.HOTBAR, left, top + 6);
			for (int i = 0; i < 9; i++) {
				slot(hub, g, session, player, InventoryMenu.USE_ROW_SLOT_START + i,
					left + i * SLOT, top + 12, i == player.getInventory().getSelectedSlot());
			}
		}
		if (hub.inventory.hovered != null && hub.inventory.hovered.player() == player) {
			hub.inventory.gridVisible = main;
			hub.inventory.hotbarVisible = hotbar;
		}
		if (main || hotbar) {
			InventoryLegend.layout(width, GRID, gridHeight(fields))
				.draw(hub, g, x, y, InventoryActions.available(session, player));
		}
	}

	private static void label(GuiGraphicsExtractor g, SessionInfoField field, int x, int y) {
		Gfx.textMid(g, L10n.t(field.key), Gfx.S, 7, x, y, Theme.TEXT_DIM);
	}

	private static void slot(HubScreen hub, GuiGraphicsExtractor g, Session session, LocalPlayer player,
			int index, int x, int y, boolean selected) {
		var slot = player.inventoryMenu.getSlot(index);
		var stack = slot.getItem();
		boolean over = !hub.hasModal() && hub.hovered(x, y, CELL, CELL);
		SessionInventory inv = hub.inventory;
		if (!hub.hasModal() && y < inv.viewBottom && y + CELL > inv.viewY) {
			inv.cells.add(new SlotHit(player, index, x, y));
		}
		ItemStack shown = inv.draft == null ? stack : inv.draft.preview(player, index, stack);
		cell(g, player, shown, index, x, y, selected, over || shown != stack);
		if (shown.isEmpty()) {
			var icon = slot.getNoItemIcon();
			if (icon != null) g.blitSprite(RenderPipelines.GUI_TEXTURED, icon, x + 1, y + 1, 16, 16, 0x99FFFFFF);
		}
		if (over) {
			inv.hovered = Target.capture(session, player, index);
			if (!stack.isEmpty() && !inv.carrying()) tooltip(hub, g, player, stack);
		}
	}

	private static void cell(GuiGraphicsExtractor g, LocalPlayer player, ItemStack stack,
			int index, int x, int y, boolean selected, boolean over) {
		Gfx.panel(g, x, y, CELL, CELL, 2, over ? Theme.CONTROL_HOVER : Theme.FIELD,
			selected ? Theme.ACCENT_HI : over ? Theme.TEXT : 0x30FFFFFF);
		if (selected) Gfx.round(g, x + 2, y + CELL - 2, CELL - 4, 2, 1, Theme.ACCENT_HI);
		if (!stack.isEmpty()) item(g, player, stack, index, x, y);
		if (over) Gfx.round(g, x + 1, y + 1, CELL - 2, CELL - 2, 1, 0x36FFFFFF);
	}

	private static void item(GuiGraphicsExtractor g, LocalPlayer player, ItemStack stack, int index, int x, int y) {
		g.item(player, stack, x + 1, y + 1, index);
		if (SessionDecorations.shulker(g, player, stack, x + 1, y + 1)) return;
		// Vanilla itemDecorations would read the foreground player's cooldown.
		if (stack.isBarVisible()) {
			Gfx.rect(g, x + 3, y + 14, 13, 2, 0xFF000000);
			Gfx.rect(g, x + 3, y + 14, stack.getBarWidth(), 1, 0xFF000000 | stack.getBarColor());
		}
		if (stack.getCount() > 1) {
			String count = Integer.toString(stack.getCount());
			Gfx.textRight(g, count, Gfx.S, 7, x + 18, y + 14, 0xFF000000);
			Gfx.textRight(g, count, Gfx.S, 7, x + 17, y + 13, Theme.TEXT);
		}
	}

	/** As Screen.getTooltipFromItem, but use the hovered session's level, registries and player. */
	static List<Component> tooltipLines(LocalPlayer player, ItemStack stack) {
		return stack.getTooltipLines(Item.TooltipContext.of(player.level()), player,
			Minecraft.getInstance().options.advancedItemTooltips ? TooltipFlag.Default.ADVANCED : TooltipFlag.Default.NORMAL);
	}

	private static void tooltip(HubScreen hub, GuiGraphicsExtractor g, LocalPlayer player, ItemStack stack) {
		// Deferred tooltips are extracted after Twinly's scale transform and scroll clip have been popped.
		float scale = hub.ui / hub.mc().getWindow().getGuiScale();
		g.setTooltipForNextFrame(hub.mc().font, tooltipLines(player, stack), stack.getTooltipImage(),
			Math.round(hub.mouseX * scale), Math.round(hub.mouseY * scale), stack.get(DataComponents.TOOLTIP_STYLE), true);
	}

	private boolean carrying() {
		return editing != null && !editing.player().inventoryMenu.getCarried().isEmpty();
	}

	void drawCursor(HubScreen hub, GuiGraphicsExtractor g) {
		if (!hub.hasModal() && carrying()) {
			LocalPlayer p = editing.player();
			ItemStack cursor = draft == null ? p.inventoryMenu.getCarried() : draft.remainder();
			if (!cursor.isEmpty()) item(g, p, cursor, 0, hub.mouseX - 9, hub.mouseY - 9);
		}
	}

	/** Recheck the rendered viewport: a pointer or number-key event may precede the next draw. */
	private @Nullable SlotHit cellAt(HubScreen hub) {
		if (hub.mc().gui.screen() != hub || hub.hasModal() || hub.focused != null) return null;
		double mx = Gfx.mouseX(hub.ui), my = Gfx.mouseY(hub.ui);
		if (mx < viewX || my < viewY || mx >= viewRight || my >= viewBottom) return null;
		for (SlotHit cell : cells) {
			if (mx >= cell.x && my >= cell.y && mx < cell.x + CELL && my < cell.y + CELL) return cell;
		}
		return null;
	}

	private boolean pointed(HubScreen hub) {
		SlotHit cell = cellAt(hub);
		return hovered != null && cell != null && hovered.player() == cell.player && hovered.slot() == cell.index;
	}

	boolean dragging() {
		return draft != null;
	}

	boolean cancelDistribution() {
		if (draft == null) return false;
		draft = null;
		return true;
	}

	boolean key(HubScreen hub, KeyEvent event) {
		if (dragging()) {
			if (event.key() == InputConstants.KEY_ESCAPE) cancelDistribution();
			return true;
		}
		int key = event.key();
		boolean number = (key >= InputConstants.KEY_1 && key <= InputConstants.KEY_9)
			|| (key >= InputConstants.KEY_NUMPAD1 && key <= InputConstants.KEY_NUMPAD9);
		if (!pointed(hub)) return number && cellAt(hub) != null;
		var options = hub.mc().options;
		if (options.keyDrop.matches(event)) {
			submit(ContainerInput.THROW, event.hasControlDown() ? 1 : 0);
			return true;
		}
		if (options.keySwapOffhand.matches(event)) {
			submit(ContainerInput.SWAP, Inventory.SLOT_OFFHAND);
			return true;
		}
		for (int i = 0; i < options.keyHotbarSlots.length; i++) {
			if (options.keyHotbarSlots[i].matches(event)) {
				submit(ContainerInput.SWAP, i);
				return true;
			}
		}
		// A rebound number key over the inventory must not accidentally switch accounts.
		return number;
	}

	boolean click(HubScreen hub, MouseButtonEvent event) {
		if (dragging()) return true;
		if (!pointed(hub)) {
			if (cellAt(hub) != null) return true;
			if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) finish();
			return false;
		}
		if (editing != null && editing.player() != hovered.player() && carrying()) return true;
		scrollOrigin = null;
		if (gridVisible && SessionTransfers.supported(hovered.slot()) && hovered.carried().isEmpty()
				&& InventoryGestureSettings.singleTransfer(event)) {
			// The client's one-item shortcut delegates the final item to vanilla quick move.
			if (hovered.item().getCount() == 1 && hotbarVisible) submit(ContainerInput.QUICK_MOVE, 0);
			else transfer(hovered, 1, true, false);
			return true;
		}
		boolean right = event.button() == InputConstants.MOUSE_BUTTON_RIGHT;
		if (event.button() == InputConstants.MOUSE_BUTTON_LEFT || right) {
			if (!hovered.carried().isEmpty()) {
				if (editing != null && editing.player() == hovered.player() && hovered.current()
						&& InventoryActions.available(hovered.session(), hovered.player())) {
					dragButton = event.button();
					draft = new InventoryActions.Distribution(hovered, right);
				}
			} else if (event.hasShiftDown()) {
				submit(ContainerInput.QUICK_MOVE, right ? 1 : 0);
			} else if (right && hovered.item().is(ItemTags.SHULKER_BOXES)) {
				if (!carrying() && hovered.current()) hub.openModal(new BoxPreview(hub, hovered));
			} else {
				submit(ContainerInput.PICKUP, right ? 1 : 0);
			}
		} else if (hub.mc().options.keyDrop.matchesMouse(event)) {
			submit(ContainerInput.THROW, event.hasControlDown() ? 1 : 0);
		} else if (hub.mc().options.keySwapOffhand.matchesMouse(event)) {
			submit(ContainerInput.SWAP, Inventory.SLOT_OFFHAND);
		} else {
			var keys = hub.mc().options.keyHotbarSlots;
			for (int i = 0; i < keys.length; i++) {
				if (keys[i].matchesMouse(event)) {
					submit(ContainerInput.SWAP, i);
					break;
				}
			}
		}
		return true;
	}

	// Pointer events can arrive between two renders. Resolve against the last visible layout,
	// never against obscured rows, and never against another session's inventory.
	private int visit(HubScreen hub) {
		SlotHit cell = cellAt(hub);
		if (draft == null || editing == null || cell == null || cell.player != editing.player()) return -1;
		draft.include(Target.capture(editing.session(), editing.player(), cell.index));
		return cell.index;
	}

	boolean drag(HubScreen hub, MouseButtonEvent event) {
		if (draft == null) return false;
		if (event.button() == dragButton) visit(hub);
		return true;
	}

	boolean release(HubScreen hub, MouseButtonEvent event) {
		if (draft == null) return false;
		InventoryActions.Distribution gesture = draft;
		try {
			if (event.button() == dragButton && hub.mc().gui.screen() == hub && !hub.hasModal() && hub.focused == null) {
				int end = visit(hub);
				gesture.release(end);
				hovered = null;
			}
		} finally {
			draft = null;
		}
		return true;
	}

	private void submit(ContainerInput type, int button) {
		Target target = hovered;
		hovered = null;
		if (target == null) return;
		if (editing != null && editing.player() != target.player()) {
			// A held stack never follows the pointer into another account.
			if (carrying()) return;
			finish();
		}
		if (target.submit(type, button)) editing = target;
	}

	void finish() {
		draft = null;
		cells.clear();
		scrollOrigin = null;
		Target last = editing;
		hovered = editing = null;
		if (last != null) InventoryActions.finish(last.session(), last.player());
	}

	/** A client-side snapshot only; neither a world block nor a server container is ever opened. */
	private static final class BoxPreview implements HubModal {
		private final HubScreen hub;
		private final Target source;
		private final NonNullList<ItemStack> contents = NonNullList.withSize(27, ItemStack.EMPTY);

		BoxPreview(HubScreen hub, Target source) {
			this.hub = hub;
			this.source = source;
			ItemContainerContents container = source.item().get(DataComponents.CONTAINER);
			if (container != null) container.copyInto(contents);
		}

		@Override public int width() { return 201; }
		@Override public int height() { return 102; }

		@Override public void tick() {
			if (!valid() && hub.isModal(this)) hub.closeModal();
		}

		private boolean valid() {
			return source.session().isPlayable() && source.session().player() == source.player()
				&& ItemStack.matches(source.item(), source.player().inventoryMenu.getSlot(source.slot()).getItem());
		}

		@Override public void draw(GuiGraphicsExtractor g, int x, int y, int w, int h) {
			hub.modalHeader(g, x, y, w, source.item().getHoverName().getString());
			if (!valid()) return;
			int left = x + (w - GRID) / 2;
			for (int i = 0; i < contents.size(); i++) {
				ItemStack stack = contents.get(i);
				int sx = left + i % 9 * SLOT, sy = y + 35 + i / 9 * SLOT;
				boolean over = hub.hovered(sx, sy, CELL, CELL);
				cell(g, source.player(), stack, i, sx, sy, false, over);
				if (over && !stack.isEmpty()) tooltip(hub, g, source.player(), stack);
			}
		}
	}
}
