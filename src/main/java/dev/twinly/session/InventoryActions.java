package dev.twinly.session;

import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Scoped, manual controls for the selected player's own survival menu only.
 * A session id or a slot number alone is not an authority to act: a reconfiguration,
 * a respawn, a new container or a switch can invalidate a click between frames.
 */
public final class InventoryActions {
	private InventoryActions() {}

	public static boolean available(Session session, LocalPlayer player) {
		Minecraft mc = Minecraft.getInstance();
		if (!mc.isSameThread() || session.closed || session.reconfiguring || session.pendingScreen() != null
				|| !session.isPlayable() || session.player() != player || !player.isAlive()
				|| player.isRemoved() || player.isSpectator() || player.level() != session.level()) return false;
		// The active player's saved context is cleared on switch. Only the live client owns it.
		boolean active = session.isActive();
		if (SessionManager.inBackground() && SessionManager.current() != session) return false;
		if (active && (SessionManager.inBackground() || mc.player != player || mc.getConnection() != player.connection)) return false;
		var mode = active ? mc.gameMode : session.ctx.gameMode;
		ClientPacketListener listener = player.connection;
		return session.listener() == listener && listener.getConnection() == session.connection
			&& listener.isAcceptingMessages() && listener.hasClientLoaded()
			&& SessionManager.byConnection(session.connection) == session
			&& mode != null && mode.connection == listener
			&& player.containerMenu == player.inventoryMenu
			&& player.inventoryMenu.containerId == InventoryMenu.CONTAINER_ID
			&& player.inventoryMenu.stillValid(player);
	}

	/** A single rendered slot. Copies are used only as stale-input guards, never as inventory state. */
	public record Target(Session session, LocalPlayer player, int slot, int state, ItemStack item, ItemStack carried, boolean active) {
		public static Target capture(Session session, LocalPlayer player, int slot) {
			InventoryMenu menu = player.inventoryMenu;
			return new Target(session, player, slot, menu.getStateId(),
				menu.getSlot(slot).getItem().copy(), menu.getCarried().copy(), session.isActive());
		}

		public boolean current() {
			InventoryMenu menu = player.inventoryMenu;
			return session.isActive() == active && session.isPlayable() && session.player() == player
				&& slot >= 0 && slot <= InventoryMenu.SHIELD_SLOT
				&& slot < menu.slots.size() && menu.getSlot(slot).isActive() && menu.getStateId() == state
				&& ItemStack.matches(item, menu.getSlot(slot).getItem())
				&& ItemStack.matches(carried, menu.getCarried());
		}

		/** True means handed to vanilla, not a server receipt. Its normal prediction/reconciliation applies. */
		public boolean submit(ContainerInput input, int button) {
			if (SessionManager.inBackground() || !available(session, player) || !current()) return false;
			Slot target = player.inventoryMenu.getSlot(slot);
			if (input == ContainerInput.SWAP) {
				if (!carried.isEmpty() || (!Inventory.isHotbarSlot(button) && button != Inventory.SLOT_OFFHAND)) return false;
				int other = button == Inventory.SLOT_OFFHAND ? InventoryMenu.SHIELD_SLOT : InventoryMenu.USE_ROW_SLOT_START + button;
				if (slot == other || (!item.isEmpty() && !target.mayPickup(player))) return false;
				ItemStack incoming = player.inventoryMenu.getSlot(other).getItem();
				if (incoming.isEmpty() ? item.isEmpty() : !target.mayPlace(incoming)) return false;
			} else {
				if (button != 0 && button != 1) return false;
				if (input == ContainerInput.THROW || input == ContainerInput.QUICK_MOVE) {
					if (!carried.isEmpty() || item.isEmpty() || !target.mayPickup(player)
							|| (input == ContainerInput.THROW && !player.canDropItems())) return false;
				} else if (input != ContainerInput.PICKUP || (carried.isEmpty() && item.isEmpty())) return false;
			}
			boolean[] submitted = {false};
			SessionManager.runIn(session, () -> {
				Minecraft mc = Minecraft.getInstance();
				if (!inTargetContext(mc, session, player) || !current()) return;
				// Same entry point as AbstractContainerScreen, including server-owned recipe results.
				mc.gameMode.handleContainerInput(player.inventoryMenu.containerId, slot, button, input, player);
				submitted[0] = true;
			});
			return submitted[0];
		}
	}

	/**
	 * One physical drag. No menu input is sent until release. The entire selection must still
	 * match the rendered player, menu version, cursor and slot contents before starting vanilla's
	 * three-phase transaction; never leave a QUICK_CRAFT open between ticks or across sessions.
	 */
	public static final class Distribution {
		private final Target start;
		private final int type;
		private final Map<Integer, Target> slots = new LinkedHashMap<>();

		public Distribution(Target start, boolean right) {
			this.start = start;
			type = right ? AbstractContainerMenu.QUICKCRAFT_TYPE_GREEDY : AbstractContainerMenu.QUICKCRAFT_TYPE_CHARITABLE;
			include(start);
		}

		private boolean eligible(Target target) {
			if (target.session != start.session || target.player != start.player || !target.current()) return false;
			InventoryMenu menu = start.player.inventoryMenu;
			Slot slot = menu.getSlot(target.slot);
			return AbstractContainerMenu.canItemQuickReplace(slot, start.carried, true)
				&& target.item.getCount() < slot.getMaxStackSize(start.carried)
				&& slot.mayPlace(start.carried) && menu.canDragTo(slot);
		}

		public void include(Target target) {
			if (slots.size() < start.carried.getCount() && !slots.containsKey(target.slot) && eligible(target)) {
				slots.put(target.slot, target);
			}
		}

		public boolean current() {
			return !start.carried.isEmpty() && start.current() && available(start.session, start.player)
				&& slots.values().stream().allMatch(this::eligible);
		}

		private int added(Target t) {
			int perSlot = AbstractContainerMenu.getQuickCraftPlaceCount(slots.size(), type, start.carried);
			int limit = start.player.inventoryMenu.getSlot(t.slot).getMaxStackSize(start.carried);
			return Math.min(perSlot, limit - t.item.getCount());
		}

		public ItemStack preview(LocalPlayer player, int index, ItemStack original) {
			Target t = slots.get(index);
			if (player != start.player || t == null || slots.size() < 2) return original;
			return start.carried.copyWithCount(t.item.getCount() + added(t));
		}

		public ItemStack remainder() {
			if (slots.size() < 2) return start.carried;
			int count = start.carried.getCount();
			for (Target t : slots.values()) count -= added(t);
			return start.carried.copyWithCount(count);
		}

		public void release(int releasedSlot) {
			if (SessionManager.inBackground() || !current()) return;
			if (slots.size() < 2) {
				// A regular click (including swapping unlike items) remains a regular click.
				Target single = slots.isEmpty() ? start : slots.values().iterator().next();
				if (releasedSlot == single.slot || (releasedSlot >= 0 && !slots.isEmpty() && start.carried.getCount() == 1)) {
					single.submit(ContainerInput.PICKUP, type);
				}
				return;
			}
			SessionManager.runIn(start.session, () -> {
				Minecraft mc = Minecraft.getInstance();
				if (!inTargetContext(mc, start.session, start.player) || !current()) return;
				send(mc, AbstractContainerMenu.SLOT_CLICKED_OUTSIDE, AbstractContainerMenu.QUICKCRAFT_HEADER_START);
				for (int index : slots.keySet()) send(mc, index, AbstractContainerMenu.QUICKCRAFT_HEADER_CONTINUE);
				send(mc, AbstractContainerMenu.SLOT_CLICKED_OUTSIDE, AbstractContainerMenu.QUICKCRAFT_HEADER_END);
			});
		}

		private void send(Minecraft mc, int slot, int phase) {
			mc.gameMode.handleContainerInput(start.player.inventoryMenu.containerId, slot,
				AbstractContainerMenu.getQuickcraftMask(phase, type), ContainerInput.QUICK_CRAFT, start.player);
		}
	}

	private static boolean inTargetContext(Minecraft mc, Session session, LocalPlayer player) {
		// runIn executes inline for the foreground and temporarily applies the selected context otherwise.
		boolean scoped = session.isActive() ? !SessionManager.inBackground()
			: SessionManager.current() == session && mc.gameMode == session.ctx.gameMode;
		return scoped && mc.player == player && mc.level == player.level()
			&& mc.getConnection() == player.connection && available(session, player);
	}

	/** Let the server return any held stack or ingredients as on closing the vanilla inventory. */
	public static void finish(Session session, LocalPlayer player) {
		if (SessionManager.inBackground() || !available(session, player)) return;
		InventoryMenu menu = player.inventoryMenu;
		if (menu.getCarried().isEmpty() && menu.getCraftSlots().isEmpty()) return;
		SessionManager.runIn(session, () -> {
			if (!inTargetContext(Minecraft.getInstance(), session, player)) return;
			if (session.isActive()) {
				// LocalPlayer.closeContainer would also dismiss the hub (even while changing tabs).
				// The inventory menu is already current, so only send vanilla's close and let it reconcile.
				player.connection.send(new ServerboundContainerClosePacket(menu.containerId));
			} else {
				player.closeContainer();
			}
			menu.removed(player);
		});
	}
}
