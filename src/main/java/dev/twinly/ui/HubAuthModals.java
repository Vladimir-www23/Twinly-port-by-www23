package dev.twinly.ui;

import com.mojang.blaze3d.Blaze3D;
import dev.twinly.L10n;
import dev.twinly.account.Account;
import dev.twinly.account.AccountAuth;
import dev.twinly.account.AccountStore;
import java.net.URI;
import java.util.concurrent.CancellationException;
import java.util.regex.Pattern;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.UUIDUtil;
import net.raphimc.minecraftauth.msa.model.MsaDeviceCode;
import org.jspecify.annotations.Nullable;

final class HubAuthModals {
	private HubAuthModals() {}

	static final class Offline implements HubModal {
		private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{3,16}");

		private final HubScreen hub;
		private final TwinlyScreen.TextField nick = new TwinlyScreen.TextField(16,
			cp -> (cp >= 'a' && cp <= 'z') || (cp >= 'A' && cp <= 'Z') || (cp >= '0' && cp <= '9') || cp == '_');
		private final @Nullable HubConnectModal back;

		Offline(HubScreen hub, @Nullable HubConnectModal back) {
			this.hub = hub;
			this.back = back;
			nick.onEnter = this::create;
		}

		@Override
		public void opened() {
			hub.focus(nick);
		}

		@Override
		public @Nullable HubModal back() {
			return back;
		}

		@Override
		public int width() {
			return 300;
		}

		@Override
		public int height() {
			return 140;
		}

		private @Nullable String problem() {
			String n = nick.value;
			if (n.isEmpty()) return null;
			if (n.length() < 3) return L10n.t("twinly.offline.too_short");
			if (AccountStore.all().stream().anyMatch(a -> a.isOffline() && a.name.equalsIgnoreCase(n))) {
				return L10n.t("twinly.offline.duplicate");
			}
			return null;
		}

		private boolean valid() {
			return NAME.matcher(nick.value).matches() && problem() == null;
		}

		private void create() {
			if (!valid()) return;
			Account a = AccountAuth.createOffline(nick.value);
			Notifications.push(Notifications.Kind.OK, L10n.t("twinly.notify.account_added"), L10n.t("twinly.offline.added_sub", nick.value));
			if (back != null) back.choose(a);
			hub.openModal(back);
		}

		@Override
		public void draw(GuiGraphicsExtractor g, int x, int y, int w, int h) {
			hub.modalHeader(g, x, y, w, L10n.t("twinly.offline.title"));
			int ix = x + 16, iw = w - 32;
			Gfx.textMid(g, Gfx.ellipsize(L10n.t("twinly.offline.subtitle"), Gfx.R, 7, iw), Gfx.R, 7, ix, y + 40, Theme.TEXT_DIM);
			hub.field(g, nick, ix, y + 52, iw - 30, 22, L10n.t("twinly.offline.placeholder"));
			String n = nick.value.isEmpty() ? "Steve" : nick.value;
			Faces.draw(g, Faces.skin(UUIDUtil.createOfflinePlayerUUID(n), n), ix + iw - 22, y + 53, 20);
			String why = problem();
			if (why != null) Gfx.textMid(g, why, Gfx.R, 7, ix, y + 84, Theme.DANGER);
			int by = y + h - 32;
			String cancel = L10n.t(back != null ? "twinly.btn.back" : "twinly.btn.cancel");
			hub.button(g, ix, by, hub.buttonWidth(cancel), 20, cancel, TwinlyScreen.Style.GHOST, () -> hub.openModal(back));
			String add = L10n.t(back != null ? "twinly.btn.add_select" : "twinly.btn.add");
			hub.button(g, ix + iw - hub.buttonWidth(add), by, hub.buttonWidth(add), 20, add, 0, TwinlyScreen.Style.PRIMARY, valid(), this::create);
		}
	}

	static final class Microsoft implements HubModal {
		private final HubScreen hub;
		private final AccountAuth.DeviceLogin login;
		private final @Nullable HubConnectModal back;
		private volatile @Nullable MsaDeviceCode code;
		private volatile @Nullable Account done;
		private volatile @Nullable String error;
		private volatile long doneAt;
		private boolean copied;

		Microsoft(HubScreen hub, @Nullable HubConnectModal back) {
			this.hub = hub;
			this.back = back;
			this.login = AccountAuth.loginMicrosoft(c -> this.code = c);
			this.login.result.whenComplete((account, err) -> {
				if (account != null) {
					this.doneAt = System.currentTimeMillis();
					this.done = account;
				} else if (err != null && !(err instanceof CancellationException)) {
					Throwable cause = err.getCause() != null ? err.getCause() : err;
					this.error = cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
				}
			});
		}

		@Override
		public @Nullable HubModal back() {
			return back;
		}

		@Override
		public int width() {
			return 320;
		}

		@Override
		public int height() {
			return 190;
		}

		@Override
		public void tick() {
			Account a = done;
			if (a != null && System.currentTimeMillis() - doneAt > 1400 && hub.isModal(this)) {
				if (back != null) back.choose(a);
				hub.openModal(back);
			}
		}

		@Override
		public void closed() {
			if (done == null) login.cancel();
		}

		@Override
		public void draw(GuiGraphicsExtractor g, int x, int y, int w, int h) {
			hub.modalHeader(g, x, y, w, L10n.t("twinly.ms.title"));
			float cx = x + w / 2f;
			Account account = done;
			MsaDeviceCode c = code;
			if (account != null) {
				Gfx.circle(g, cx, y + 80, 16, Theme.OK);
				Gfx.icon(g, Icon.CHECK, 12, cx, y + 80, 0xFF0D0D13);
				Gfx.textCenter(g, L10n.t("twinly.ms.done", account.name), Gfx.S, 8, cx, y + 112, Theme.TEXT);
				return;
			}
			if (error != null) {
				Gfx.icon(g, Icon.ERROR, 12, cx, y + 62, Theme.DANGER);
				Gfx.textCenter(g, L10n.t("twinly.ms.failed"), Gfx.S, 8, cx, y + 82, Theme.TEXT);
				Gfx.textCenter(g, Gfx.ellipsize(error, Gfx.R, 7, w - 40), Gfx.R, 7, cx, y + 96, Theme.TEXT_DIM);
				String close = L10n.t(back != null ? "twinly.btn.back" : "twinly.btn.close");
				hub.button(g, Math.round(cx) - 45, y + h - 32, 90, 20, close, TwinlyScreen.Style.SECONDARY, () -> hub.openModal(back));
				return;
			}
			if (c == null) {
				Gfx.dots(g, cx - 5, y + 84, Theme.ACCENT_HI);
				Gfx.textCenter(g, L10n.t("twinly.ms.getting_code"), Gfx.R, 8, cx, y + 102, Theme.TEXT_DIM);
				return;
			}
			Gfx.textCenter(g, L10n.t("twinly.ms.enter_code"), Gfx.R, 7, cx, y + 42, Theme.TEXT_DIM);
			String userCode = c.getUserCode();
			float codeW = Gfx.width(userCode, Gfx.S, 13) + 40;
			Gfx.panel(g, cx - codeW / 2f, y + 54, codeW, 32, 7, Theme.FIELD, Theme.ACCENT);
			Gfx.textCenter(g, userCode, Gfx.S, 13, cx, y + 70, Theme.TEXT);

			String open = L10n.t("twinly.ms.open_page");
			int ow = hub.buttonWidth(open, Icon.LINK);
			String copy = L10n.t(copied ? "twinly.ms.copied" : "twinly.ms.copy");
			int cw = hub.buttonWidth(copy, Icon.COPY);
			int bx = Math.round(cx - (ow + cw + 6) / 2f);
			hub.button(g, bx, y + 96, ow, 20, open, Icon.LINK, TwinlyScreen.Style.PRIMARY, true, () -> {
				hub.mc().keyboardHandler.setClipboard(userCode);
				copied = true;
				Blaze3D.openUri(URI.create(c.getDirectVerificationUri()));
			});
			hub.button(g, bx + ow + 6, y + 96, cw, 20, copy, copied ? Icon.CHECK : Icon.COPY, TwinlyScreen.Style.SECONDARY, true, () -> {
				hub.mc().keyboardHandler.setClipboard(userCode);
				copied = true;
			});
			Gfx.dots(g, x + 16, y + 134, Theme.ACCENT_HI);
			Gfx.textMid(g, L10n.t("twinly.ms.waiting"), Gfx.R, 7, x + 32, y + 134, Theme.TEXT_DIM);
			Gfx.textMid(g, Gfx.ellipsize(c.getVerificationUri(), Gfx.R, 7, w - 32), Gfx.R, 7, x + 16, y + 148, Theme.TEXT_MUTED);
			Gfx.textMid(g, Gfx.ellipsize(L10n.t("twinly.ms.password_note"), Gfx.R, 7, w - 32),
				Gfx.R, 7, x + 16, y + h - 14, Theme.TEXT_MUTED);
		}
	}
}
