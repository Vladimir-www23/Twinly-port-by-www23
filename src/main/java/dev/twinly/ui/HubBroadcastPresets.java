package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.session.BroadcastPresets;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.jspecify.annotations.Nullable;

final class HubBroadcastPresets implements HubModal {
	private static final int ROW_HEIGHT = 31;
	private final HubScreen hub;
	private final HubChatModals.Broadcast broadcast;
	private final String draft;
	private BroadcastPresets.@Nullable Preset confirmDelete;

	HubBroadcastPresets(HubScreen hub, HubChatModals.Broadcast broadcast, String draft) {
		this.hub = hub;
		this.broadcast = broadcast;
		this.draft = draft;
	}

	@Override public int width() { return 400; }
	@Override public int height() { return 90 + Math.clamp(BroadcastPresets.all().size(), 2, 7) * ROW_HEIGHT; }
	@Override public boolean fitHeight() { return true; }
	@Override public HubModal back() { return broadcast; }

	@Override
	public void draw(GuiGraphicsExtractor g, int x, int y, int w, int h) {
		hub.modalHeader(g, x, y, w, L10n.t("twinly.broadcast.presets"));
		int ix = x + 16, iw = w - 32, top = y + 56, listH = h - 97;
		int selected = broadcast.chosenCount();
		HubScreen.caption(g, L10n.t("twinly.broadcast.preset_targets", selected), ix, y + 42);
		List<BroadcastPresets.Preset> presets = BroadcastPresets.all();
		if (presets.isEmpty()) {
			Gfx.textCenter(g, L10n.t("twinly.broadcast.presets_empty"), Gfx.R, 8, x + w / 2f, top + listH / 2f, Theme.TEXT_DIM);
		} else {
			float scroll = hub.beginScroll(g, "broadcast-presets", ix, top, iw, listH, presets.size() * ROW_HEIGHT);
			for (int i = 0; i < presets.size(); i++) {
				int ry = Math.round(top + i * ROW_HEIGHT - scroll);
				if (ry + ROW_HEIGHT >= top && ry <= top + listH) drawPreset(g, presets.get(i), ix, ry, iw, selected > 0);
			}
			hub.endScroll(g, "broadcast-presets", ix, top, iw, listH);
		}
		String add = L10n.t("twinly.broadcast.preset_new");
		hub.button(g, ix, y + h - 31, hub.buttonWidth(add, Icon.ADD), 20, add, Icon.ADD, TwinlyScreen.Style.SECONDARY, true,
			() -> hub.openModal(new Editor(null)));
	}

	private void drawPreset(GuiGraphicsExtractor g, BroadcastPresets.Preset preset, int x, int y, int w, boolean canSend) {
		int right = x + w - 4;
		if (hub.hovered(x, y, w, ROW_HEIGHT)) Gfx.round(g, x, y, w, ROW_HEIGHT - 2, 4, Theme.CONTROL_HOVER);
		if (confirmDelete == preset) {
			String label = L10n.t("twinly.btn.delete");
			int bw = hub.buttonWidth(label);
			hub.button(g, right - bw, y + 6, bw, 18, label, 0, TwinlyScreen.Style.DANGER, true, () -> {
				if (!BroadcastPresets.remove(preset)) showSaveError(preset.name());
				confirmDelete = null;
			});
			right -= bw + 4;
			hub.iconButton(g, right - 18, y + 6, 18, Icon.CLOSE, Theme.TEXT_DIM, Theme.TEXT, L10n.t("twinly.btn.cancel"), () -> confirmDelete = null);
			right -= 22;
		} else {
			String send = L10n.t("twinly.btn.send");
			int sw = hub.buttonWidth(send, Icon.SEND);
			hub.button(g, right - sw, y + 6, sw, 18, send, Icon.SEND, TwinlyScreen.Style.PRIMARY, canSend, () -> {
				if (hub.isModal(this)) broadcast.send(preset.text());
			});
			right -= sw + 4;
			String edit = L10n.t("twinly.btn.edit");
			int ew = hub.buttonWidth(edit);
			hub.button(g, right - ew, y + 6, ew, 18, edit, 0, TwinlyScreen.Style.SECONDARY, true, () -> hub.openModal(new Editor(preset)));
			right -= ew + 4;
			hub.iconButton(g, right - 18, y + 6, 18, Icon.TRASH, Theme.TEXT_DIM, Theme.DANGER, L10n.t("twinly.btn.delete"), () -> confirmDelete = preset);
			right -= 22;
		}
		float available = right - x - 12;
		Gfx.textMid(g, Gfx.ellipsize(preset.name(), Gfx.S, 8, available), Gfx.S, 8, x + 6, y + 9, Theme.TEXT);
		Gfx.textMid(g, Gfx.ellipsize(preset.text(), Gfx.R, 7, available), Gfx.R, 7, x + 6, y + 21, Theme.TEXT_MUTED);
	}

	private static void showSaveError(String name) {
		Notifications.push(Notifications.Kind.DANGER, L10n.t("twinly.broadcast.preset_save_failed"), name);
	}

	private final class Editor implements HubModal {
		private final BroadcastPresets.@Nullable Preset current;
		private final TwinlyScreen.TextField name = new TwinlyScreen.TextField(40, cp -> cp >= 32 && cp != 127);
		private final TwinlyScreen.TextField message = new TwinlyScreen.TextField(256, HubScreen::chatChar);

		Editor(BroadcastPresets.@Nullable Preset current) {
			this.current = current;
			name.value = current == null ? "" : current.name();
			message.value = current == null ? draft : current.text();
			message.onEnter = this::save;
		}

		@Override public int width() { return 410; }
		@Override public int height() { return 144; }
		@Override public HubModal back() { return HubBroadcastPresets.this; }
		@Override public void opened() { hub.focus(name); }

		private boolean valid() {
			return !message.value.isBlank() && BroadcastPresets.nameAvailable(current, name.value);
		}

		private void save() {
			if (!valid()) return;
			if (BroadcastPresets.save(current, name.value, message.value)) hub.openModal(HubBroadcastPresets.this);
			else showSaveError(name.value);
		}

		@Override
		public void draw(GuiGraphicsExtractor g, int x, int y, int w, int h) {
			hub.modalHeader(g, x, y, w, L10n.t(current == null ? "twinly.broadcast.preset_new" : "twinly.broadcast.preset_edit"));
			int ix = x + 16, iw = w - 32;
			hub.field(g, name, ix, y + 36, iw, 20, L10n.t("twinly.broadcast.preset_name"));
			hub.field(g, message, ix, y + 62, iw, 20, L10n.t("twinly.chat.placeholder"));
			if (!name.value.isBlank() && !BroadcastPresets.nameAvailable(current, name.value)) {
				HubScreen.caption(g, L10n.t("twinly.broadcast.preset_duplicate_name"), ix, y + 94);
			}
			String save = L10n.t("twinly.btn.save");
			int sw = hub.buttonWidth(save, Icon.CHECK);
			hub.button(g, ix + iw - sw, y + h - 31, sw, 20, save, Icon.CHECK, TwinlyScreen.Style.PRIMARY, valid(), this::save);
		}
	}
}
