package dev.twinly.session;

import net.minecraft.client.multiplayer.chat.GuiMessage;

/** Direct, read-only restore into the scrollback, never through the receive / log / alert path. */
public interface ChatAccess {
	void twinly$restore(GuiMessage row, int limit);
	void twinly$clearLocal();
}
