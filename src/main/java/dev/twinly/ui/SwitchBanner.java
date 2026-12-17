package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.TwinlyConfig;
import dev.twinly.TwinlyConfig.BannerStyle;
import dev.twinly.session.Session;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.util.ARGB;
import org.jspecify.annotations.Nullable;

/** Shared by the switch animation and the draggable preview. Never show real player data in the editor. */
final class SwitchBanner {
	private static final UUID EXAMPLE = new UUID(0, 1);

	private SwitchBanner() {}

	static String[] styles() {
		return new String[] {L10n.t("twinly.banner.pill"), L10n.t("twinly.banner.card"), L10n.t("twinly.banner.circle")};
	}

	static NotificationLayout draw(GuiGraphicsExtractor g, int sw, int sh, @Nullable Session session,
			float entered, float alpha) {
		var config = TwinlyConfig.get();
		boolean circle = config.bannerStyle == BannerStyle.CIRCLE;
		boolean card = config.bannerStyle == BannerStyle.CARD;
		int face = circle || card ? 16 : 12;
		int height = circle ? 28 : card ? 30 : 22;
		int textX = 7 + face + 6;
		int width = height;
		String name = "", destination = "";
		float nameWidth = 0;
		if (!circle) {
			int room = Math.min(card ? 196 : 260, sw - 2 * NotificationLayout.EDGE) - textX - 10;
			name = Gfx.ellipsize(session == null ? "Twink" : session.name(), Gfx.S, 8, card ? room : room * 0.6f);
			nameWidth = Gfx.width(name, Gfx.S, 8);
			String label = session == null ? L10n.t("twinly.sessions.solo_world") : SessionLabel.destination(session);
			destination = SessionLabel.fit(label, card ? room : room - nameWidth - 8);
			float subWidth = Gfx.width(destination, Gfx.S, 7);
			width = textX + (int) Math.ceil(card ? Math.max(nameWidth, subWidth) : nameWidth + 8 + subWidth) + 10;
		}

		var box = NotificationLayout.banner(config, sw, sh, width, height, Gfx.unitsPerGamePixel(sw));
		int x = box.x();
		// Bring the notice in from the nearest vertical edge, never through the hotbar.
		int y = box.y() - Math.round((1 - entered) * 8 * (1 - 2 * config.bannerY));
		float radius = card ? 3 : height / 2f;
		Gfx.shadow(g, x, y, width, height, radius, 8, alpha);
		Gfx.panel(g, x, y, width, height, radius, ARGB.multiplyAlpha(Theme.PANEL, alpha),
			ARGB.multiplyAlpha(Theme.ACCENT, alpha * 0.7f));
		var skin = session == null ? DefaultPlayerSkin.get(EXAMPLE) : Faces.skin(session);
		PlayerFaceExtractor.extractRenderState(g, skin, x + (circle ? (width - face) / 2 : 7),
			y + (height - face) / 2, face, ARGB.multiplyAlpha(0xFFFFFFFF, alpha));
		if (!circle) {
			Gfx.textMid(g, name, Gfx.S, 8, x + textX, y + (card ? 10 : 11), ARGB.multiplyAlpha(Theme.TEXT, alpha));
			Gfx.textMid(g, destination, Gfx.S, 7, x + textX + (card ? 0 : nameWidth + 8),
				y + (card ? 21 : 11), ARGB.multiplyAlpha(SessionLabel.color(), alpha));
		}
		return box;
	}
}
