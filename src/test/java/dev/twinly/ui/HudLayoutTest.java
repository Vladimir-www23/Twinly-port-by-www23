package dev.twinly.ui;

import com.google.gson.Gson;
import dev.twinly.PingThresholds;
import dev.twinly.SessionInfoField;
import dev.twinly.TwinlyConfig;
import dev.twinly.TwinlyConfig.HudAlignment;
import java.util.Arrays;

/** Standalone CPU-only checks, no game window, network or user config. */
public final class HudLayoutTest {
	private static void check(boolean value, String description) {
		if (!value) throw new AssertionError(description);
	}

	public static void main(String[] args) {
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
