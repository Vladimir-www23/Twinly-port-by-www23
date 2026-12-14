package dev.twinly.ui;

import com.google.gson.Gson;
import dev.twinly.PingThresholds;
import dev.twinly.SessionInfoField;
import dev.twinly.TwinlyConfig;
import dev.twinly.UiScale;
import dev.twinly.TwinlyConfig.HudAlignment;
import java.util.Arrays;

/** Standalone CPU-only checks, no game window, network or user config. */
public final class HudLayoutTest {
	private static void check(boolean value, String description) {
		if (!value) throw new AssertionError(description);
	}

	private static void checkOverlay(UiScale scale, int w, int h, int width, int height) {
		float previous = 0;
		for (int pct = 1; pct <= 100; pct++) {
			float value = scale.pixels(pct);
			check(previous < value && scale.percent(value) == pct, "overlay slider round-trip at " + pct);
			check((int) (w / value) >= width && (int) (h / value) >= height, "overlay clipping");
			previous = value;
		}
	}

	private static void notificationLayout() {
		Gson gson = new Gson();
		TwinlyConfig c = gson.fromJson("{\"notificationScalePercent\":57}", TwinlyConfig.class);
		check(c.notificationX == 1 && c.notificationY == 1 && c.notificationSeconds == 5 &&
			c.notificationAlignment == HudAlignment.LEFT && c.notificationScalePercent == 57, "legacy toast settings");
		for (int sw : new int[] {220, 320, 640, 1920}) for (int sh : new int[] {230, 240, 360, 1080}) {
			for (int h : new int[] {22, 31, 40}) {
				c.resetNotificationPosition();
				var original = NotificationLayout.at(c, sw, sh, h);
				check(original.x() == sw - 204 && original.y() == sh - 8 - h, "legacy toast anchor");
				for (int i = 0; i <= 100; i++) {
					c.notificationX = i / 100f;
					c.notificationY = 1 - c.notificationX;
					var b = NotificationLayout.at(c, sw, sh, h);
					NotificationLayout.place(c, sw, sh, b.x(), b.y(), h);
					check(b.equals(NotificationLayout.at(c, sw, sh, h)), "toast drag round-trip");
					boolean down = c.notificationY < 0.5f;
					int total = h + 3 * (40 + NotificationLayout.GAP);
					int top = b.firstY(down, total, sh) - (down ? 0 : total - h);
					check(b.x() >= 8 && b.x() + b.width() <= sw - 8 && top >= 8 && top + total <= sh - 8,
						"four notifications fit " + sw + "x" + sh);
				}
			}
		}
		c.notificationX = Float.NaN;
		c.notificationY = -9;
		c.notificationSeconds = 7200;
		c.notificationAlignment = null;
		c.normalizeNotifications();
		check(c.notificationX == 1 && c.notificationY == 0 && c.notificationSeconds == 30 &&
			c.notificationAlignment == HudAlignment.LEFT, "toast bounds");
		c.notificationSeconds = 0;
		c.normalizeNotifications();
		check(c.notificationSeconds == 1 && c.notificationScalePercent == 57, "toast minimum duration");
		for (HudAlignment alignment : HudAlignment.values()) {
			c.notificationAlignment = alignment;
			var saved = gson.fromJson(gson.toJson(c), TwinlyConfig.class);
			check(saved.notificationAlignment == alignment && saved.notificationSeconds == 1 &&
				saved.notificationY == 0 && saved.notificationScalePercent == 57, "toast persisted independently");
		}
		System.out.println("TWINLY_TOAST_LAYOUT_PASS 4848 placements, four-card stacks, defaults, persistence, bounds");
	}

	public static void main(String[] args) {
		notificationLayout();
		for (int width : new int[] {48, 73, 116}) {
			int last = 1;
			for (int q = -20; q <= width * 4 + 20; q++) {
				int current = PercentControl.valueAt(37 + q / 4.0, 37, width);
				check(current >= last && current <= 100, "scale preview is monotone and clamped");
				if (q <= 0) check(current == 1, "left drag boundary");
				if (q == width * 2) check(current == 51, "midpoint");
				if (q >= width * 4) check(current == 100, "right drag boundary");
				last = current;
			}
		}
		for (int i = 0; i < 1000; i++) {
			int expected = i >= 1 && i <= 100 ? i : -1;
			check(PercentControl.Slider.exact(Integer.toString(i)) == expected, "exact interface scale");
		}
		for (String bad : new String[] {"", "-1", "1000", "1.5", "a", "1e2"}) {
			check(PercentControl.Slider.exact(bad) < 0, "invalid interface scale");
		}
		int ranges = 0;
		for (int[] display : new int[][] {{320, 240}, {854, 480}, {1366, 768}, {1920, 1080}, {2560, 1440}, {3840, 2160}}) {
			for (int gui = 1; gui <= 6; gui++) {
				for (int[] box : new int[][] {{320, 240}, {220, 230}, {152, 115}, {565, 420}}) {
					var range = UiScale.fit(display[0], display[1], box[0], box[1], gui);
					check((int) (display[0] / range.max()) >= box[0] && (int) (display[1] / range.max()) >= box[1],
							"100% must fit even with integer layout units");
					float previous = 0;
					for (int pct = 1; pct <= 100; pct++) {
						float size = range.pixels(pct);
						check(size > previous && range.percent(size) == pct, "no dead zone: " + pct);
						previous = size;
					}
					check(range.pixels(1) == range.min() && range.pixels(100) == range.max(), "reachable endpoints");
					ranges++;
				}
			}
		}
		int overlayRanges = 0;
		for (int[] display : new int[][] {{320, 240}, {854, 480}, {1366, 768}, {1920, 1080},
				{2560, 1440}, {3440, 1440}, {3840, 2160}, {1080, 1920}}) {
			for (int gui = 1; gui <= 6; gui++) {
				int w = display[0], h = display[1];
				checkOverlay(UiScale.notifications(w, h, gui), w, h, 220, 230);
				overlayRanges++;
				for (int[] box : new int[][] {{140, 103}, {150, 67}, {205, 67}, {260, 356}, {730, 214}}) {
					var scale = UiScale.accounts(w, h, box[0], box[1], gui);
					checkOverlay(scale, w, h, box[0] + 12, box[1] + 12);
					overlayRanges++;
				}
			}
		}
		for (int gui = 2; gui <= 6; gui++) {
			var cards = UiScale.notifications(1920, 1080, gui);
			check(cards.min() == 1f && cards.max() == 2.5f, "notification size range");
			var oldCards = UiScale.fit(1920, 1080, 220, 230, gui);
			check(cards.min() < oldCards.min() && cards.max() < oldCards.max(), "smaller notifications");
			for (int width : new int[] {140, 150, 159, 205, 208, 240}) {
				var panel = UiScale.accounts(1920, 1080, width, 103, gui);
				var oldPanel = UiScale.fit(1920, 1080, width + 12, 115, gui);
				check(panel.min() < oldPanel.min() && panel.max() < oldPanel.max(), "smaller panel");
				check(width * panel.min() >= 200 && width * panel.min() <= 240, "compact panel");
				check(width * panel.max() >= 450 && width * panel.max() <= 550, "bounded panel");
			}
		}
		System.out.println("OVERLAY_RANGES_PASS " + overlayRanges + " x 100 steps, bounds and physical sizes");

		var menu = UiScale.fit(1920, 1080, 320, 240, 3);
		var toast = UiScale.fit(1920, 1080, 220, 230, 3);
		var hud = UiScale.fit(1920, 1080, 160, 108, 3);
		Gson json = new Gson();
		for (int pct : new int[] {0, 50, 100, 135, 400}) {
			TwinlyConfig oldScale = json.fromJson("{\"hubScalePercent\":125,\"notificationScalePercent\":75,\"hudScalePercent\":" + pct + "}", TwinlyConfig.class);
			check(oldScale.needsScaleMigration(), "legacy scale not detected");
			oldScale.migrateScales(3, menu, toast, hud);
			check(oldScale.hubScalePercent == menu.percent(3.75f), "old menu size");
			check(oldScale.notificationScalePercent == toast.percent(2.25f), "old notification size");
			float formerly = pct <= 100 ? 0.2f + 2.8f * pct / 100 : 3f + 7f * (pct - 100) / 300;
			check(oldScale.hudScalePercent() == hud.percent(formerly), "old HUD curve");
			TwinlyConfig reload = json.fromJson(json.toJson(oldScale), TwinlyConfig.class);
			reload.migrateScales(2, toast, hud, menu);
			check(!reload.needsScaleMigration() && reload.hubScalePercent == oldScale.hubScalePercent
				&& reload.notificationScalePercent == oldScale.notificationScalePercent
				&& reload.hudScalePercent() == oldScale.hudScalePercent(), "no repeated conversion on resize/restart");
		}
		TwinlyConfig integerScale = json.fromJson("{\"hudScale\":4}", TwinlyConfig.class);
		integerScale.migrateScales(3, menu, toast, hud);
		check(integerScale.hudScalePercent() == hud.percent(4), "pre-percentage HUD upgrade");
		System.out.println("SCALE_RANGES_PASS " + ranges + " x 100 steps, migration, numeric entry and drag bounds");
		TwinlyConfig c = new Gson().fromJson("{\"hudAlignment\":\"JUSTIFIED\"}", TwinlyConfig.class);
		check(c.hudAlignment == HudAlignment.JUSTIFIED, "old alignment migrated");
		check(Arrays.equals(c.pingThresholds(), PingThresholds.defaults()), "default ranges for old config");
		check(c.pingBars(-1) == 0 && c.pingBars(0) == 5 && c.pingBars(50) == 5 && c.pingBars(51) == 4, "first range");
		int[] custom = {0, 49, 100, 401};
		c.setPingThresholds(custom);
		custom[0] = 20;
		c.pingThresholds()[1] = 70;
		check(c.pingBars(0) == 5 && c.pingBars(1) == 4 && c.pingBars(49) == 4 && c.pingBars(50) == 3, "no alias");
		check(c.pingBars(100) == 3 && c.pingBars(101) == 2 && c.pingBars(401) == 2 && c.pingBars(402) == 1, "boundaries");
		check(c.pingBars(Integer.MAX_VALUE) == 1, "no overflow");
		check(!PingThresholds.valid(null) && !PingThresholds.valid(new int[] {1, 2, 3}), "missing limit");
		for (int[] invalid : new int[][] {{-1, 2, 3, 4}, {1, 1, 2, 3}, {10, 4, 8, 9}, {1, 2, 3, 100_000}}) {
			check(!PingThresholds.valid(invalid), "invalid range " + Arrays.toString(invalid));
		}
		// The new HUD column binds directly to the 1.1.0 keys, even for mixed true/false data.
		Gson gson = new Gson();
		TwinlyConfig old = gson.fromJson("{\"hudCpu\":true,\"hudChunks\":false,\"hudHealth\":true,\"hudFood\":false}", TwinlyConfig.class);
		check(HudMetrics.option(SessionInfoField.CPU).selected.test(old), "old CPU setting");
		check(!HudMetrics.option(SessionInfoField.CHUNKS).selected.test(old), "old chunks setting");
		check(HudMetrics.option(SessionInfoField.HEALTH).selected.test(old), "old health setting");
		check(!HudMetrics.option(SessionInfoField.HUNGER).selected.test(old), "old hunger setting");
		check(!old.hudAllocations && !old.hudChunkMemory && !old.hudPackets, "new fields opt-in");
		for (SessionInfoField field : SessionInfoField.values()) {
			var option = HudMetrics.option(field);
			boolean supported = switch (field) {
				case CPU, CHUNKS, HEALTH, HUNGER, ALLOCATIONS, CHUNK_MEMORY, PACKETS -> true;
				default -> false;
			};
			check((option != null) == supported, "HUD whitelist: " + field);
			if (option != null) {
				boolean start = option.selected.test(old);
				option.set.accept(old, !start);
				TwinlyConfig saved = gson.fromJson(gson.toJson(old), TwinlyConfig.class);
				check(option.selected.test(saved) == !start, "HUD persisted: " + field);
				check(saved.sessionPins.equals(SessionInfoField.defaultPins()), "HUD must not pin " + field);
				check(saved.sessionTooltip.equals(SessionInfoField.defaults(true)), "HUD independent of hover");
				check(saved.sessionDetails.equals(SessionInfoField.defaults(false)), "HUD independent of details");
			}
		}
		int checks = 0;
		for (HudAlignment alignment : HudAlignment.values()) {
			c.hudAlignment = alignment;
			for (int flags = 0; flags < 512; flags++) {
				c.hudCpu = (flags & 1) != 0;
				c.hudChunks = (flags & 2) != 0;
				c.hudHealth = (flags & 4) != 0;
				c.hudFood = (flags & 8) != 0;
				c.hudHorizontal = (flags & 16) != 0;
				c.hudHints = (flags & 32) != 0;
				c.hudChunkMemory = (flags & 64) != 0;
				c.hudAllocations = (flags & 128) != 0;
				c.hudPackets = (flags & 256) != 0;
				for (int live : new int[] {0, 1, 2, 3, 5, 7, 8, 9, 10, 20}) {
					check(HudLayout.of(c, live, true).equals(HudLayout.of(c, 2, false)), "fixed, realistic preview");
					var layout = HudLayout.of(c, live, false);
					check(layout.slots() == Math.min(live, 9), "hotkey limit");
					check(layout.cellWidth() >= HudMetrics.width(c, false) + (layout.stacked() ? 75 : 150), "primary extras fit");
					if (HudMetrics.width(c, true) > 0) {
						check(layout.cellWidth() >= HudMetrics.width(c, true) + 16, "secondary extras fit");
						check(layout.cellHeight() >= 16 + HudMetrics.SECOND_LINE, "secondary baseline fits");
					}
					if (live >= 2) check((layout.columns() >= 2) == c.hudHorizontal, "horizontal panel keeps two columns");
					check(layout.stacked() == (alignment == HudAlignment.CENTER || alignment == HudAlignment.JUSTIFIED),
						"name above ping");
					for (int i = 0; i < layout.slots(); i++) {
						int x = layout.columnX(i);
						int y = layout.rowY(i);
						check(x >= 0 && x + layout.widthAt(i) <= layout.width(), "cell inside width");
						check(y >= HudLayout.HEADER && y + layout.cellHeight() <= layout.height() - 3, "cell inside height");
						if (i > 0) check(layout.columnX(i - 1) + layout.widthAt(i - 1) <= x
							|| layout.rowY(i - 1) + layout.cellHeight() <= y, "cells overlap");
					}
					checks++;
				}
			}
		}
		check(Theme.Palette.values().length == 6, "theme count");
		System.out.println("HUD: " + checks + " layouts checked; preview, migration and ranges passed");
	}
}
