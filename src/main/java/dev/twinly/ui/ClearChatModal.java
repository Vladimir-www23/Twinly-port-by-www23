package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.session.SessionChat;
import net.minecraft.client.gui.GuiGraphicsExtractor;

final class ClearChatModal implements HubModal {
	private final HubScreen hub;

	ClearChatModal(HubScreen hub) { this.hub = hub; }

	@Override public int width() { return 310; }
	@Override public int height() { return 132; }

	@Override
	public void draw(GuiGraphicsExtractor g, int x, int y, int w, int h) {
		hub.modalHeader(g, x, y, w, L10n.t("twinly.chat.clear_title"));
		int line = y + 42;
		for (String text : Gfx.wrap(L10n.t("twinly.chat.clear_note"), Gfx.R, 8, w - 32, 5)) {
			Gfx.textMid(g, text, Gfx.R, 8, x + 16, line, Theme.TEXT_DIM);
			line += 11;
		}
		String cancel = L10n.t("twinly.btn.cancel"), clear = L10n.t("twinly.chat.clear");
		hub.button(g, x + 16, y + h - 30, hub.buttonWidth(cancel), 20, cancel, TwinlyScreen.Style.GHOST, () -> hub.openModal(null));
		int bw = hub.buttonWidth(clear);
		hub.button(g, x + w - bw - 16, y + h - 30, bw, 20, clear, TwinlyScreen.Style.DANGER, () -> {
			SessionChat.clearLocal();
			ChatTargetPanel.forgetDrafts();
			hub.openModal(null);
		});
	}
}
