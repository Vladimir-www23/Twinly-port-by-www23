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
	private final int columns;
	private final int metricHeight;
	private final int slotRows;

	SessionInfoView(int width, boolean hover, boolean full) {
		TwinlyConfig config = TwinlyConfig.get();
		fields = SessionInfoField.selected(hover ? config.sessionTooltip : config.sessionDetails, full);
		columns = width >= 280 ? 2 : 1;
		int rows = 0, metrics = 0;
		for (SessionInfoField field : fields) {
			if (field.slotRows == 0) metrics++;
			else rows += field.slotRows;
		}
		metricHeight = (metrics + columns - 1) / columns * LINE;
		slotRows = rows;
	}

	int height() {
		return metricHeight + slotRows * SLOT + (metricHeight > 0 && slotRows > 0 ? 4 : 0) + PADDING;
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
		int colWidth = (w - (columns - 1) * 14) / columns;
		int slotY = y + metricHeight + (metricHeight > 0 ? 4 : 0);
		LocalPlayer player = session.isPlayable() ? session.player() : null;
		SessionLoad.Sample load = null;
		int index = 0;
		for (SessionInfoField field : fields) {
			if (field.slotRows != 0) {
				slots(hub, g, player, field, x, slotY, w, interactive);
				slotY += field.slotRows * SLOT;
				continue;
			}
			if (load == null && player != null && switch (field) {
				case CPU, CHUNK_MEMORY, ALLOCATIONS, RECEIVED, SENT, BUFFER -> true;
				default -> false;
			}) load = session.loadMetrics();
			int left = x + index % columns * (colWidth + 14);
			int top = y + index / columns * LINE;
			String label = L10n.t(field.key);
			String value = player == null ? UNKNOWN : metric(hub, session, player, field, load);
			float labelMax = colWidth - Gfx.width(value, Gfx.S, 7) - 5;
			Gfx.textMid(g, Gfx.ellipsize(label, Gfx.R, 7, labelMax), Gfx.R, 7, left, top + 5, Theme.TEXT_DIM);
			Gfx.textRight(g, value, Gfx.S, 7, left + colWidth, top + 5, Theme.TEXT);
			if (interactive && !hub.hasModal() && hub.hovered(left, top, colWidth, LINE)) {
				String hint = switch (field) {
					case CPU, CHUNK_MEMORY, ALLOCATIONS, RECEIVED, SENT, FPS, MOUNT -> L10n.t(field.key + "_hint");
					default -> label;
				};
				hub.tooltip(hint + ": " + value);
			}
			index++;
		}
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

	private static void slots(HubScreen hub, GuiGraphicsExtractor g, @Nullable LocalPlayer player,
			SessionInfoField field, int x, int y, int w, boolean interactive) {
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
			boolean hover = interactive && !hub.hasModal() && hub.hovered(sx, sy, SLOT - 1, SLOT - 1);
			Gfx.panel(g, sx, sy, SLOT - 1, SLOT - 1, 2, hover ? Theme.CONTROL_HOVER : Theme.FIELD,
				selected ? Theme.ACCENT_HI : 0x28FFFFFF);
			if (stack.isEmpty()) continue;
			// itemDecorations() consults the foreground player's cooldowns. Only draw this stack's count.
			g.item(player, stack, sx + 1, sy + 1, i);
			if (stack.getCount() > 1) {
				String count = Integer.toString(stack.getCount());
				Gfx.textRight(g, count, Gfx.S, 7, sx + 18, sy + 14, 0xFF000000);
				Gfx.textRight(g, count, Gfx.S, 7, sx + 17, sy + 13, Theme.TEXT);
			}
			if (hover) hub.tooltip(stack.getHoverName().getString() + " × " + stack.getCount());
		}
	}
}
