package dev.twinly.ui;

import dev.twinly.TwinlyClient;
import dev.twinly.L10n;
import dev.twinly.account.Account;
import dev.twinly.account.AccountStore;
import dev.twinly.session.LanWorld;
import dev.twinly.session.Session;
import dev.twinly.session.SessionConnector;
import dev.twinly.session.SessionEndpoint;
import dev.twinly.session.SessionManager;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import net.minecraft.util.ARGB;
import org.jspecify.annotations.Nullable;

final class HubConnectModal implements HubModal {
	private record ServerOption(String title, String subtitle, @Nullable ServerData data) {}

	private final HubScreen hub;
	private final @Nullable LanWorld lan;
	private final List<ServerOption> servers = new ArrayList<>();
	private final TwinlyScreen.TextField address = new TwinlyScreen.TextField(253, cp -> cp > 32 && cp < 127);
	private final Set<String> chosen = new LinkedHashSet<>();
	private int selected;
	private boolean dropdown;

	HubConnectModal(HubScreen hub, @Nullable Account preselect) {
		this(hub, preselect, null);
	}

	HubConnectModal(HubScreen hub, @Nullable Account preselect, @Nullable LanWorld lan) {
		this.hub = hub;
		this.lan = lan;
		if (lan != null) {
			// Locked to the manually opened world, not an editable multiplayer target.
			ServerData local = lan.server();
			servers.add(new ServerOption(local.name, local.ip, local));
			return;
		}
		Set<SessionEndpoint> seen = new LinkedHashSet<>();
		ServerData current = hub.mc().getCurrentServer();
		if (current != null && !(LanWorld.hosting() && current.isLan())) {
			servers.add(new ServerOption(L10n.t("twinly.connect.current_server"), current.ip, current));
			seen.add(SessionEndpoint.of(current.ip));
		}
		for (Session s : SessionManager.sessions()) {
			ServerData d = s.serverData;
			if (s.closed || d == null || (LanWorld.hosting() && !LanWorld.external(s)) || !seen.add(SessionEndpoint.of(d.ip))) continue;
			servers.add(new ServerOption(L10n.t("twinly.connect.where_plays", s.name()), d.ip, d));
		}
		try {
			ServerList saved = new ServerList(hub.mc());
			saved.load();
			for (int i = 0; i < saved.size(); i++) {
				ServerData d = saved.get(i);
				if (!seen.add(SessionEndpoint.of(d.ip))) continue;
				servers.add(new ServerOption(d.name == null || d.name.isBlank() ? d.ip : d.name, d.ip, d));
			}
		} catch (Exception e) {
			TwinlyClient.LOGGER.warn("Could not read the server list", e);
		}
		servers.add(new ServerOption(L10n.t("twinly.connect.other_address"), L10n.t("twinly.connect.other_address_sub"), null));
		address.onEnter = this::connect;
		if (preselect != null) {
			chosen.add(preselect.id);
			for (int i = 0; i < servers.size(); i++) {
				ServerData server = servers.get(i).data;
				if (server == null || SessionManager.sessionOf(preselect, SessionEndpoint.of(server.ip)) == null) {
					selected = i;
					break;
				}
			}
		}
	}

	@Override
	public void opened() {
		if (custom()) hub.focus(address);
	}

	void choose(Account a) {
		if (lan != null) chosen.clear();
		chosen.add(a.id);
	}

	private List<Account> candidates(@Nullable ServerData target) {
		SessionEndpoint endpoint = target == null ? null : SessionEndpoint.of(target.ip);
		List<Account> list = new ArrayList<>();
		for (Account a : AccountStore.all()) {
			if (lan != null && !lan.accepts(a)) continue;
			if (endpoint == null || SessionManager.sessionOf(a, endpoint) == null) list.add(a);
		}
		return list;
	}

	@Override
	public int width() {
		return 340;
	}

	@Override
	public int height() {
		int n = Math.clamp(AccountStore.all().size(), 2, 7);
		return 150 + (custom() ? 26 : 0) + n * 22;
	}

	@Override
	public boolean fitHeight() { return true; }

	private boolean custom() {
		return servers.get(selected).data == null;
	}

	private @Nullable ServerData target() {
		ServerOption o = servers.get(selected);
		if (o.data != null) return o.data;
		String ip = address.value.trim();
		return ip.isEmpty() ? null : new ServerData(ip, ip, ServerData.Type.OTHER);
	}

	private void connect() {
		if (SessionConnector.isForegroundBusy()) return;
		ServerData target = target();
		if (target == null || chosen.isEmpty() || (lan != null && chosen.size() != 1)) return;
		int started = 0;
		for (Account a : candidates(target)) {
			if (!chosen.contains(a.id)) continue;
			String err = lan == null ? SessionConnector.connect(a, target) : SessionConnector.connectLocal(a, lan);
			if (err != null) Notifications.push(Notifications.Kind.DANGER, L10n.t("twinly.notify.account_failed", a.name), err);
			else started++;
		}
		if (started > 0) {
			Notifications.push(Notifications.Kind.INFO, L10n.t("twinly.notify.connecting_count", L10n.accounts(started)), target.ip);
			hub.openModal(null);
			hub.setTab(HubScreen.Tab.SESSIONS);
		}
	}

	private void connectForeground() {
		if (lan != null || LanWorld.hosting()) return;
		ServerData target = target();
		if (target == null) return;
		List<Account> selected = candidates(target).stream().filter(a -> chosen.contains(a.id)).toList();
		if (selected.size() != 1) return;
		Account account = selected.getFirst();
		String error = SessionConnector.connectForeground(account, target,
			new HubScreen(new TitleScreen(), HubScreen.Tab.SESSIONS),
			() -> hub.mc().gui.screen() == hub && hub.isModal(this));
		if (error != null) Notifications.push(Notifications.Kind.DANGER, L10n.t("twinly.notify.account_failed", account.name), error);
	}

	@Override
	public void draw(GuiGraphicsExtractor g, int x, int y, int w, int h) {
		hub.modalHeader(g, x, y, w, L10n.t(lan == null ? "twinly.connect.title" : "twinly.lan.connect"));
		int ix = x + 16, iw = w - 32;
		int yy = y + 38;
		HubScreen.caption(g, L10n.t("twinly.col.server"), ix, yy + 3);
		yy += 11;
		int selY = yy;
		ServerOption cur = servers.get(selected);
		boolean selHover = lan == null && !dropdown && hub.hovered(ix, selY, iw, 22);
		Gfx.panel(g, ix, selY, iw, 22, 5, selHover || dropdown ? Theme.CONTROL_HOVER : Theme.CONTROL, dropdown ? Theme.ACCENT : 0x14FFFFFF);
		Gfx.icon(g, cur.data == null ? Icon.ADD : Icon.SERVER, 8, ix + 11, selY + 11, Theme.TEXT_DIM);
		Gfx.textMid(g, Gfx.ellipsize(cur.title, Gfx.S, 8, iw * 0.55f), Gfx.S, 8, ix + 21, selY + 11, Theme.TEXT);
		Gfx.textRight(g, Gfx.ellipsize(cur.subtitle, Gfx.R, 7, iw * 0.35f), Gfx.R, 7, ix + iw - 22, selY + 11, Theme.TEXT_MUTED);
		if (lan == null) {
			Gfx.icon(g, Icon.CHEVRON_DOWN, 8, ix + iw - 11, selY + 11, Theme.TEXT_DIM);
			hub.hit(ix, selY, iw, 22, () -> dropdown = !dropdown);
		}
		yy += 26;
		if (custom()) {
			hub.field(g, address, ix, yy, iw, 20, L10n.t("twinly.connect.address_placeholder"));
			yy += 26;
		}

		ServerData target = target();
		List<Account> list = candidates(target);
		int selectedCount = (int) list.stream().filter(a -> chosen.contains(a.id)).count();
		HubScreen.caption(g, L10n.t("twinly.col.accounts"), ix, yy + 6);
		if (lan == null && list.size() > 1) {
			boolean all = selectedCount == list.size();
			String toggle = L10n.t(all ? "twinly.btn.deselect_all" : "twinly.btn.select_all");
			float tw = Gfx.width(toggle, Gfx.S, 7);
			int thx = Math.round(ix + iw - tw) - 4;
			boolean th = !dropdown && hub.hovered(thx, yy, Math.round(tw) + 8, 12);
			Gfx.textMid(g, toggle, Gfx.S, 7, ix + iw - tw, yy + 6, th ? Theme.ACCENT_HI : Theme.ACCENT);
			if (!dropdown) {
				hub.hit(thx, yy, Math.round(tw) + 8, 12, () -> {
					if (all) list.forEach(a -> chosen.remove(a.id));
					else list.forEach(a -> chosen.add(a.id));
				});
			}
		}
		yy += 14;
		int listH = Math.max(1, y + h - 66 - yy);
		if (list.isEmpty()) {
			float my = yy + listH / 2f;
			String none = lan != null ? L10n.t(lan.equals(LanWorld.current()) ? "twinly.lan.no_accounts" : "twinly.lan.expired")
				: L10n.t(AccountStore.all().isEmpty() ? "twinly.connect.no_accounts" : "twinly.connect.all_online");
			Gfx.textCenter(g, none, Gfx.S, 8, x + w / 2f, my - 6, Theme.TEXT);
			Gfx.textCenter(g, L10n.t(lan == null ? "twinly.connect.add_below" : "twinly.lan.add"), Gfx.R, 7, x + w / 2f, my + 7, Theme.TEXT_DIM);
		} else {
			float off = hub.beginScroll(g, "add-list", ix, yy, iw, listH, list.size() * 22);
			for (int i = 0; i < list.size(); i++) {
				Account a = list.get(i);
				int ry = Math.round(yy + i * 22 - off);
				if (ry + 22 < yy || ry > yy + listH) continue;
				boolean on = chosen.contains(a.id);
				boolean hov = !dropdown && hub.hovered(ix, ry, iw, 20);
				float t = hub.anim.to("pick:" + a.id, on ? 1f : hov ? 0.6f : 0f, 16f);
				Gfx.round(g, ix, ry, iw, 20, 5, ARGB.multiplyAlpha(0x12FFFFFF, t));
				hub.checkbox(g, a.id, ix + 6, ry + 5, on);
				Faces.draw(g, Faces.skin(a.uuid, a.name), ix + 22, ry + 3, 14);
				Gfx.textMid(g, Gfx.ellipsize(a.name, Gfx.R, 8, iw - 110), Gfx.R, 8, ix + 42, ry + 10, Theme.TEXT);
				Gfx.textRight(g, a.typeLabel(), Gfx.R, 7, ix + iw - 8, ry + 10, a.isOffline() ? Theme.WARN : Theme.TEXT_MUTED);
				if (!dropdown) {
					hub.hit(ix, ry, iw, 20, () -> {
						if (!chosen.remove(a.id)) choose(a);
					});
				}
			}
			hub.endScroll(g, "add-list", ix, yy, iw, listH);
		}

		int by = y + h - 32;
		boolean foregroundBusy = SessionConnector.isForegroundBusy();
		if (lan == null && !LanWorld.hosting()) {
			String foregroundLabel = L10n.t(foregroundBusy ? "twinly.connect.preparing" : "twinly.btn.connect_foreground");
			int foregroundW = Math.min(hub.buttonWidth(foregroundLabel), iw);
			int foregroundX = ix + iw - foregroundW;
			hub.button(g, foregroundX, by - 24, foregroundW, 20, foregroundLabel, 0, TwinlyScreen.Style.SECONDARY,
				target != null && selectedCount == 1 && !foregroundBusy, this::connectForeground);
			if (hub.hovered(foregroundX, by - 24, foregroundW, 20) && !dropdown) {
				hub.tooltip(L10n.t(selectedCount == 1 ? "twinly.tip.foreground_manual" : "twinly.tip.foreground_one"));
			}
		}
		String go = lan != null || selectedCount == 0 ? L10n.t("twinly.btn.connect") : L10n.t("twinly.btn.connect_count", selectedCount);
		int gw = hub.buttonWidth(go);
		hub.button(g, ix + iw - gw, by, gw, 20, go, 0, TwinlyScreen.Style.PRIMARY,
			target != null && selectedCount > 0 && !foregroundBusy, this::connect);
		int nx = ix;
		String off = L10n.t("twinly.account.offline");
		int ow = hub.buttonWidth(off, Icon.ADD);
		hub.button(g, nx, by, ow, 20, off, Icon.ADD, TwinlyScreen.Style.SECONDARY, true, () -> hub.openModal(new HubAuthModals.Offline(hub, this)));
		nx += ow + 6;
		int mw = hub.buttonWidth("Microsoft", Icon.ADD);
		if (nx + mw < ix + iw - gw - 6) {
			hub.button(g, nx, by, mw, 20, "Microsoft", Icon.ADD, TwinlyScreen.Style.SECONDARY, true, () -> hub.openModal(new HubAuthModals.Microsoft(hub, this)));
		}
		if (target == null && selectedCount > 0 && hub.hovered(ix + iw - gw, by, gw, 20)) hub.tooltip(L10n.t("twinly.tip.enter_address"));
		if (target != null && selectedCount == 0 && hub.hovered(ix + iw - gw, by, gw, 20)) hub.tooltip(L10n.t("twinly.tip.pick_accounts"));

		if (dropdown) {
			int oy = selY + 24;
			int shown = Math.min(servers.size(), 6);
			int oh = Math.min(shown * 22 + 6, y + h - oy - 8);
			Gfx.shadow(g, ix, oy, iw, oh, 6, 8, 1f);
			Gfx.panel(g, ix, oy, iw, oh, 6, 0xFF17171F, 0x24FFFFFF);
			hub.hit(ix, oy, iw, oh, () -> {});
			float off2 = hub.beginScroll(g, "servers", ix, oy + 3, iw, oh - 6, servers.size() * 22);
			for (int i = 0; i < servers.size(); i++) {
				ServerOption o = servers.get(i);
				int ry = Math.round(oy + 3 + i * 22 - off2);
				if (ry + 22 < oy || ry > oy + oh) continue;
				boolean hov = hub.hovered(ix + 3, ry, iw - 6, 22);
				if (hov || i == selected) Gfx.round(g, ix + 3, ry, iw - 6, 22, 4, i == selected ? Theme.ACCENT_SOFT : 0x14FFFFFF);
				Gfx.icon(g, o.data == null ? Icon.ADD : Icon.SERVER, 8, ix + 13, ry + 11, Theme.TEXT_DIM);
				Gfx.textMid(g, Gfx.ellipsize(o.title, Gfx.S, 8, iw * 0.55f), Gfx.S, 8, ix + 23, ry + 11, Theme.TEXT);
				Gfx.textRight(g, Gfx.ellipsize(o.subtitle, Gfx.R, 7, iw * 0.35f), Gfx.R, 7, ix + iw - 10, ry + 11, Theme.TEXT_MUTED);
				int idx = i;
				hub.hit(ix + 3, ry, iw - 6, 22, () -> {
					selected = idx;
					dropdown = false;
					hub.resetScroll("add-list");
					if (custom()) hub.focus(address);
				});
			}
			hub.endScroll(g, "servers", ix, oy + 3, iw, oh - 6);
		}
	}
}
