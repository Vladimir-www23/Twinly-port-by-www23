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

	private static void compactSides() {
		TwinlyConfig c = new TwinlyConfig();
		var shortFit = new HudLayout.Fit(24, 0, 40, 82);
		for (HudAlignment alignment : HudAlignment.values()) {
			c.hudAlignment = alignment;
			var original = HudLayout.of(c, 2, false);
			var compact = HudLayout.of(c, 2, false, false, shortFit);
			if (alignment != HudAlignment.LEFT && alignment != HudAlignment.RIGHT) {
				check(original.equals(compact), "only side panels fit to content");
				continue;
			}
			check(compact.width() < original.width() && compact.cellWidth() == compact.width(), "trim side gutter");
			check(HudRow.nameLimit(alignment, compact.cellWidth(), false, true, 40) >= 24, "ping and mention fit");
			check(compact.height() == original.height(), "content fit does not move rows");
			var subtitle = HudLayout.of(c, 2, false, true, new HudLayout.Fit(24, 90, 40, 82));
			check(subtitle.cellWidth() >= 90 + 35 && subtitle.cellWidth() > compact.cellWidth(), "subtitle fits");
			var header = HudLayout.of(c, 2, false, true, new HudLayout.Fit(12, 0, 0, 113));
			check(header.cellWidth() == 113 && header.width() == 113, "localized hint reserves width");
			var longName = HudLayout.of(c, 2, false, false, new HudLayout.Fit(170, 0, 40, 82));
			check(longName.width() == original.width(), "cap long names as before");
		}
	}

	private static void rows() {
		for (int width : new int[] {140, 150, 208, 610}) {
			for (float status : new float[] {0, 11, 26.5f, 52}) for (float extras : new float[] {0, 27, 69, 208}) {
				float info = HudRow.infoWidth(status, extras);
				for (boolean mention : new boolean[] {true, false}) {
					float max = HudRow.nameLimit(HudAlignment.JUSTIFIED, width, false, mention, info);
					if (max < 10) continue;
					for (float name : new float[] {10, max}) {
						var l = HudRow.of(HudAlignment.LEFT, width, false, name, mention, status, extras);
						var r = HudRow.of(HudAlignment.RIGHT, width, false, name, mention, status, extras);
						check(l.face() + r.face() + 8 == width && l.number() + r.number() == width, "identity mirrors");
						check(l.name() + r.name() + name == width && l.mark() + r.mark() == width, "label and mention mirror");
						check(l.status() + r.status() + status == width && l.metrics() + r.metrics() + extras == width,
							"ping, bars and optional metrics mirror");
						check(l.name() >= l.face() + 8 && l.name() + name <= l.metrics() && r.name() + name <= r.face(),
							"identity and status within the row");
						if (mention && info > 0) {
							var plain = HudRow.of(HudAlignment.LEFT, width, false, name, false, status, extras);
							check(l.equals(plain) && l.mark() - 2 > l.name() + name && l.mark() + 2 < l.metrics(),
								"mention fits existing gap; data does not jump");
							check(r.mark() + 2 < r.name() && r.mark() - 2 > r.metrics() + extras,
								"same clearance for right alignment");
						}
						var j = HudRow.of(HudAlignment.JUSTIFIED, width, false, name, mention, status, extras);
						check(j.face() == l.face() && (info == 0 ? j.name() + name + (mention ? 7 : 0)
							: j.status() + status) == width - 7, "justify anchors, never stretches glyphs");
						var mirror = HudRow.of(HudAlignment.JUSTIFIED_LEFT, width, false, name, mention, status, extras);
						check(j.face() + mirror.face() + 8 == width && j.number() + mirror.number() == width
							&& j.name() + mirror.name() + name == width && j.mark() + mirror.mark() == width,
							"justified identity, nickname and mention mirror");
						check(j.status() + mirror.status() + status == width
							&& j.metrics() + mirror.metrics() + extras == width, "justify from left mirrors each metric");
						var c = HudRow.of(HudAlignment.CENTER, width, true, name, mention, status, extras);
						check(c.number() - 3 + c.name() + name + (mention ? 7 : 0) == width
							&& c.metrics() + c.status() + status == width, "center both groups independently");
					}
				}
			}
		}
	}

	private static void safeArea() {
		var c = new TwinlyConfig();
		int cases = 0;
		for (int[] screen : new int[][] {{320, 240}, {440, 260}, {854, 480}, {1920, 1080}, {3440, 1440}, {1080, 1920}}) {
			int w = screen[0], h = screen[1];
			for (int gui = 1; gui <= Math.min(6, Math.min(w / 320, h / 240)); gui++) {
				var range = OverlaySpace.fit(UiScale.notifications(w, h, gui), h, gui, NotificationLayout.STACK_HEIGHT);
				for (int percent : new int[] {1, 2, 37, 63, 99, 100}) {
					float scale = range.pixels(percent);
					int sw = (int) (w / scale), sh = (int) (h / scale);
					float units = (sw + 1f) * gui / w;
					for (int i = 0; i <= 100; i++) {
						c.notificationX = i / 100f;
						c.notificationY = 1f;
						int bottom = NotificationLayout.bottom(c, sw, sh, units);
						var b = NotificationLayout.at(c, sw, bottom, 40);
						check(b.y() + b.height() <= sh - 8 && b.firstY(false, 175, bottom) >= 8 + 135,
							"stack fits above hotbar");
						if ((b.x() + b.width()) * scale > w / 2f - 120 * gui && b.x() * scale < w / 2f + 120 * gui)
							check((b.y() + b.height()) * scale <= h - 27 * gui, "hotbar offhand guard");
						NotificationLayout.place(c, sw, sh, b.x(), b.y(), b.height(), units);
						check(b.equals(NotificationLayout.at(c, sw, NotificationLayout.bottom(c, sw, sh, units), 40)),
							"toast drag with independent scale");
						cases++;
					}
					for (int[] box : new int[][] {{150, 38}, {150, 67}, {260, 214}, {730, 471}}) {
						var zoom = OverlaySpace.fit(UiScale.accounts(w, h, box[0], box[1], gui), h, gui, box[1] + 12).pixels(percent);
						int vw = (int) (w / zoom), vh = (int) (h / zoom);
						int bottom = OverlaySpace.bottom(vw, vh, (vw - box[0]) / 2, box[0], (vw + 1f) * gui / w);
						check(vw >= box[0] + 12 && bottom >= box[1] + 12, "entire HUD fits over vanilla bar");
					}
				}
			}
		}
		System.out.println("OVERLAY_SAFE_AREA_PASS " + cases + " hotbar/drag checks");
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
				var above = original.avoidButton(false, h, sh, sw - 40, sh - 66, sw - 8, sh - 10);
				check(above.y() + h == sh - 66 - NotificationLayout.GAP, "mention button remains visible");
				if (sw >= 320) {
					var beside = original.avoidButton(false, sh - 16, sh, sw - 40, sh - 66, sw - 8, sh - 10);
					check(beside.x() + beside.width() < sw - 40, "full-height toast stack clears an adjacent mention");
				}
				check(original.equals(original.avoidButton(false, h, sh, 8, 8, 40, 40)), "avoid only an intersecting stack");
				check(original.equals(NotificationLayout.at(c, sw, sh, h)), "never move the saved toast anchor");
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

	private static void switchBanner() {
		Gson gson = new Gson();
		var c = gson.fromJson("{\"uiScaleVersion\":1,\"notificationScalePercent\":57}", TwinlyConfig.class);
		c.normalizeNotifications();
		check(c.bannerScalePercent == 57 && c.bannerStyle == TwinlyConfig.BannerStyle.PILL
			&& c.bannerX == 0.5f && c.bannerY == 0, "legacy top-center pill uses existing scale");
		c.notificationScalePercent = 96;
		c.normalizeNotifications();
		check(c.bannerScalePercent == 57, "changing toast scale must not affect the switch banner");
		c.notificationX = 0.83f;
		c.notificationY = 0.26f;
		c.hudX = 0.25f;
		c.hudY = 0.75f;
		int checks = 0;
		for (int sw : new int[] {220, 320, 640, 1920}) for (int sh : new int[] {230, 240, 360, 1080}) {
			for (int[] shape : new int[][] {{118, 22}, {196, 30}, {28, 28}, {Math.min(sw - 16, 260), 22}}) {
				int w = shape[0], h = shape[1];
				c.resetBannerPosition();
				var top = NotificationLayout.banner(c, sw, sh, w, h, 1);
				check(top.y() == 8 && Math.abs(2 * top.x() + w - sw) <= 1, "switch banner default center");
				for (float units : new float[] {0.5f, 1f, 2.75f}) for (int i = 0; i <= 100; i++) {
					c.bannerX = i / 100f;
					c.bannerY = 1 - c.bannerX;
					var b = NotificationLayout.banner(c, sw, sh, w, h, units);
					b.placeBanner(c, sw, sh, b.x(), b.y(), units);
					check(b.equals(NotificationLayout.banner(c, sw, sh, w, h, units)), "switch drag round trip");
					int bottom = OverlaySpace.bottom(sw, sh, b.x(), w, units);
					check(b.x() >= 8 && b.x() + w <= sw - 8 && b.y() >= 8 && b.y() + h <= bottom - 8,
						"switch within safe area");
					check(b.contains(b.x(), b.y()) && !b.contains(b.x() + w, b.y()), "switch hit test");
					checks++;
				}
			}
		}
		check(c.notificationX == 0.83f && c.notificationY == 0.26f && c.hudX == 0.25f && c.hudY == 0.75f,
			"switch movement does not move other overlays");
		c.bannerX = 0.123f;
		c.bannerY = 0.789f;
		c.bannerScalePercent = 42;
		for (var style : TwinlyConfig.BannerStyle.values()) {
			c.bannerStyle = style;
			var saved = gson.fromJson(gson.toJson(c), TwinlyConfig.class);
			saved.normalizeNotifications();
			check(saved.bannerStyle == style && saved.bannerScalePercent == 42 && saved.notificationScalePercent == 96
				&& saved.bannerX == c.bannerX && saved.bannerY == c.bannerY, "independent banner preferences persist");
		}
		c.bannerStyle = null;
		c.bannerScalePercent = 999;
		c.bannerX = Float.NaN;
		c.bannerY = -30;
		c.normalizeNotifications();
		check(c.bannerX == 0.5f && c.bannerY == 0 && c.bannerScalePercent == UiScale.OVERLAY_MAX
			&& c.bannerStyle == TwinlyConfig.BannerStyle.PILL, "damaged banner settings recover");
		System.out.println("SWITCH_BANNER_PASS " + checks + " safe placements, drag, styles and independent migration");
	}

	private static void savedHudPosition() {
		Gson gson = new Gson();
		TwinlyConfig old = gson.fromJson("{}", TwinlyConfig.class);
		old.normalizeHudPosition();
		check(old.hudX == 0 && old.hudY == 0, "missing positions keep the top-left default");
		for (String bad : new String[] {"\"NaN\"", "NaN", "1e400", "-1e400"}) {
			for (boolean x : new boolean[] {true, false}) {
				String coords = x ? "\"hudX\":" + bad + ",\"hudY\":0.75" : "\"hudX\":0.25,\"hudY\":" + bad;
				TwinlyConfig c = gson.fromJson("{\"hudAlignment\":\"RIGHT\"," + coords + "}", TwinlyConfig.class);
				c.normalizeHudPosition();
				c.bannerScalePercent = 37;
				TwinlyConfig saved = gson.fromJson(gson.toJson(c), TwinlyConfig.class);
				check(saved.hudX == (x ? 0f : 0.25f) && saved.hudY == (x ? 0.75f : 0f)
					&& saved.hudAlignment == HudAlignment.RIGHT && saved.bannerScalePercent == 37,
					"repair only damaged axis and allow subsequent settings saves");
			}
		}
		old.hudX = -0.5f;
		old.hudY = 2f;
		old.normalizeHudPosition();
		check(old.hudX == 0 && old.hudY == 1, "out-of-range finite positions still clamp");
	}

	public static void main(String[] args) {
		var oldOverlay = new UiScale(1f, 2.5f);
		check(oldOverlay.overlayPixels(63, new UiScale(1f, 6f)) == oldOverlay.pixels(63), "existing zoom unchanged");
		check(oldOverlay.overlayPixels(200, new UiScale(1f, 6f)) == 5f, "double zoom if it fits");
		check(oldOverlay.overlayPixels(200, new UiScale(1f, 3f)) == 3f, "large zoom fits the window");
		check(oldOverlay.overlayPixels(101, new UiScale(1f, 2f)) == 2.5f, "zoom above 100 never shrinks");
		check(PercentControl.valueAt(100d, 0, 100, 200) == 200, "extended slider reaches 200");
		check(PercentControl.Slider.exact("200", 200) == 200 && PercentControl.Slider.exact("201", 200) < 0, "extended numeric input");
		var enlarged = new TwinlyConfig();
		enlarged.setHudScalePercent(240);
		check(enlarged.hudScalePercent() == 200, "configuration retains a value over 100");

		savedHudPosition();
		notificationLayout();
		switchBanner();
		safeArea();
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
			check(oldScale.bannerScalePercent == oldScale.notificationScalePercent, "switch size after legacy conversion");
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
		check(c.hudAlignment == HudAlignment.JUSTIFIED && !c.hudAlignment.mirrored(), "old alignment migrated");
		c.hudAlignment = HudAlignment.JUSTIFIED_LEFT;
		var mirrorConfig = json.fromJson(json.toJson(c), TwinlyConfig.class);
		check(mirrorConfig.hudAlignment.mirrored() && mirrorConfig.hudAlignment.justified()
			&& mirrorConfig.hudAlignment.pickerIndex() == HudAlignment.JUSTIFIED.ordinal()
			&& mirrorConfig.notificationAlignment == HudAlignment.LEFT, "mirror is saved, toasts unchanged");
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
				case CPU, CHUNKS, HEALTH, HUNGER, ALLOCATIONS, CHUNK_MEMORY, PACKETS, PING -> true;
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
		check(c.hudPing && !gson.fromJson("{\"hudPing\":false}", TwinlyConfig.class).hudPing, "legacy ping and opt-out");
		rows();
		compactSides();
		int checks = 0;
		for (HudAlignment alignment : HudAlignment.values()) {
			c.hudAlignment = alignment;
			for (int flags = 0; flags < 1024; flags++) {
				c.hudCpu = (flags & 1) != 0;
				c.hudChunks = (flags & 2) != 0;
				c.hudHealth = (flags & 4) != 0;
				c.hudFood = (flags & 8) != 0;
				c.hudHorizontal = (flags & 16) != 0;
				c.hudHints = (flags & 32) != 0;
				c.hudChunkMemory = (flags & 64) != 0;
				c.hudAllocations = (flags & 128) != 0;
				c.hudPackets = (flags & 256) != 0;
				c.hudPing = (flags & 512) != 0;
				for (int live : new int[] {0, 1, 2, 3, 5, 7, 8, 9, 10, 20}) {
					check(HudLayout.of(c, live, true).equals(HudLayout.of(c, 2, false)), "fixed, realistic preview");
					var layout = HudLayout.of(c, live, false);
					var fit = new HudLayout.Fit(24, 0, c.hudPing ? 40 : 0, c.hudHints ? 104 : 82);
					var tight = HudLayout.of(c, live, false, false, fit);
					if (!alignment.fitsContent()) check(tight.equals(layout), "fixed alignment");
					else {
						check(tight.cellWidth() <= layout.cellWidth(), "fit cannot grow a card");
						float info = HudRow.infoWidth(fit.status(), HudMetrics.width(c, false));
						check(HudRow.nameLimit(alignment, tight.cellWidth(), false, true, info) >= fit.name(), "side text budget");
						check(tight.width() >= fit.minPanel(), "heading fits");
						check(tight.cellWidth() >= HudMetrics.width(c, true) + 16, "secondary fields fit");
						for (int i = 0; i < tight.slots(); i++) {
							int x = tight.columnX(i), y = tight.rowY(i);
							check(x >= 0 && x + tight.widthAt(i) <= tight.width(), "compact card in bounds");
							if (i > 0) check(tight.columnX(i - 1) + tight.widthAt(i - 1) <= x
								|| tight.rowY(i - 1) + tight.cellHeight() <= y, "compact cards do not overlap");
						}
					}
					check(layout.slots() == Math.min(live, 9), "hotkey limit");
					check(layout.cellWidth() >= HudMetrics.width(c, false) + (layout.stacked() ? 75 : 150), "primary extras fit");
					if (HudMetrics.width(c, true) > 0) {
						check(layout.cellWidth() >= HudMetrics.width(c, true) + 16, "secondary extras fit");
						check(layout.cellHeight() >= 16 + HudMetrics.SECOND_LINE, "secondary baseline fits");
					}
					if (live >= 2) check((layout.columns() >= 2) == c.hudHorizontal, "horizontal panel keeps two columns");
					check(layout.stacked() == (alignment == HudAlignment.CENTER && (HudMetrics.width(c, false) > 0 || c.hudPing)),
						"only a centered row with data needs a second baseline");
					check(HudLayout.hints(c, live) == (live > 1 && c.hudHints), "no switch hint when alone");
					if (live > 1) {
						var repeated = HudLayout.of(c, live, false, true);
						check(repeated.cellHeight() == layout.cellHeight() + HudRow.SUBTITLE && repeated.destinations(),
							"same account on multiple servers");
					}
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
