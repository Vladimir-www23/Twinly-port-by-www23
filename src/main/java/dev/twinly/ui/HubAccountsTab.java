package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.account.Account;
import dev.twinly.account.AccountStore;
import dev.twinly.session.Session;
import dev.twinly.session.SessionManager;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.ARGB;
import org.jspecify.annotations.Nullable;

final class HubAccountsTab {
	private static final SimpleDateFormat DATE = new SimpleDateFormat("dd.MM HH:mm");
	enum Kind { SINGLE, HEADER, SERVER }
	record Row(Account account, @Nullable Session session, Kind kind) {}

	/** The header of a group never represents its first connection or an offline account. */
	static List<Row> rows() {
		List<Row> result = new ArrayList<>();
		for (Account account : AccountStore.all()) addRows(result, account, SessionManager.sessionsOf(account));
		return result;
	}

	static void addRows(List<Row> result, Account account, List<Session> sessions) {
		if (sessions.size() <= 1) {
			result.add(new Row(account, sessions.isEmpty() ? null : sessions.getFirst(), Kind.SINGLE));
		} else {
			result.add(new Row(account, null, Kind.HEADER));
			for (Session session : sessions) result.add(new Row(account, session, Kind.SERVER));
		}
	}

	private final HubScreen hub;
	private @Nullable String confirmRemove;

	HubAccountsTab(HubScreen hub) {
		this.hub = hub;
	}

	void resetConfirm() {
		confirmRemove = null;
	}

	void draw(GuiGraphicsExtractor g, int cx, int cy, int cw, int ch, int right, int top) {
		List<Row> rows = rows();
		int r = hub.action(g, right, top, "Microsoft", Icon.ADD, TwinlyScreen.Style.PRIMARY, () -> hub.openModal(new HubAuthModals.Microsoft(hub, null)));
		hub.action(g, r, top, L10n.t("twinly.account.offline"), Icon.ADD, TwinlyScreen.Style.SECONDARY, () -> hub.openModal(new HubAuthModals.Offline(hub, null)));

		boolean wide = cw >= 380;
		float nameX = cx + 4, typeX = cx + cw * 0.46f, rightX = cx + cw - 4;
		HubScreen.caption(g, L10n.t("twinly.col.nick"), nameX, cy + 4);
		if (wide) HubScreen.caption(g, L10n.t("twinly.col.type"), typeX, cy + 4);
		HubScreen.captionRight(g, L10n.t("twinly.info.state"), rightX, cy + 4);
		int ly = cy + 11;
		Gfx.rect(g, cx, ly, cw, 1f / Gfx.scale(), HubScreen.LINE);
		int footerY = cy + ch - 4;
		int lh = footerY - 10 - ly;
		float offY = hub.beginScroll(g, "accounts", cx, ly + 1, cw, lh, rows.size() * HubScreen.ROW);
		for (int i = 0; i < rows.size(); i++) {
			int y = Math.round(ly + 1 + i * HubScreen.ROW - offY);
			if (y + HubScreen.ROW >= ly && y <= ly + lh) {
				drawRow(g, rows.get(i), cx, y, cw, wide, nameX, typeX, rightX);
			}
		}
		hub.endScroll(g, "accounts", cx, ly + 1, cw, lh, cx + cw + 6);
		hub.footer(g, L10n.t(hub.canAdd() ? "twinly.accounts.footer_connect" : "twinly.accounts.footer_local"), cx, cw, footerY);
	}

	private void drawRow(GuiGraphicsExtractor g, Row row, int x, int y, int w, boolean wide, float nameX, float typeX, float rightX) {
		Account a = row.account();
		Session session = row.session();
		boolean hover = !hub.hasModal() && hub.hovered(x, y, w, HubScreen.ROW);
		float t = hub.anim.to(session != null ? session : a, hover);
		if (t > 0.01f) Gfx.round(g, x, y + 1, w, HubScreen.ROW - 2, 4, ARGB.multiplyAlpha(0x0DFFFFFF, t));
		Gfx.rect(g, x + 4, y + HubScreen.ROW, w - 8, 1f / Gfx.scale(), 0x08FFFFFF);
		float mid = y + HubScreen.ROW / 2f;
		int fs = 14;
		int fx = Math.round(nameX), fy = Math.round(mid) - fs / 2;
		boolean child = row.kind() == Kind.SERVER;
		if (child) {
			Gfx.rect(g, fx + 6, y, 1, HubScreen.ROW, Theme.PANEL_BORDER);
			Gfx.rect(g, fx + 7, mid, 7, 1, Theme.PANEL_BORDER);
			Gfx.icon(g, Icon.SERVER, 8, fx + 23, mid, Theme.TEXT_DIM);
		} else {
			Faces.draw(g, Faces.skin(a.uuid, a.name), fx, fy, fs);
		}

		float right = rightX;
		int by = Math.round(mid) - 8;
		boolean removable = row.kind() == Kind.SINGLE && a.type != Account.Type.LAUNCHER && session == null;
		boolean confirm = removable && a.id.equals(confirmRemove);
		if (session != null) {
			String label = session.isActive() ? L10n.t("twinly.badge.active")
				: session.isPlayable() ? L10n.t("twinly.badge.in_game") : session.status().label();
			int color = session.isActive() ? Theme.ACCENT_HI : Theme.OK;
			if (hover && session.isPlayable()) {
				hub.iconButton(g, Math.round(right) - 16, by, 16, Icon.COMMENT, Theme.TEXT_DIM, Theme.TEXT,
					L10n.t("twinly.tip.chat"), () -> hub.openModal(new HubChatModals.Chat(hub, session)));
				right -= 18;
				if (!session.isActive()) {
					hub.iconButton(g, Math.round(right) - 16, by, 16, Icon.PLAY, Theme.ACCENT_HI, Theme.TEXT,
						L10n.t("twinly.btn.play"), () -> {
							if (SessionManager.switchTo(session)) hub.mc().gui.setScreen(null);
						});
					right -= 18;
				}
			}
			if (wide || !hover || !session.isPlayable()) {
				float lw = Gfx.width(label, Gfx.S, 7);
				Gfx.textRight(g, label, Gfx.S, 7, right, mid, color);
				Gfx.circle(g, right - lw - 6, mid, 2, color);
				right -= lw + 14;
			}
		} else if (hover) {
			if (removable) {
				if (confirm) {
					String del = L10n.t("twinly.btn.delete");
					int dw = hub.buttonWidth(del);
					hub.button(g, Math.round(right) - dw, by, dw, 16, del, 0, TwinlyScreen.Style.DANGER, true, () -> {
						if (SessionManager.sessionOf(a) != null) return;
						AccountStore.remove(a);
						confirmRemove = null;
						Notifications.push(Notifications.Kind.INFO, L10n.t("twinly.notify.account_removed"), a.name);
					});
					right -= dw + 4;
					hub.iconButton(g, Math.round(right) - 16, by, 16, Icon.CLOSE, Theme.TEXT_DIM, Theme.TEXT, L10n.t("twinly.tip.keep"), () -> confirmRemove = null);
					right -= 20;
				} else {
					hub.iconButton(g, Math.round(right) - 16, by, 16, Icon.TRASH, Theme.TEXT_DIM, Theme.DANGER, L10n.t("twinly.tip.delete_account"), () -> confirmRemove = a.id);
					right -= 20;
				}
			}
		} else if (row.kind() == Kind.SINGLE) {
			String last = a.lastUsedAt > 0 ? DATE.format(new Date(a.lastUsedAt)) : "-";
			Gfx.textRight(g, last, Gfx.R, 7, right, mid, Theme.TEXT_MUTED);
			right -= Gfx.width(last, Gfx.R, 7) + 8;
		}
		if (!child && hub.canAdd() && !confirm) {
			String connect = L10n.t("twinly.btn.connect");
			Runnable open = () -> hub.openModal(new HubConnectModal(hub, a));
			int width = hub.buttonWidth(connect, Icon.PLUG);
			if (hover && session == null && right - width >= x + 95) {
				hub.button(g, Math.round(right) - width, by, width, 16, connect, Icon.PLUG, TwinlyScreen.Style.PRIMARY, true, open);
				right -= width + 6;
			} else {
				hub.iconButton(g, Math.round(right) - 16, by, 16, Icon.PLUG, Theme.ACCENT_HI, Theme.TEXT, connect, open);
				right -= 20;
			}
		}
		if (!hover && confirm) confirmRemove = null;

		float tx = child ? fx + 34 : fx + fs + 7;
		float nameMax = (wide && !child ? Math.min(typeX, right) : right) - tx - 8;
		if (session == null) {
			String name = a.name;
			if (!wide && a.type == Account.Type.LAUNCHER) name += " · " + a.typeLabel();
			Gfx.textMid(g, Gfx.ellipsize(name, Gfx.S, 8, nameMax), Gfx.S, 8, tx, mid, Theme.TEXT);
		} else {
			float serverX = tx;
			if (!child) {
				// A long nickname must not push the server address completely out of view.
				String name = Gfx.ellipsize(a.name, Gfx.S, 8, nameMax * 0.48f);
				Gfx.textMid(g, name, Gfx.S, 8, tx, mid - 5, Theme.TEXT);
				serverX += Gfx.width(name, Gfx.S, 8) + 5;
			}
			String address = Gfx.ellipsize(session.serverAddress(), Gfx.S, 7, tx + nameMax - serverX);
			Gfx.textMid(g, address, Gfx.S, 7, serverX, mid - 5, child ? Theme.TEXT : Theme.ACCENT_HI);
			String stats = AccountLoadDisplay.summary(session, hub.mc());
			Gfx.textMid(g, Gfx.ellipsize(stats, Gfx.R, 7, nameMax), Gfx.R, 7, tx, mid + 5, Theme.TEXT_DIM);
			if (hover && hub.hovered(x, y, Math.max(1, Math.round(tx + nameMax) - x), HubScreen.ROW)) {
				hub.tooltip(a.name + " · " + session.serverAddress() + "\n" + AccountLoadDisplay.detail(session, hub.mc()));
			}
		}
		if (!child && wide && typeX < right - 20) {
			Gfx.circle(g, typeX + 2, mid, 2, a.isOffline() ? Theme.WARN : Theme.INFO);
			String type = a.typeLabel();
			Gfx.textMid(g, Gfx.ellipsize(type, Gfx.R, 7, right - typeX - 16), Gfx.R, 7, typeX + 8, mid, Theme.TEXT_DIM);
		}
	}
}
