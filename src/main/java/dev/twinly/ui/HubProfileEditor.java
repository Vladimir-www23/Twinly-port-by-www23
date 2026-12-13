package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.account.Account;
import dev.twinly.account.AccountStore;
import dev.twinly.session.LaunchProfiles;
import dev.twinly.session.SessionEndpoint;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import org.jspecify.annotations.Nullable;

final class HubProfileEditor implements HubModal {
	private record Target(String accountId, SessionEndpoint server) {}

	private static final class Row {
		String accountId;
		final LaunchProfiles.Entry original;
		final TwinlyScreen.TextField address = new TwinlyScreen.TextField(253, cp -> cp > 32 && cp < 127);

		Row(LaunchProfiles.Entry original) {
			this.original = original;
			accountId = original.accountId();
			address.value = original.serverIp();
		}

		LaunchProfiles.Entry entry() {
			String ip = address.value.strip();
			String serverName = ip.equals(original.serverIp()) ? original.serverName() : ip;
			return new LaunchProfiles.Entry(accountId, serverName, ip);
		}
	}

	private final HubScreen hub;
	private final HubModal parent;
	private final LaunchProfiles.Profile profile;
	private final TwinlyScreen.TextField name = new TwinlyScreen.TextField(32, cp -> cp >= 32 && cp != 127);
	private final List<Row> rows = new ArrayList<>();

	HubProfileEditor(HubScreen hub, HubModal parent, LaunchProfiles.Profile profile) {
		this.hub = hub;
		this.parent = parent;
		this.profile = profile;
		name.value = profile.name;
		profile.entries.forEach(entry -> rows.add(new Row(entry)));
	}

	@Override public int width() { return 440; }
	@Override public int height() { return 130 + Math.clamp(rows.size(), 2, 7) * 25; }
	@Override public boolean fitHeight() { return true; }
	@Override public HubModal back() { return parent; }

	private String validationKey() {
		if (name.value.isBlank() || rows.isEmpty()) return "twinly.profiles.edit_required";
		if (!LaunchProfiles.nameAvailable(profile, name.value)) return "twinly.profiles.edit_duplicate_name";
		Set<Target> targets = new HashSet<>();
		for (Row row : rows) {
			String address = row.address.value.strip();
			if (address.isBlank() || (!address.equals(row.original.serverIp()) && !ServerAddress.isValidAddress(address))) {
				return "twinly.profiles.edit_invalid_address";
			}
			if (!targets.add(new Target(row.accountId, SessionEndpoint.of(address)))) return "twinly.profiles.edit_duplicate_entry";
		}
		return "";
	}

	private void save() {
		if (!validationKey().isEmpty()) return;
		if (LaunchProfiles.update(profile, name.value, rows.stream().map(Row::entry).toList())) {
			Notifications.push(Notifications.Kind.OK, L10n.t("twinly.notify.profile_saved"), profile.name + " · " + profile.summary());
			hub.openModal(parent);
		} else {
			Notifications.push(Notifications.Kind.DANGER, L10n.t("twinly.profiles.edit_save_failed"), profile.name);
		}
	}

	@Override
	public void draw(GuiGraphicsExtractor g, int x, int y, int w, int h) {
		hub.modalHeader(g, x, y, w, L10n.t("twinly.profiles.edit_title"));
		int ix = x + 16, iw = w - 32;
		hub.field(g, name, ix, y + 37, iw, 20, L10n.t("twinly.profiles.name_placeholder"));
		int top = y + 76, listH = y + h - 48 - top;
		int accountWidth = iw / 3;
		HubScreen.caption(g, L10n.t("twinly.col.accounts"), ix, top - 7);
		HubScreen.caption(g, L10n.t("twinly.col.server"), ix + accountWidth + 6, top - 7);
		float scroll = hub.beginScroll(g, "profile-entries", ix, top, iw, listH, rows.size() * 25);
		for (int i = 0; i < rows.size(); i++) {
			int ry = Math.round(top + i * 25 - scroll);
			if (ry + 25 < top || ry > top + listH) continue;
			Row row = rows.get(i);
			Account account = AccountStore.byId(row.accountId);
			String label = account != null ? account.name : L10n.t("twinly.profiles.edit_missing_account");
			hub.button(g, ix, ry, accountWidth, 20, Gfx.ellipsize(label, Gfx.S, 8, accountWidth - 20), Icon.ACCOUNT,
				TwinlyScreen.Style.SECONDARY, !AccountStore.all().isEmpty(), () -> hub.openModal(new AccountPicker(row)));
			hub.field(g, row.address, ix + accountWidth + 6, ry, iw - accountWidth - 32, 20, L10n.t("twinly.connect.address_placeholder"));
			hub.iconButton(g, ix + iw - 20, ry, 20, Icon.TRASH, Theme.TEXT_DIM, Theme.DANGER,
				L10n.t("twinly.profiles.edit_remove_entry"), () -> {
					rows.remove(row);
					hub.focus(null);
				});
		}
		hub.endScroll(g, "profile-entries", ix, top, iw, listH);
		String validation = validationKey();
		if (!validation.isEmpty()) HubScreen.caption(g, L10n.t(validation), ix, y + h - 41);
		int by = y + h - 29;
		String add = L10n.t("twinly.profiles.edit_add_entry");
		hub.button(g, ix, by, hub.buttonWidth(add, Icon.ADD), 20, add, Icon.ADD, TwinlyScreen.Style.SECONDARY,
			!AccountStore.all().isEmpty(), () -> hub.openModal(new AccountPicker(null)));
		String save = L10n.t("twinly.btn.save");
		int sw = hub.buttonWidth(save, Icon.CHECK);
		hub.button(g, ix + iw - sw, by, sw, 20, save, Icon.CHECK, TwinlyScreen.Style.PRIMARY, validation.isEmpty(), this::save);
	}

	private final class AccountPicker implements HubModal {
		private final @Nullable Row row;
		AccountPicker(@Nullable Row row) { this.row = row; }

		@Override public int width() { return 310; }
		@Override public int height() { return 48 + Math.clamp(AccountStore.all().size(), 2, 8) * 25; }
		@Override public HubModal back() { return HubProfileEditor.this; }
		@Override public boolean fitHeight() { return true; }

		@Override
		public void draw(GuiGraphicsExtractor g, int x, int y, int w, int h) {
			hub.modalHeader(g, x, y, w, L10n.t("twinly.profiles.edit_pick_account"));
			List<Account> accounts = AccountStore.all();
			int ix = x + 16, iw = w - 32, top = y + 35, listH = h - 44;
			float scroll = hub.beginScroll(g, "profile-accounts", ix, top, iw, listH, accounts.size() * 25);
			for (int i = 0; i < accounts.size(); i++) {
				int ry = Math.round(top + i * 25 - scroll);
				if (ry + 25 < top || ry > top + listH) continue;
				Account account = accounts.get(i);
				hub.button(g, ix, ry, iw, 20, account.name, Icon.ACCOUNT, TwinlyScreen.Style.SECONDARY, true, () -> select(account));
			}
			hub.endScroll(g, "profile-accounts", ix, top, iw, listH);
		}

		private void select(Account account) {
			Row updated = row;
			if (updated == null) {
				updated = new Row(new LaunchProfiles.Entry(account.id, "", ""));
				rows.add(updated);
				hub.scrollToEnd("profile-entries");
			} else {
				updated.accountId = account.id;
			}
			hub.openModal(HubProfileEditor.this);
			hub.focus(updated.address);
		}
	}
}
