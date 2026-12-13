package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.SessionInfoField;
import dev.twinly.TwinlyConfig;
import dev.twinly.session.Session;
import dev.twinly.session.SessionLoad;
import java.util.EnumSet;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * Shared compact layout for the disclosure and the nickname tooltip. Reads the displayed
 * Session, never the currently controlled player, without swapping the client world.
 */
final class SessionInfoView {
	private static final int LINE = 11, SLOT = 19, PADDING = 8;
	private static final EquipmentSlot[] ARMOR = {
		EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
	};
	private static final String UNKNOWN = "—";

	private final EnumSet<SessionInfoField> fields;
	private final int lineHeight;
	private final int metricHeight;
	private final int inventoryHeight;

	SessionInfoView(int width, boolean hover, boolean full) {
		TwinlyConfig config = TwinlyConfig.get();
		fields = SessionInfoField.selected(hover ? config.sessionTooltip : config.sessionDetails, full);
		lineHeight = hover ? LINE : 14;
		int rows = 0, metrics = 0;
		for (SessionInfoField field : fields) {
			if (field.slotRows == 0) metrics++;
			else rows += field.slotRows;
		}
		metricHeight = (metrics + 1) / 2 * lineHeight;
		inventoryHeight = hover ? rows * SLOT : SessionInventory.height(fields, width - 2 * PADDING);
	}

	int height() {
		return metricHeight + inventoryHeight + (metricHeight > 0 && inventoryHeight > 0 ? 4 : 0) + PADDING;
	}

	/** Persistent view shared by all rows, but every value is read from its own connection. */
	static final class Pins {
		private final EnumSet<SessionInfoField> fields;
		private final int columns, cellWidth;

		Pins(int width) {
			fields = SessionInfoField.pinned(TwinlyConfig.get().sessionPins);
			// Two typical pins fit even at minimum width. Wrap excess pins inside this row
			// rather than obscuring other sessions or hiding a pinned value behind an ellipsis.
			int available = width - 40;
			columns = Math.max(1, available / 96);
			cellWidth = available / columns;
		}

		int height() {
			return (fields.size() + columns - 1) / columns * LINE;
		}

		void draw(HubScreen hub, GuiGraphicsExtractor g, Session session, int x, int y) {
			var player = session.isPlayable() ? session.player() : null;
			SessionLoad.Sample sample = null;
			int index = 0, left = x + 34;
			for (SessionInfoField field : fields) {
				if (player != null && sample == null && needsLoad(field)) sample = session.loadMetrics();
				String value = player == null ? UNKNOWN : metric(hub, session, player, field, sample);
				String label = L10n.t(field.key + "_short");
				if (index % columns == 0) left = x + 34;
				int top = y + index / columns * LINE;
				float room = cellWidth - Gfx.width(value, Gfx.S, 7) - 12;
				String shown = Gfx.ellipsize(label, Gfx.R, 7, room);
				Gfx.textMid(g, shown, Gfx.R, 7, left, top + 4, Theme.TEXT_DIM);
				int valueX = left + Math.round(Gfx.width(shown, Gfx.R, 7)) + 3;
				Gfx.textMid(g, value, Gfx.S, 7, valueX, top + 4, Theme.TEXT);
				left = valueX + Math.round(Gfx.width(value, Gfx.S, 7)) + 9;
				index++;
			}
		}
	}

	private static boolean needsLoad(SessionInfoField field) {
		return switch (field) {
			case CPU, CHUNK_MEMORY, ALLOCATIONS, RECEIVED, SENT, BUFFER -> true;
			default -> false;
		};
	}

	private static void pin(HubScreen hub, GuiGraphicsExtractor g, SessionInfoField field, int x, int y) {
		var pins = TwinlyConfig.get().sessionPins;
		boolean on = pins.contains(field.name());
		if (on) Gfx.round(g, x, y, 12, 12, 3, Theme.ACCENT_SOFT);
		hub.iconButton(g, x, y, 12, on ? Icon.PINNED : Icon.PIN, on ? Theme.ACCENT_HI : Theme.TEXT_DIM,
			Theme.TEXT, L10n.t(on ? "twinly.info.unpin" : "twinly.info.pin"), () -> {
				field.togglePin(pins);
				TwinlyConfig.save();
			});
	}

	static void tooltip(HubScreen hub, GuiGraphicsExtractor g, Session session) {
		int w = Math.min(338, hub.uiW - 10);
		SessionInfoView view = new SessionInfoView(w, true, false);
		if (view.fields.isEmpty()) return;
		int h = view.height() + 18;
		int x = Math.clamp(hub.mouseX + 9, 4, hub.uiW - w - 4);
		int y = hub.mouseY + 11 + h <= hub.uiH - 4 ? hub.mouseY + 11 : Math.max(4, hub.mouseY - h - 7);
		Gfx.panel(g, x, y, w, h, 6, Theme.PANEL, 0x46FFFFFF);
		String title = session.name() + "  ·  " + session.serverAddress();
		Gfx.textMid(g, Gfx.ellipsize(title, Gfx.S, 8, w - 16), Gfx.S, 8, x + PADDING, y + 10, Theme.ACCENT_HI);
		view.draw(hub, g, session, x, y + 18, w, false);
	}

	void draw(HubScreen hub, GuiGraphicsExtractor g, Session session, int x, int y, int w, boolean interactive) {
		x += PADDING;
		y += 2;
		w -= PADDING * 2;
		int colWidth = (w - 14) / 2;
		int slotY = y + metricHeight + (metricHeight > 0 ? 4 : 0);
		LocalPlayer player = session.isPlayable() ? session.player() : null;
		SessionLoad.Sample load = null;
		int index = 0;
		for (SessionInfoField field : fields) {
			if (field.slotRows != 0) {
				if (!interactive) {
					previewSlots(g, player, field, x, slotY, w);
					slotY += field.slotRows * SLOT;
				}
				continue;
			}
			if (load == null && player != null && needsLoad(field)) load = session.loadMetrics();
			int left = x + index % 2 * (colWidth + 14);
			int top = y + index / 2 * lineHeight;
			int labelX = left + (interactive ? 14 : 0);
			int mid = top + lineHeight / 2;
			if (interactive && !hub.hasModal()) pin(hub, g, field, left, top + 1);
			String value = player == null ? UNKNOWN : metric(hub, session, player, field, load);
			float labelMax = left + colWidth - labelX - Gfx.width(value, Gfx.S, 7) - 5;
			String label = Gfx.ellipsize(L10n.t(field.key), Gfx.R, 7, labelMax);
			Gfx.textMid(g, label, Gfx.R, 7, labelX, mid, Theme.TEXT_DIM);
			Gfx.textRight(g, value, Gfx.S, 7, left + colWidth, mid, Theme.TEXT);
			if (interactive && !hub.hasModal() && hub.hovered(labelX, mid - 5,
					Math.round(Gfx.width(label, Gfx.R, 7)), 10)) {
				hub.tooltip(L10n.t(field.key + "_hint") + ": " + value);
			}
			index++;
		}
		// Always below both metric columns. The inventory owns centering, hit testing and tooltips.
		if (interactive && inventoryHeight > 0) SessionInventory.draw(hub, g, session, fields, x, slotY, w);
	}

	private static String metric(HubScreen hub, Session s, LocalPlayer p, SessionInfoField field, SessionLoad.@Nullable Sample load) {
		return switch (field) {
			case CPU -> load == null || load.cpuPercent() < 0 ? UNKNOWN : "≈" + AccountLoadDisplay.cpu(load);
			case CHUNK_MEMORY -> load == null ? UNKNOWN : "≈" + memory(load.chunkBytes());
			case ALLOCATIONS -> load == null ? UNKNOWN : AccountLoadDisplay.rate(load.allocatedBytesPerSecond());
			case RECEIVED -> load == null ? UNKNOWN : AccountLoadDisplay.rate(load.receivedBytesPerSecond());
			case SENT -> load == null ? UNKNOWN : AccountLoadDisplay.rate(load.sentBytesPerSecond());
			case TICK -> s.tickMicros() > 0 ? L10n.t("twinly.info.ms", AccountLoadDisplay.decimal(s.tickMicros() / 1000.0, 2)) : UNKNOWN;
			case FPS -> s.isActive() ? Integer.toString(hub.mc().getFps()) : UNKNOWN;
			case PACKETS -> Integer.toString(s.packetsPerSecond());
			case CHUNKS -> s.level() != null ? Integer.toString(s.level().getChunkSource().getLoadedChunksCount()) : UNKNOWN;
			case QUEUED -> Integer.toString(s.deferredChunks());
			case BUFFER -> load == null ? UNKNOWN : memory(load.bufferedBlockBytes());
			case PING -> s.ping() >= 0 ? L10n.t("twinly.info.ms", s.ping()) : UNKNOWN;
			case HEALTH -> health(p);
			case HUNGER -> p.getFoodData().getFoodLevel() + " / 20";
			case MOUNT -> p.getVehicle() instanceof LivingEntity mount && !mount.isRemoved()
				&& mount.level() == p.level() ? health(mount) : UNKNOWN;
			default -> throw new IllegalArgumentException("Not a metric: " + field);
		};
	}

	private static String memory(long bytes) {
		return L10n.t("twinly.info.mib", AccountLoadDisplay.mebibytes(bytes));
	}

	private static String health(LivingEntity entity) {
		float current = entity.getHealth(), max = entity.getMaxHealth();
		if (!Float.isFinite(current) || !Float.isFinite(max) || max <= 0 || current < 0) return UNKNOWN;
		return points(current) + " / " + points(max);
	}

	private static String points(float hp) {
		return hp == (int) hp ? Integer.toString((int) hp) : AccountLoadDisplay.decimal(hp, 1);
	}

	private static void previewSlots(GuiGraphicsExtractor g, @Nullable LocalPlayer player,
			SessionInfoField field, int x, int y, int w) {
		int left = x + w - SLOT * 9;
		String label = L10n.t(field.key);
		Gfx.textMid(g, Gfx.ellipsize(label, Gfx.R, 7, left - x - 3), Gfx.R, 7, x, y + 9, Theme.TEXT_DIM);
		if (player == null) {
			Gfx.textMid(g, UNKNOWN, Gfx.R, 7, left, y + 9, Theme.TEXT_DIM);
			return;
		}
		int slots = switch (field) {
			case ARMOR -> ARMOR.length;
			case OFFHAND -> 1;
			default -> field.slotRows * 9;
		};
		for (int i = 0; i < slots; i++) {
			ItemStack stack = switch (field) {
				case ARMOR -> player.getItemBySlot(ARMOR[i]);
				case OFFHAND -> player.getOffhandItem();
				case HOTBAR -> player.getInventory().getItem(i);
				case INVENTORY -> player.getInventory().getItem(9 + i);
				default -> throw new IllegalArgumentException("Not a slot grid: " + field);
			};
			int sx = left + i % 9 * SLOT, sy = y + i / 9 * SLOT;
			boolean selected = field == SessionInfoField.HOTBAR && player.getInventory().getSelectedSlot() == i;
			Gfx.panel(g, sx, sy, SLOT - 1, SLOT - 1, 2, Theme.FIELD,
				selected ? Theme.ACCENT_HI : 0x28FFFFFF);
			if (stack.isEmpty()) continue;
			// itemDecorations() consults the foreground player's cooldowns. Only draw this stack's count.
			g.item(player, stack, sx + 1, sy + 1, i);
			if (SessionDecorations.shulker(g, player, stack, sx + 1, sy + 1)) continue;
			if (stack.getCount() > 1) {
				String count = Integer.toString(stack.getCount());
				Gfx.textRight(g, count, Gfx.S, 7, sx + 18, sy + 14, 0xFF000000);
				Gfx.textRight(g, count, Gfx.S, 7, sx + 17, sy + 13, Theme.TEXT);
			}
		}
	}
}
