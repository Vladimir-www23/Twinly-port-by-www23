package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.SessionInfoField;
import dev.twinly.TwinlyConfig;
import dev.twinly.session.Session;
import dev.twinly.session.SessionLoad;
import java.util.EnumSet;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.jspecify.annotations.Nullable;

/**
 * Compact metrics below the name and the separate expanded view. Reads the displayed
 * Session, never the currently controlled player, without swapping the client world.
 */
final class SessionInfoView {
	private static final int LINE = 11, DETAIL_LINE = 14, PADDING = 8;
	private static final String UNKNOWN = "—";

	private final EnumSet<SessionInfoField> fields;
	private final int metricHeight;
	private final int inventoryHeight;

	SessionInfoView(int width, boolean full) {
		fields = SessionInfoField.selected(TwinlyConfig.get().sessionDetails, full);
		int metrics = 0;
		for (SessionInfoField field : fields) {
			if (field.slotRows == 0) metrics++;
		}
		metricHeight = (metrics + 1) / 2 * DETAIL_LINE;
		inventoryHeight = SessionInventory.height(fields, width - 2 * PADDING);
	}

	int height() {
		return metricHeight + inventoryHeight + (metricHeight > 0 && inventoryHeight > 0 ? 4 : 0) + PADDING;
	}

	/** Persistent view shared by all rows, but every value is read from its own connection. */
	static final class Pins {
		private static final int INSET = 55; // Same left edge as the name, after the face.
		private final EnumSet<SessionInfoField> fields;
		private final int columns, cellWidth;

		Pins(int width) {
			fields = SessionInfoField.pinned(TwinlyConfig.get().sessionTooltip);
			// Two typical pins fit even at minimum width. Wrap excess pins inside this row
			// rather than obscuring other sessions or hiding a pinned value behind an ellipsis.
			int available = width - INSET - 6;
			columns = Math.max(1, Math.min(fields.size(), available / 87));
			cellWidth = available / columns;
		}

		int height() {
			return (fields.size() + columns - 1) / columns * LINE;
		}

		void draw(HubScreen hub, GuiGraphicsExtractor g, Session session, int x, int y) {
			var player = session.isPlayable() ? session.player() : null;
			SessionLoad.Sample sample = null;
			int index = 0, left = x + INSET;
			for (SessionInfoField field : fields) {
				if (player != null && sample == null && needsLoad(field)) sample = session.loadMetrics();
				String value = player == null ? UNKNOWN : metric(hub, session, player, field, sample);
				String label = L10n.t(field.key + "_short");
				if (index % columns == 0) left = x + INSET;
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
		var pins = TwinlyConfig.get().sessionTooltip;
		boolean on = pins.contains(field.name());
		if (on) Gfx.round(g, x, y, 12, 12, 3, Theme.ACCENT_SOFT);
		hub.iconButton(g, x, y, 12, on ? Icon.PINNED : Icon.PIN, on ? Theme.ACCENT_HI : Theme.TEXT_DIM,
			Theme.TEXT, L10n.t(on ? "twinly.info.unpin" : "twinly.info.pin"), () -> {
				field.togglePin(pins);
				TwinlyConfig.save();
			});
	}

	void draw(HubScreen hub, GuiGraphicsExtractor g, Session session, int x, int y, int w) {
		x += PADDING;
		y += 2;
		w -= PADDING * 2;
		int colWidth = (w - 14) / 2;
		int slotY = y + metricHeight + (metricHeight > 0 ? 4 : 0);
		LocalPlayer player = session.isPlayable() ? session.player() : null;
		SessionLoad.Sample load = null;
		int index = 0;
		for (SessionInfoField field : fields) {
			if (field.slotRows != 0) continue;
			if (load == null && player != null && needsLoad(field)) load = session.loadMetrics();
			int left = x + index % 2 * (colWidth + 14);
			int top = y + index / 2 * DETAIL_LINE;
			int labelX = left + 14;
			int mid = top + DETAIL_LINE / 2;
			if (!hub.hasModal()) pin(hub, g, field, left, top + 1);
			String value = player == null ? UNKNOWN : metric(hub, session, player, field, load);
			float labelMax = left + colWidth - labelX - Gfx.width(value, Gfx.S, 7) - 5;
			String label = Gfx.ellipsize(L10n.t(field.key), Gfx.R, 7, labelMax);
			Gfx.textMid(g, label, Gfx.R, 7, labelX, mid, Theme.TEXT_DIM);
			Gfx.textRight(g, value, Gfx.S, 7, left + colWidth, mid, Theme.TEXT);
			if (!hub.hasModal() && hub.hovered(labelX, mid - 5,
					Math.round(Gfx.width(label, Gfx.R, 7)), 10)) {
				hub.tooltip(L10n.t(field.key + "_hint") + ": " + value);
			}
			index++;
		}
		// Always below both metric columns. The inventory owns centering, hit testing and tooltips.
		if (inventoryHeight > 0) SessionInventory.draw(hub, g, session, fields, x, slotY, w);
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
			case PING -> Gfx.pingLabel(s.ping()); // One snapshot: the RTT can expire between two reads.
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
}
