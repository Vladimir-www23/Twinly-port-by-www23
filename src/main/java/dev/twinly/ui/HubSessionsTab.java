package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.session.LanWorld;
import dev.twinly.session.Session;
import dev.twinly.session.SessionConnector;
import dev.twinly.session.SessionManager;
import dev.twinly.session.SwapHandover;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.util.ARGB;

final class HubSessionsTab {
	private final HubScreen hub;
	private final Set<Integer> expanded = new HashSet<>();
	private final Set<Integer> full = new HashSet<>();

	HubSessionsTab(HubScreen hub) {
		this.hub = hub;
	}

	void draw(GuiGraphicsExtractor g, int cx, int cy, int cw, int ch, int right, int top) {
		List<Session> list = new ArrayList<>(SessionManager.sessions());
		boolean canAdd = hub.canAdd();
		boolean singleplayer = canAdd && !hub.inMenu() && SessionManager.active() != null;
		boolean broadcast = list.stream().anyMatch(Session::isPlayable);
		boolean clear = canAdd && list.stream().anyMatch(s -> s.closed);
		int remaining = (singleplayer ? 3 : 2) + (broadcast ? 1 : 0) + (clear ? 1 : 0);
		int r = right;
		if (canAdd) {
			r = hub.action(g, r, top, --remaining, L10n.t("twinly.btn.connect"), Icon.ADD, TwinlyScreen.Style.PRIMARY, null, () -> hub.openModal(new HubConnectModal(hub, null)));
			if (singleplayer) {
				r = hub.action(g, r, top, --remaining, L10n.t("twinly.sessions.singleplayer"), Icon.GLOBE, TwinlyScreen.Style.SECONDARY, null, () -> {
					if (SessionManager.parkActive()) hub.mc().gui.setScreen(new SelectWorldScreen(hub.mc().gui.screen()));
				});
			}
			r = hub.action(g, r, top, --remaining, L10n.t("twinly.btn.profiles"), Icon.BOOKMARK, TwinlyScreen.Style.SECONDARY, null, () -> hub.openModal(new HubProfilesModal(hub)));
		} else {
			LanWorld world = LanWorld.current();
			r = hub.action(g, r, top, --remaining, L10n.t("twinly.lan.connect"), Icon.ADD, TwinlyScreen.Style.PRIMARY,
				world == null ? L10n.t("twinly.lan.open") : null, () -> {
					if (world != null && world.equals(LanWorld.current())) hub.openModal(new HubConnectModal(hub, world));
				});
			r = hub.action(g, r, top, --remaining, L10n.t("twinly.mixed.server"), Icon.SERVER, TwinlyScreen.Style.PRIMARY, null,
				() -> hub.openModal(new HubConnectModal(hub, null)));
		}
		if (broadcast) {
			r = hub.action(g, r, top, --remaining, L10n.t("twinly.btn.broadcast"), Icon.SEND, TwinlyScreen.Style.SECONDARY, null, () -> hub.openModal(new HubChatModals.Broadcast(hub)));
		}
		if (clear) {
			hub.action(g, r, top, L10n.t("twinly.btn.clear_disconnected"), Icon.REMOVE, TwinlyScreen.Style.GHOST, () -> SessionManager.pruneClosed(false));
		}

		int footerY = cy + ch - 4;
		if (list.isEmpty()) {
			float my = cy + (ch - 20) / 2f;
			boolean local = hub.mc().isLocalServer();
			String title = L10n.t(local ? "twinly.sessions.singleplayer" : "twinly.sessions.empty");
			String sub = L10n.t(local ? "twinly.sessions.singleplayer_sub" : "twinly.sessions.empty_sub");
			Gfx.textCenter(g, title, Gfx.S, 8, cx + cw / 2f, my - 6, Theme.TEXT);
			Gfx.textCenter(g, sub, Gfx.R, 7, cx + cw / 2f, my + 7, Theme.TEXT_DIM);
			return;
		}

		boolean wide = cw >= 380;
		float nameX = cx + 34, pingR = cx + cw - 4;
		HubScreen.caption(g, "#", cx + 4, cy + 4);
		HubScreen.caption(g, L10n.t("twinly.col.account"), nameX, cy + 4);
		if (wide) Gfx.textCenter(g, L10n.t("twinly.col.server"), Gfx.S, 7, cx + cw * 0.58f, cy + 4, Theme.TEXT_MUTED);
		HubScreen.captionRight(g, L10n.t("twinly.col.ping"), pingR, cy + 4);
		int ly = cy + 11;
		Gfx.rect(g, cx, ly, cw, 1f / Gfx.scale(), HubScreen.LINE);
		int listH = footerY - 10 - ly;
		int contentHeight = list.size() * HubScreen.ROW;
		SessionInfoView.Pins pins = new SessionInfoView.Pins(cw);
		SessionInfoView compact = new SessionInfoView(cw, false);
		SessionInfoView complete = new SessionInfoView(cw, true);
		for (Session s : list) {
			if (!s.isPlayable()) continue;
			contentHeight += pins.height();
			if (expanded.contains(s.id)) {
				contentHeight += HubScreen.ROW + (full.contains(s.id) ? complete : compact).height();
			}
		}
		float off = hub.beginScroll(g, "sessions", cx, ly + 1, cw, listH, contentHeight);
		hub.inventory.viewport(cx, ly + 1, cw, listH);
		int slot = 0;
		int y = Math.round(ly + 1 - off);
		for (int i = 0; i < list.size(); i++) {
			Session s = list.get(i);
			int number = s.closed ? -1 : ++slot;
			int rowHeight = HubScreen.ROW + (s.isPlayable() ? pins.height() : 0);
			if (y + rowHeight >= ly && y <= ly + listH) {
				drawRow(g, s, number, cx, y, cw, wide, nameX, pingR, rowHeight);
				if (rowHeight > HubScreen.ROW) pins.draw(hub, g, s, cx, y + HubScreen.ROW);
			}
			y += rowHeight;
			if (expanded.contains(s.id) && s.isPlayable()) {
				boolean all = full.contains(s.id);
				SessionInfoView view = all ? complete : compact;
				int height = HubScreen.ROW + view.height();
				if (y + height >= ly && y <= ly + listH) {
					Gfx.round(g, cx, y, cw, height - 2, 4, 0x08FFFFFF);
					String label = L10n.t(all ? "twinly.info.configured" : "twinly.info.full");
					hub.button(g, cx + 8, y + 4, hub.buttonWidth(label), 16, label, TwinlyScreen.Style.SECONDARY, () -> {
						if (!full.remove(s.id)) full.add(s.id);
					});
					view.draw(hub, g, s, cx, y + HubScreen.ROW, cw);
				}
				y += height;
			}
		}
		hub.endScroll(g, "sessions", cx, ly + 1, cw, listH, cx + cw + 6);

		String mod = Hud.modifierLabel();
		String hint = hub.inMenu() ? L10n.t("twinly.sessions.hint_menu")
			: mod.isEmpty() ? L10n.t("twinly.sessions.hint_click")
			: L10n.t("twinly.sessions.hint_hotkey", mod);
		hub.footer(g, L10n.t("twinly.sessions.footer", hint, hub.hubKey()), cx, cw, footerY);
	}

	static int trailingWidth(int playWidth) {
		int ping = 38 + 4 + Gfx.SIGNAL_WIDTH + 8;
		int actions = 20 + 18 + (playWidth > 0 ? playWidth + 6 : 18);
		return Math.max(ping, actions);
	}

	private void drawRow(GuiGraphicsExtractor g, Session s, int number, int x, int y, int w, boolean wide, float nameX, float pingR, int rowHeight) {
		boolean active = s.isActive();
		Session.Status st = s.status();
		boolean online = st == Session.Status.ONLINE;
		boolean playable = online && !active;
		boolean hover = !hub.hasModal() && hub.hovered(x, y, w, HubScreen.ROW);
		float t = hub.anim.to(s, hover);
		if (active) {
			Gfx.round(g, x, y + 1, w, rowHeight - 2, 4, Theme.ACCENT_SOFT);
			Gfx.round(g, x, y + 7, 2, rowHeight - 14, 1, Theme.ACCENT_HI);
		} else if (t > 0.01f) {
			Gfx.round(g, x, y + 1, w, rowHeight - 2, 4, ARGB.multiplyAlpha(0x0DFFFFFF, t));
		}
		Gfx.rect(g, x + 4, y + rowHeight, w - 8, 1f / Gfx.scale(), 0x08FFFFFF);
		Runnable play = () -> {
			if (SessionManager.switchTo(s) && !SwapHandover.visible(hub.mc())) hub.mc().gui.setScreen(null);
		};
		if (playable) hub.hit(x, y, w, HubScreen.ROW, play);

		float mid = y + HubScreen.ROW / 2f;
		Gfx.textCenter(g, number > 0 ? String.valueOf(number) : "-", Gfx.S, 7, x + 8, mid, active ? Theme.ACCENT_HI : Theme.TEXT_MUTED);
		if (online) {
			boolean open = expanded.contains(s.id);
			hub.iconButton(g, x + 14, y + 4, 16, open ? Icon.CHEVRON_DOWN : Icon.CHEVRON_RIGHT,
				open ? Theme.ACCENT_HI : Theme.TEXT_DIM, Theme.TEXT,
				L10n.t(open ? "twinly.info.close" : "twinly.info.open"), () -> {
					if (!expanded.remove(s.id)) expanded.add(s.id);
					full.remove(s.id);
				});
		}
		int fs = 14;
		int fx = Math.round(nameX), fy = Math.round(mid) - fs / 2;
		Faces.draw(g, Faces.skin(s), fx, fy, fs);
		if (!online && !active) Gfx.rect(g, fx, fy, fs, fs, 0xA0121218);

		// One trailing column: actions replace the ping and its bars, not the server label.
		String playLabel = playable ? L10n.t("twinly.btn.play") : "";
		int playWidth = playable && wide ? hub.buttonWidth(playLabel) : 0;
		if (playWidth > 72) playWidth = 0;
		float right = pingR;
		if (online && !hover) {
			int ping = LanWorld.isHost(s) ? -1 : s.ping();
			right -= Gfx.pingBars(g, right, mid + 3.5f, ping) + 4;
			String p = Gfx.ellipsize(Gfx.pingLabel(ping), Gfx.R, 7, 38);
			Gfx.textRight(g, p, Gfx.R, 7, right, mid, ping >= 0 ? Theme.TEXT_DIM : Theme.TEXT_MUTED);
		} else if (!online && st != Session.Status.DISCONNECTED) {
			Gfx.dots(g, right - 11, mid, Theme.WARN);
			right -= 18;
		}
		int by = Math.round(mid) - 8;
		Runnable chat = () -> hub.openModal(new HubChatModals.Chat(hub, s));
		if (st == Session.Status.DISCONNECTED) {
			hub.iconButton(g, Math.round(right) - 16, by, 16, Icon.CLOSE, Theme.TEXT_DIM, Theme.TEXT, L10n.t("twinly.tip.remove_list"), () -> SessionManager.remove(s));
			right -= 18;
			if (s.hasChat()) {
				hub.iconButton(g, Math.round(right) - 16, by, 16, Icon.COMMENT, Theme.TEXT_DIM, Theme.TEXT, L10n.t("twinly.tip.chat"), chat);
				right -= 18;
			}
			if (s.serverData != null && s.managed && hub.canAdd()) {
				hub.iconButton(g, Math.round(right) - 16, by, 16, Icon.REFRESH, Theme.TEXT_DIM, Theme.ACCENT_HI, L10n.t("twinly.tip.reconnect"), () -> {
					if (SessionManager.warnIfRecording()) return;
					SessionManager.remove(s);
					String err = SessionConnector.connect(s.account, s.serverData);
					if (err != null) Notifications.push(Notifications.Kind.DANGER, L10n.t("twinly.notify.failed"), err);
				});
				right -= 18;
			}
		} else if (hover) {
			boolean world = LanWorld.isHost(s);
			if (!world || SessionManager.canQuitWorld(s)) {
				String why = L10n.t(world ? "twinly.lan.save_quit" :
					active ? "twinly.tip.leave_server" : online ? "twinly.tip.disconnect" : "twinly.tip.cancel_join");
				hub.iconButton(g, Math.round(right) - 16, by, 16, Icon.SIGN_OUT, Theme.TEXT_DIM, Theme.DANGER, why,
					world ? () -> SessionManager.saveAndQuitWorld(s) : () -> SessionManager.closeSession(s, L10n.c("twinly.disconnect.user")));
				right -= 20;
			}
			if (online || active) {
				hub.iconButton(g, Math.round(right) - 16, by, 16, Icon.COMMENT, Theme.TEXT_DIM, Theme.TEXT, L10n.t("twinly.tip.chat"), chat);
				right -= 18;
			}
			if (SessionManager.canPark(s)) {
				hub.iconButton(g, Math.round(right) - 16, by, 16, Icon.HOME, Theme.TEXT_DIM, Theme.ACCENT_HI,
					L10n.t("twinly.tip.park"), () -> SessionManager.parkActive(s));
				right -= 18;
			}
			if (playable) {
				if (playWidth > 0) {
					hub.button(g, Math.round(right) - playWidth, by, playWidth, 16, playLabel, 0, TwinlyScreen.Style.PRIMARY, true, play);
					right -= playWidth + 6;
				} else {
					hub.iconButton(g, Math.round(right) - 16, by, 16, Icon.PLAY, Theme.ACCENT_HI, Theme.TEXT, playLabel, play);
					right -= 18;
				}
			}
		}

		// Reserve the larger of the two layouts on both frames so the address and
		// clickable mention badge never slide under the pointer.
		if (online) right = pingR - trailingWidth(playWidth);
		float tx = fx + fs + 7;
		float nameLimit = wide ? Math.min(w * 0.30f, right - tx - 96) : right - tx - 3;
		boolean mentions = s.unreadChat > 0;
		String badge = mentions ? "@" + s.unreadChat : active ? L10n.t("twinly.badge.active") : null;
		float bw = badge == null ? 0 : Gfx.width(badge, Gfx.S, 7) + 8;
		if (!mentions && nameLimit - bw < 32) badge = null;
		float nameY = wide ? mid : mid - 5;
		String shown = Gfx.ellipsize(s.name(), Gfx.S, 8, nameLimit - (badge == null ? 0 : bw + 5));
		Gfx.textMid(g, shown, Gfx.S, 8, tx, nameY, online || active ? Theme.TEXT : Theme.TEXT_DIM);
		float end = tx + Gfx.width(shown, Gfx.S, 8);
		if (hover && !shown.equals(s.name()) && hub.hovered(Math.round(tx), Math.round(nameY) - 5, Math.round(end - tx), 10)) hub.tooltip(s.name());
		if (badge != null) {
			float bx = end + 5;
			boolean over = mentions && hover && hub.hovered(Math.round(bx), Math.round(nameY) - 5, Math.round(bw), 10);
			Gfx.round(g, bx, nameY - 5, bw, 10, 3, over ? Theme.ACCENT : Theme.ACCENT_SOFT);
			Gfx.textMid(g, badge, Gfx.S, 7, bx + 4, nameY, over ? Theme.TEXT : Theme.ACCENT_HI);
			end = bx + bw;
			if (mentions) {
				if (over) hub.tooltip(L10n.t("twinly.sessions.open_mentions"));
				// Registered after the row hit: open the session's chat, never switch the player.
				hub.hit(Math.round(bx), Math.round(nameY) - 5, Math.round(bw), 10, chat);
			}
		}

		boolean pending = online && !active && s.pendingScreen() != null;
		String line = switch (st) {
			case ONLINE -> SessionLabel.destination(s);
			case DISCONNECTED -> s.disconnectReason != null ? s.disconnectReason.getString() : L10n.t("twinly.status.connection_closed");
			default -> s.statusMessage != null ? s.statusMessage.getString() : st.label() + "…";
		};
		line = line.replace('\n', ' ');
		int color = online ? SessionLabel.color() : st == Session.Status.DISCONNECTED ? Theme.DANGER : Theme.WARN;
		float start = wide ? end + 6 : tx;
		float budget = Math.max(1, right - start - 3 - (pending ? 11 : 0));
		float lineY = wide ? mid : mid + 5;
		String display = online ? SessionLabel.fit(line, budget) : Gfx.ellipsize(line, Gfx.S, 7, budget);
		float lineX = wide ? start + (budget - Gfx.width(display, Gfx.S, 7)) / 2 : start;
		Gfx.textMid(g, display, Gfx.S, 7, lineX, lineY, color);
		if (pending) Gfx.icon(g, Icon.WARNING, 8, lineX + Gfx.width(display, Gfx.S, 7) + 6, lineY, Theme.WARN);
		if (hover && hub.hovered(Math.round(start), Math.round(lineY) - 5, Math.round(right - start), 10) && (pending || !display.equals(line))) {
			hub.tooltip(pending ? line + "\n" + L10n.t("twinly.status.pending_screen") : line);
		}
	}
}
