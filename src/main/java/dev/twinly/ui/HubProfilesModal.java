package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.session.LaunchProfiles;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.ARGB;
import org.jspecify.annotations.Nullable;

final class HubProfilesModal implements HubModal {
	private static final int PROFILE_ROW = 30;

	private final HubScreen hub;
	private final TwinlyScreen.TextField name = new TwinlyScreen.TextField(32, cp -> cp >= 32 && cp != 127);
	private LaunchProfiles.@Nullable Profile confirmDelete;

	HubProfilesModal(HubScreen hub) {
		this.hub = hub;
		name.onEnter = this::save;
	}

	@Override
	public int width() {
		return 380;
	}

	@Override
	public int height() {
		return 120 + Math.max(2, Math.min(6, LaunchProfiles.all().size())) * PROFILE_ROW;
	}

	private boolean canSave() {
		return !name.value.isBlank() && !LaunchProfiles.currentLineUp().isEmpty();
	}

	private void save() {
		if (!canSave()) return;
		LaunchProfiles.Profile p = LaunchProfiles.saveCurrent(name.value);
		if (p != null) {
			Notifications.push(Notifications.Kind.OK, L10n.t("twinly.notify.profile_saved"), p.name + " · " + p.summary());
			name.value = "";
			hub.focus(null);
		}
	}

	@Override
	public void draw(GuiGraphicsExtractor g, int x, int y, int w, int h) {
		hub.modalHeader(g, x, y, w, L10n.t("twinly.profiles.title"));
		int ix = x + 16, iw = w - 32;
		int top = y + 36, listH = y + h - 44 - top;
		List<LaunchProfiles.Profile> list = LaunchProfiles.all();
		if (list.isEmpty()) {
			float my = top + listH / 2f;
			Gfx.textCenter(g, L10n.t("twinly.profiles.empty"), Gfx.S, 8, x + w / 2f, my - 6, Theme.TEXT);
			Gfx.textCenter(g, L10n.t("twinly.profiles.empty_sub"), Gfx.R, 7, x + w / 2f, my + 7, Theme.TEXT_DIM);
		} else {
			float off = hub.beginScroll(g, "profiles", ix, top, iw, listH, list.size() * PROFILE_ROW);
			for (int i = 0; i < list.size(); i++) {
				int ry = Math.round(top + i * PROFILE_ROW - off);
				if (ry + PROFILE_ROW >= top && ry <= top + listH) drawProfile(g, list.get(i), ix, ry, iw);
			}
			hub.endScroll(g, "profiles", ix, top, iw, listH);
		}
		int by = y + h - 32;
		String save = L10n.t("twinly.btn.save_current");
		int sw = hub.buttonWidth(save, Icon.ADD);
		hub.field(g, name, ix, by, iw - sw - 6, 20, L10n.t("twinly.profiles.name_placeholder"));
		hub.button(g, ix + iw - sw, by, sw, 20, save, Icon.ADD, TwinlyScreen.Style.SECONDARY, canSave(), this::save);
		if (LaunchProfiles.currentLineUp().isEmpty() && hub.hovered(ix + iw - sw, by, sw, 20)) {
			hub.tooltip(L10n.t("twinly.profiles.no_online"));
		}
	}

	private void drawProfile(GuiGraphicsExtractor g, LaunchProfiles.Profile p, int x, int y, int w) {
		boolean hover = hub.hovered(x, y, w, PROFILE_ROW);
		float t = hub.anim.to(p, hover);
		if (t > 0.01f) Gfx.round(g, x, y + 1, w, PROFILE_ROW - 2, 4, ARGB.multiplyAlpha(0x0DFFFFFF, t));
		float mid = y + PROFILE_ROW / 2f;
		int by = Math.round(mid) - 8;
		float right = x + w - 4;
		if (p == confirmDelete) {
			String del = L10n.t("twinly.btn.delete");
			int dw = hub.buttonWidth(del);
			hub.button(g, Math.round(right) - dw, by, dw, 16, del, 0, TwinlyScreen.Style.DANGER, true, () -> {
				LaunchProfiles.remove(p);
				confirmDelete = null;
			});
			right -= dw + 4;
			hub.iconButton(g, Math.round(right) - 16, by, 16, Icon.CLOSE, Theme.TEXT_DIM, Theme.TEXT, L10n.t("twinly.tip.keep"), () -> confirmDelete = null);
			right -= 20;
			if (!hover) confirmDelete = null;
		} else {
			String launch = L10n.t("twinly.btn.launch");
			int lw = hub.buttonWidth(launch, Icon.PLAY);
			hub.button(g, Math.round(right) - lw, by, lw, 16, launch, Icon.PLAY, TwinlyScreen.Style.PRIMARY, true, () -> {
				if (LaunchProfiles.launch(p) > 0) {
					hub.openModal(null);
					hub.setTab(HubScreen.Tab.SESSIONS);
				}
			});
			right -= lw + 4;
			String edit = L10n.t("twinly.btn.edit");
			int ew = hub.buttonWidth(edit);
			hub.button(g, Math.round(right) - ew, by, ew, 16, edit, 0, TwinlyScreen.Style.SECONDARY, true,
				() -> hub.openModal(new HubProfileEditor(hub, this, p)));
			right -= ew + 4;
			if (hover) {
				hub.iconButton(g, Math.round(right) - 16, by, 16, Icon.TRASH, Theme.TEXT_DIM, Theme.DANGER, L10n.t("twinly.tip.delete_profile"), () -> confirmDelete = p);
				right -= 18;
			}
		}
		float maxW = right - x - 12;
		Gfx.textMid(g, Gfx.ellipsize(p.name, Gfx.S, 8, maxW), Gfx.S, 8, x + 6, mid - 5, Theme.TEXT);
		Gfx.textMid(g, Gfx.ellipsize(p.summary(), Gfx.R, 7, maxW), Gfx.R, 7, x + 6, mid + 6, Theme.TEXT_MUTED);
	}
}
