package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.compat.ChatPatchesCompat;
import dev.twinly.SessionInfoField;
import dev.twinly.TwinlyConfig;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.ARGB;
import org.jspecify.annotations.Nullable;

final class HubSettingsTab {
	private static final String[] MODIFIERS = {"ALT", "CTRL", "SHIFT", "OFF"};

	private final HubScreen hub;
	private final PercentControl.Slider menuScale;
	private final PercentControl.Slider notificationScale;
	private final PercentControl.Slider bannerScale;
	private final PercentControl.Slider hudScale;
	private float lastHeight = 400;

	HubSettingsTab(HubScreen hub) {
		this.hub = hub;
		hudScale = new PercentControl.Slider(hub, value -> TwinlyConfig.get().setHudScalePercent(value), dev.twinly.UiScale.OVERLAY_MAX);
		menuScale = new PercentControl.Slider(hub, value -> TwinlyConfig.get().hubScalePercent = value);
		notificationScale = new PercentControl.Slider(hub, value -> TwinlyConfig.get().notificationScalePercent = value);
		bannerScale = new PercentControl.Slider(hub, value -> TwinlyConfig.get().bannerScalePercent = value, dev.twinly.UiScale.OVERLAY_MAX);
	}

	void draw(GuiGraphicsExtractor g, int cx, int cy, int cw, int ch) {
		TwinlyConfig c = TwinlyConfig.get();
		Builder s = new Builder(g, cx, cw);
		float off = hub.beginScroll(g, "settings", cx - 6, cy, cw + 12, ch, lastHeight);
		s.y = Math.round(cy - off);
		int start = s.y;

		s.section(L10n.t("twinly.settings.general"));
		s.toggle("keepSessions", L10n.t("twinly.settings.keep_sessions"), null, c.keepSessions, v -> c.keepSessions = v);
		s.toggle("showChatAccounts", L10n.t("twinly.chat.selector"), null, c.showChatAccounts, v -> c.showChatAccounts = v);
		s.toggle("rememberChatAccount", L10n.t("twinly.chat.remember"), null, c.rememberChatAccount, v -> c.rememberChatAccount = v);
		s.segmented(L10n.t("twinly.chat.commands"), new String[] {L10n.t("twinly.chat.shared"), L10n.t("twinly.chat.separate")},
			c.separateCommands ? 1 : 0, i -> c.separateCommands = i == 1);
		if (!ChatPatchesCompat.present()) {
			s.toggle("saveSessionChat", L10n.t("twinly.chat.persist"), null, c.saveSessionChat, v -> c.saveSessionChat = v);
		}
		s.section(L10n.t("twinly.settings.appearance"));
		s.palette(c);
		s.scale(L10n.t("twinly.settings.hub_scale"), c.hubScalePercent, menuScale);
		s.section(L10n.t("twinly.settings.hud"));
		s.toggle("hud", L10n.t("twinly.settings.hud_show"), null, c.hud, v -> c.hud = v);
		s.toggle("hudHints", L10n.t("twinly.settings.hud_hints"), null, c.hudHints, v -> c.hudHints = v);
		s.scale(L10n.t("twinly.settings.hud_scale"), Gfx.hudScalePercent(), hudScale);
		s.segmented(L10n.t("twinly.settings.hud_layout"),
			new String[] {L10n.t("twinly.settings.hud_vertical"), L10n.t("twinly.settings.hud_horizontal")},
			c.hudHorizontal ? 1 : 0, index -> c.hudHorizontal = index == 1);
		s.segmented(L10n.t("twinly.settings.hud_alignment"), HudEditScreen.alignments(),
			c.hudAlignment.pickerIndex(), index -> c.hudAlignment = TwinlyConfig.HudAlignment.values()[index]);
		if (c.hudAlignment.justified()) {
			s.segmented(L10n.t("twinly.settings.hud_text_edge"), HudEditScreen.edges(),
				c.hudAlignment.mirrored() ? 1 : 0, HudEditScreen::textEdge);
		}
		s.buttons(L10n.t("twinly.settings.hud_pos"), c.hudX == 0 && c.hudY == 0 ? L10n.t("twinly.settings.hud_top_left") : null,
			new String[] {L10n.t("twinly.btn.reset"), L10n.t("twinly.btn.edit")},
			new Runnable[] {() -> {
				c.hudX = 0;
				c.hudY = 0;
				TwinlyConfig.save();
			}, () -> hub.mc().gui.setScreen(new HudEditScreen(hub))});

		s.buttons(L10n.t("twinly.settings.hud_ranges"), null, new String[] {L10n.t("twinly.btn.edit")},
			new Runnable[] {() -> hub.openModal(new PingSettingsModal(hub))});

		s.section(L10n.t("twinly.settings.switching"));
		String[] modLabels = {"Alt", "Ctrl", "Shift", L10n.t("twinly.settings.off")};
		int mi = Arrays.asList(MODIFIERS).indexOf(c.switchModifier);
		s.segmented(L10n.t("twinly.settings.modifier"), modLabels, Math.max(0, mi), i -> c.switchModifier = MODIFIERS[i]);
		String keyHint = L10n.t("twinly.settings.menu_key", hub.hubKey());
		s.buttons(L10n.t("twinly.settings.keybinds"), Gfx.ellipsize(keyHint, Gfx.R, 7, Math.max(48, cw - 166)),
			new String[] {L10n.t("twinly.btn.configure")},
			new Runnable[] {() -> hub.openModal(new KeybindModal(hub))});

		s.section(L10n.t("twinly.experiment.title"));
		s.note(L10n.t("twinly.experiment.hint"));
		boolean modsHeading = false, graphicsHeading = false;
		for (SwapExperiment experiment : SwapExperiment.values()) {
			if (!experiment.general() && !modsHeading) {
				s.section(L10n.t("twinly.experiment.mods"));
				modsHeading = true;
			}
			if (experiment.graphics() && !graphicsHeading) {
				s.section(L10n.t("twinly.experiment.graphics"));
				graphicsHeading = true;
			}
			s.experiment(experiment, c);
		}

		s.section(L10n.t("twinly.banner.title"));
		s.scale(L10n.t("twinly.hud_edit.scale"), c.bannerScalePercent, bannerScale);
		s.buttons(L10n.t("twinly.settings.hud_pos"), null,
			new String[] {L10n.t("twinly.btn.reset"), L10n.t("twinly.btn.edit")},
			new Runnable[] {() -> {
				c.resetBannerPosition();
				TwinlyConfig.save();
			}, () -> hub.mc().gui.setScreen(new NotificationEditScreen(hub, true))});
		s.segmented(L10n.t("twinly.banner.style"), SwitchBanner.styles(), c.bannerStyle.ordinal(),
			i -> c.bannerStyle = TwinlyConfig.BannerStyle.values()[i]);

		s.section(L10n.t("twinly.info.settings"));
		s.sessionFields(c);

		s.section(L10n.t("twinly.settings.notifications"));
		s.toggle("notifications", L10n.t("twinly.settings.notifications"), null, c.notifications, v -> {
			c.notifications = v;
			if (!v) Notifications.clearMentions();
		});
		s.scale(L10n.t("twinly.settings.notification_scale"), c.notificationScalePercent, notificationScale);
		s.buttons(L10n.t("twinly.settings.hud_pos"), null,
			new String[] {L10n.t("twinly.btn.reset"), L10n.t("twinly.btn.edit")},
			new Runnable[] {() -> {
				c.resetNotificationPosition();
				TwinlyConfig.save();
			}, () -> hub.mc().gui.setScreen(new NotificationEditScreen(hub))});
		s.duration(c);
		boolean on = c.notifications;
		s.check("notifyMentions", L10n.t("twinly.settings.notify_mentions"), on, c.notifyMentions, v -> {
			c.notifyMentions = v;
			if (!v) Notifications.clearMentions();
		});
		s.check("notifyJoin", L10n.t("twinly.settings.notify_join"), on, c.notifyJoin, v -> c.notifyJoin = v);
		s.check("notifyLeave", L10n.t("twinly.settings.notify_leave"), on, c.notifyLeave, v -> c.notifyLeave = v);
		s.check("notifyDeaths", L10n.t("twinly.settings.notify_deaths"), on, c.notifyDeaths, v -> c.notifyDeaths = v);
		s.check("notifySubserver", L10n.t("twinly.settings.notify_subserver"), on, c.notifySubserver, v -> c.notifySubserver = v);

		lastHeight = s.y - start + 6;
		hub.endScroll(g, "settings", cx - 6, cy, cw + 12, ch, cx + cw + 7);
	}

	private final class Builder {
		final GuiGraphicsExtractor g;
		final int x, w;
		int y;
		boolean first = true;

		Builder(GuiGraphicsExtractor g, int x, int w) {
			this.g = g;
			this.x = x;
			this.w = w;
		}

		void section(String title) {
			y += first ? 4 : 14;
			first = false;
			HubScreen.caption(g, title.toUpperCase(Locale.ROOT), x, y + 4);
			y += 10;
		}

		void note(String text) {
			for (String line : Gfx.wrapChat(text, Gfx.R, 7, Math.max(1, w))) {
				Gfx.textMid(g, line, Gfx.R, 7, x, y + 5, Theme.TEXT_DIM);
				y += 10;
			}
		}

		private float label(String title, @Nullable String hint, boolean enabled, float lx) {
			float mid = y + HubScreen.ROW / 2f;
			Gfx.textMid(g, title, Gfx.R, 8, lx, mid, enabled ? Theme.TEXT : Theme.TEXT_MUTED);
			if (hint != null) {
				Gfx.textMid(g, hint, Gfx.R, 7, lx + Gfx.width(title, Gfx.R, 8) + 6, mid + 0.5f, Theme.TEXT_MUTED);
			}
			return mid;
		}

		private void end() {
			Gfx.rect(g, x, y + HubScreen.ROW, w, 1f / Gfx.scale(), 0x08FFFFFF);
			y += HubScreen.ROW;
		}

		void toggle(String id, String title, @Nullable String hint, boolean value, Consumer<Boolean> set) {
			boolean hover = !hub.hasModal() && hub.hovered(x, y, w, HubScreen.ROW);
			if (hover && "saveSessionChat".equals(id)) hub.tooltip(L10n.t("twinly.chat.persist_tip"));
			if (hover && "hud".equals(id)) hub.tooltip(L10n.t("twinly.settings.hud_show_tip"));
			float t = hub.anim.to("row:" + id, hover);
			if (t > 0.01f) Gfx.round(g, x - 4, y + 1, w + 8, HubScreen.ROW - 2, 4, ARGB.multiplyAlpha(0x0AFFFFFF, t));
			float mid = label(title, hint, true, x);
			hub.toggleSwitch(g, id, x + w - 22, mid, value);
			hub.hit(x, y, w, HubScreen.ROW, () -> {
				set.accept(!value);
				TwinlyConfig.save();
			});
			end();
		}

		void experiment(SwapExperiment experiment, TwinlyConfig config) {
			boolean detected = experiment.detected(FabricLoader.getInstance()::isModLoaded);
			boolean available = detected && experiment.supported();
			String title = L10n.t(experiment.key);
			boolean value = experiment.enabled(config);
			String status = !detected ? "missing" : !available ? "unsupported" : null;
			String hint = status == null ? null : L10n.t("twinly.experiment." + status);
			if (!hub.hasModal() && hub.hovered(x, y, w, HubScreen.ROW)) {
				hub.tooltip(title + "\n" + L10n.t(experiment.key + ".tip")
					+ (status == null ? "" : "\n" + L10n.t("twinly.experiment." + status + "_tip")));
			}
			int tail = hint == null ? 0 : Math.round(Gfx.width(hint, Gfx.R, 7)) + 6;
			title = Gfx.ellipsize(title, Gfx.R, 8, Math.max(1, w - 18 - tail));
			check(experiment.key, title, hint, available, value, true, v -> experiment.set(config, v));
		}

		void check(String id, String title, boolean enabled, boolean value, Consumer<Boolean> set) {
			check(id, title, null, enabled, value, false, set);
		}

		private void check(String id, String title, @Nullable String hint, boolean enabled, boolean value,
				boolean experiment, Consumer<Boolean> set) {
			boolean hover = enabled && !hub.hasModal() && hub.hovered(x, y, w, HubScreen.ROW);
			float t = hub.anim.to("row:" + id, hover);
			if (t > 0.01f) Gfx.round(g, x - 4, y + 1, w + 8, HubScreen.ROW - 2, 4, ARGB.multiplyAlpha(0x0AFFFFFF, t));
			float mid = label(title, hint, enabled && (value || experiment), x + 16);
			// An unavailable experiment retains (and displays) its saved value without taking effect.
			hub.checkbox(g, id, x + 2, Math.round(mid) - 5, (enabled || experiment) && value);
			if (enabled) {
				hub.hit(x, y, w, HubScreen.ROW, () -> {
					set.accept(!value);
					TwinlyConfig.save();
				});
			}
			end();
		}

		void sessionFields(TwinlyConfig config) {
			int col = Math.clamp((w - 86) / 3, 53, 92);
			int labels = w - 3 * col, first = x + labels + col / 2;
			String summary = L10n.t("twinly.info.summary"), details = L10n.t("twinly.info.disclosure");
			String panel = L10n.t("twinly.settings.hud");
			infoHeader(summary, first, col);
			infoHeader(details, first + col, col);
			infoHeader(panel, first + 2 * col, col);
			y += 24;
			for (SessionInfoField field : SessionInfoField.values()) {
				String key = field.name();
				String title = L10n.t(field.key);
				Gfx.textMid(g, Gfx.ellipsize(title, Gfx.R, 8, labels - 3), Gfx.R, 8, x, y + 9, Theme.TEXT);
				if (!hub.hasModal() && hub.hovered(x, y, labels, 18)) {
					hub.tooltip(field.slotRows == 0 ? title + "\n" + L10n.t(field.key + "_hint") : title);
				}
				if (field.slotRows == 0) {
					infoCheck(field, "summary:", summary, config.sessionTooltip.contains(key), first, col,
						enabled -> { if (enabled) config.sessionTooltip.add(key); else config.sessionTooltip.remove(key); });
				} else {
					Gfx.textCenter(g, "-", Gfx.R, 7, first, y + 9, Theme.TEXT_MUTED);
				}
				infoCheck(field, "detail:", details, config.sessionDetails.contains(key), first + col, col,
					enabled -> { if (enabled) config.sessionDetails.add(key); else config.sessionDetails.remove(key); });
				HudMetrics.Option option = HudMetrics.option(field);
				int hudX = first + 2 * col;
				if (option != null) {
					infoCheck(field, "hud:", panel, option.selected.test(config), hudX, col, v -> option.set.accept(config, v));
				} else {
					Gfx.textCenter(g, "—", Gfx.R, 7, hudX, y + 9, Theme.TEXT_MUTED);
				}
				y += 18;
				Gfx.rect(g, x, y, w, 1f / Gfx.scale(), 0x08FFFFFF);
			}
		}

		void infoHeader(String title, int mid, int width) {
			var lines = Gfx.wrap(title, Gfx.S, 7, width - 3, 2);
			for (int i = 0; i < lines.size(); i++) {
				float top = y + 12 - (lines.size() - 1) * 4.5f;
				Gfx.textCenter(g, lines.get(i), Gfx.S, 7, mid, top + 9 * i, Theme.TEXT_DIM);
			}
		}

		void infoCheck(SessionInfoField field, String id, String title, boolean on, int mid, int width, Consumer<Boolean> set) {
			int left = mid - width / 2;
			if (!hub.hasModal() && hub.hovered(left, y, width, 18)) {
				Gfx.round(g, left + 1, y, width - 2, 18, 4, Theme.ACCENT_SOFT);
				hub.tooltip(L10n.t(field.key) + " · " + title);
			}
			hub.checkbox(g, id + field.name(), mid - 5, y + 4, on);
			hub.hit(left, y, width, 18, () -> {
				set.accept(!on);
				TwinlyConfig.save();
			});
		}

		void segmented(String title, String[] labels, int selected, IntConsumer pick) {
			int total = 2;
			for (String l : labels) total += Math.round(Gfx.width(l, Gfx.S, 7)) + 14;
			float mid = label(title, null, true, x);
			if (Gfx.width(title, Gfx.R, 8) + total + 6 > w) {
				y += 18;
				mid += 18;
			}
			hub.segmented(g, x + w - total, Math.round(mid) - 8, 16, labels, selected, i -> {
				pick.accept(i);
				TwinlyConfig.save();
			});
			end();
		}

		void scale(String title, int percent, PercentControl.Slider slider) {
			// Keep all percentage fields aligned and allow the full account-panel label on a narrow rail.
			int width = Math.clamp(w - 196, 40, 116);
			float mid = label(Gfx.ellipsize(title, Gfx.R, 8, w - width - 82), null, true, x);
			slider.draw(g, x + w, mid, width, percent);
			end();
		}

		void duration(TwinlyConfig config) {
			float mid = label(L10n.t("twinly.notification.duration"), null, true, x);
			NotificationEditScreen.duration(hub, g, x + w, Math.round(mid), config);
			end();
		}

		void palette(TwinlyConfig config) {
			float mid = label(L10n.t("twinly.settings.palette"), null, true, x);
			MenuPalettes library = config.menuPalettes;
			var current = library.current(config);
			int count = 1; // The editor button stays available even when all choices are hidden.
			for (var entry : library.all()) if (library.visible(entry)) count++;
			int columns = Math.max(1, (w - 70) / 20);
			int slot = 0;
			for (var entry : library.all()) {
				if (!library.visible(entry)) continue;
				int remaining = Math.min(columns - slot % columns, count - slot);
				int center = x + w - 8 - (remaining - 1) * 20;
				int rowMid = Math.round(mid) + slot / columns * 20;
				if (current == entry) Gfx.circle(g, center, rowMid, 8, Theme.TEXT);
				Gfx.circle(g, center, rowMid, 6, entry.accent());
				if (!hub.hasModal() && hub.hovered(center - 8, rowMid - 8, 16, 16)) hub.tooltip(entry.label());
				hub.hit(center - 8, rowMid - 8, 16, 16, () -> {
					library.select(config, entry);
					TwinlyConfig.save();
				});
				slot++;
			}
			int extra = slot / columns * 20;
			int plusX = x + w - 16, plusY = Math.round(mid) + extra - 8;
			boolean hover = !hub.hasModal() && hub.hovered(plusX, plusY, 16, 16);
			Gfx.circle(g, plusX + 8, plusY + 8, 8, hover ? Theme.CONTROL_HOVER : Theme.CONTROL);
			Gfx.icon(g, Icon.ADD, 10, plusX + 8, plusY + 8, hover ? Theme.TEXT : Theme.TEXT_DIM);
			if (hover) hub.tooltip(L10n.t("twinly.palette.configure"));
			hub.hit(plusX, plusY, 16, 16, () -> hub.openModal(new PaletteEditorModal(hub, current, false)));
			y += extra;
			end();
		}

		void buttons(String title, @Nullable String hint, String[] labels, Runnable[] actions) {
			float mid = label(title, hint, true, x);
			int bx = x + w;
			for (int i = labels.length - 1; i >= 0; i--) {
				int bw = hub.buttonWidth(labels[i]);
				bx -= bw;
				hub.button(g, bx, Math.round(mid) - 8, bw, 16, labels[i], 0,
					i == labels.length - 1 ? TwinlyScreen.Style.SECONDARY : TwinlyScreen.Style.GHOST, true, actions[i]);
				bx -= 4;
			}
			end();
		}
	}
}
