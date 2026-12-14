package dev.twinly.ui;

import dev.twinly.session.InventoryActions;
import dev.twinly.session.InventoryActions.Target;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * The hub isn't a container screen. Reuse vanilla's server-reconciled clicks on the selected
 * menu only. No synthetic mouse events, global screen switch, local stack edits or deferred jobs.
 */
final class SessionTransfers {
	private SessionTransfers() {}

	static boolean inGrid(int id) {
		return id >= InventoryMenu.CRAFT_SLOT_START && id < InventoryMenu.CRAFT_SLOT_END;
	}

	static boolean supported(int id) {
		return inGrid(id) || (id >= InventoryMenu.INV_SLOT_START && id < InventoryMenu.USE_ROW_SLOT_END);
	}

	static boolean ready(Target target) {
		return supported(target.slot()) && target.carried().isEmpty() && !target.item().isEmpty()
			&& InventoryActions.available(target.session(), target.player()) && target.current();
	}

	private static boolean accepts(Slot slot, ItemStack item) {
		ItemStack here = slot.getItem();
		return slot.isActive() && slot.mayPlace(item) && here.getCount() < slot.getMaxStackSize(item)
			&& (here.isEmpty() || ItemStack.isSameItemSameComponents(here, item));
	}

	private static int counterpart(Target target, boolean push, boolean reverseSearch, boolean hotbar) {
		InventoryMenu menu = target.player().inventoryMenu;
		boolean grid = inGrid(target.slot());
		int first = grid ? InventoryMenu.INV_SLOT_START : InventoryMenu.CRAFT_SLOT_START;
		int end = grid ? (hotbar ? InventoryMenu.USE_ROW_SLOT_END : InventoryMenu.INV_SLOT_END) : InventoryMenu.CRAFT_SLOT_END;
		int empty = -1;
		for (int i = first; i < end; i++) {
			// Mouse Tweaks applies WheelSearchOrder when pulling; pushing merges before using an empty slot.
			int id = !push && reverseSearch ? end - 1 - (i - first) : i;
			Slot other = menu.getSlot(id);
			if (!other.isActive()) continue;
			if (push) {
				if (!accepts(other, target.item())) continue;
				if (other.hasItem()) return id;
				if (empty < 0) empty = id;
			} else if (other.mayPickup(target.player()) && other.hasItem()
					&& ItemStack.isSameItemSameComponents(target.item(), other.getItem())) {
				return id;
			}
		}
		return empty;
	}

	private static Target at(Target owner, int slot) {
		return Target.capture(owner.session(), owner.player(), slot);
	}

	/** One physical wheel notch or one configured single-transfer click. */
	static boolean moveOne(Target target, boolean push, boolean reverseSearch, boolean hotbar) {
		if (!ready(target)) return false;
		var menu = target.player().inventoryMenu;
		int other = counterpart(target, push, reverseSearch, hotbar);
		if (other < 0) return false;
		int from = push ? target.slot() : other, to = push ? other : target.slot();
		Slot source = menu.getSlot(from), destination = menu.getSlot(to);
		if (!source.mayPickup(target.player()) || !source.mayPlace(source.getItem())
				|| !accepts(destination, source.getItem())) return false;
		Target take = at(target, from);
		ItemStack original = take.item();
		ItemStack before = destination.getItem().copy();
		// Each step rechecks the owner, connection, menu and current transaction state inside Target.submit.
		if (!take.submit(ContainerInput.PICKUP, 0)) return false;
		if (!source.hasItem() && ItemStack.matches(menu.getCarried(), original)
				&& ItemStack.matches(before, destination.getItem()) && accepts(destination, original)) {
			at(target, to).submit(ContainerInput.PICKUP, original.getCount() == 1 ? 0 : 1);
		}
		ItemStack cursor = menu.getCarried();
		if (!cursor.isEmpty() && !source.hasItem() && ItemStack.isSameItemSameComponents(cursor, original)
				&& accepts(source, cursor)) {
			at(target, from).submit(ContainerInput.PICKUP, 0);
		}
		return menu.getCarried().isEmpty() && source.getItem().getCount() == original.getCount() - 1
			&& destination.getItem().getCount() == before.getCount() + 1;
	}
}
