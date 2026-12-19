package dev.twinly.ui;

import dev.twinly.TwinlyConfig;
import dev.twinly.L10n;
import dev.twinly.session.Session;
import dev.twinly.session.SessionManager;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.ARGB;
import org.jspecify.annotations.Nullable;

/** Regular Twinly toasts and the separate account switch notice. */
public final class Notifications {
	public enum Kind {
		INFO(0, Icon.INFO), OK(Theme.OK, Icon.PASS), WARN(Theme.WARN, Icon.WARNING), DANGER(Theme.DANGER, Icon.ERROR);

		final int color;
		final int icon;

		Kind(int color, int icon) {
			this.color = color;
			this.icon = icon;
		}

		int color() {
			return this == INFO ? Theme.ACCENT_HI : color;
		}
	}

	/** Events the player can turn off one by one in the settings. */
	public enum Event {
		MENTION(Kind.INFO), JOIN(Kind.OK), LEAVE(Kind.DANGER), DEATH(Kind.DANGER);

		final Kind kind;

		Event(Kind kind) {
			this.kind = kind;
		}

		public boolean enabled() {
			TwinlyConfig c = TwinlyConfig.get();
			if (!c.notifications) return false;
			return switch (this) {
				case MENTION -> c.mentionsEnabled();
				case JOIN -> c.notifyJoin;
				case LEAVE -> c.notifyLeave;
				case DEATH -> c.notifyDeaths;
			};
		}
	}

	private record Note(@Nullable Event event, Kind kind, String title, String text, long at, @Nullable String group, int count) {}

	private static final List<Note> NOTES = new ArrayList<>();
	private static volatile long mentionEpoch;

	/** Settings callbacks run on the client thread. Already scheduled mentions must not reappear after re-enabling. */
	static void clearMentions() {
		mentionEpoch++;
		NOTES.removeIf(note -> note.event == Event.MENTION);
		for (Session session : SessionManager.sessions()) session.clearMentions();
	}
	// A switch immediately before disconnect must not pin the old world in memory.
	private static int bannerSessionId;
	private static long bannerAt;

	private Notifications() {}

	public static void push(Kind kind, String title, String text) {
		Minecraft mc = Minecraft.getInstance();
		// Directly on the client thread: a disconnect drops queued tasks right after we push.
		if (mc.isSameThread()) add(kind, title, text);
		else mc.execute(() -> add(kind, title, text));
	}

	/**
	 * A notification about something that happened to an account, if the player wants this kind.
	 * Notes with the same group arriving close together merge into one ("and 3 more").
	 */
	public static void event(Event event, String title, String text, @Nullable String group) {
		long epoch = mentionEpoch;
		if (!event.enabled()) return;
		Minecraft mc = Minecraft.getInstance();
		if (mc.isSameThread()) addEvent(event, epoch, title, text, group);
		else mc.execute(() -> addEvent(event, epoch, title, text, group));
	}

	private static void addEvent(Event event, long epoch, String title, String text, @Nullable String group) {
		if (event == Event.MENTION && (epoch != mentionEpoch || !event.enabled())) return;
		add(event, event.kind, title, text, group);
	}

	private static void add(Kind kind, String title, String text) {
		add(null, kind, title, text, null);
	}

	private static void add(@Nullable Event event, Kind kind, String title, String text, @Nullable String group) {
		long now = System.currentTimeMillis();
		if (group != null) {
			for (int i = 0; i < NOTES.size(); i++) {
				Note n = NOTES.get(i);
				if (event == n.event && group.equals(n.group) && now - n.at < Math.max(600, lifetimeMs() - 1000)) {
					int count = n.count + 1;
					NOTES.set(i, new Note(event, kind, title, L10n.t("twinly.notify.and_more", L10n.accounts(count - 1)), now - Math.min(now - n.at, 240), group, count));
					return;
				}
			}
		}
		NOTES.removeIf(n -> n.event == event && n.title.equals(title) && n.text.equals(text));
		NOTES.add(0, new Note(event, kind, title, text, now, group, 1));
		while (NOTES.size() > 4) NOTES.remove(NOTES.size() - 1);
	}

	public static void switched(Session s) {
		bannerSessionId = s.id;
		bannerAt = System.nanoTime();
	}

	private record Card(Kind kind, String title, List<String> lines) {
		static Card of(Kind kind, String title, String text) {
			var align = TwinlyConfig.get().notificationAlignment;
			boolean full = align == TwinlyConfig.HudAlignment.CENTER || align == TwinlyConfig.HudAlignment.JUSTIFIED;
			int max = NotificationLayout.WIDTH - (full ? 18 : 40);
			return new Card(kind, Gfx.ellipsize(title, Gfx.S, 8, NotificationLayout.WIDTH - 40),
				text.isBlank() ? List.of() : Gfx.wrap(text.replace('\n', ' '), Gfx.R, 7, max, 2));
		}

		int height() {
			return 22 + lines.size() * 9;
		}

		void draw(GuiGraphicsExtractor g, float x, int y, float a, float progress, TwinlyConfig.HudAlignment align) {
			int w = NotificationLayout.WIDTH, h = height();
			Gfx.shadow(g, x, y, w, h, 7, 8, a);
			Gfx.panel(g, x, y, w, h, 7, ARGB.multiplyAlpha(Theme.PANEL, a), ARGB.multiplyAlpha(0x1CFFFFFF, a));
			boolean right = align == TwinlyConfig.HudAlignment.RIGHT;
			boolean center = align == TwinlyConfig.HudAlignment.CENTER;
			boolean justify = align == TwinlyConfig.HudAlignment.JUSTIFIED;
			// Side cards keep their original two-column layout. The two other modes give
			// the body its own full-width line: neither glyphs nor word spacing are stretched.
			float titleY = lines.isEmpty() ? y + h / 2f : y + 10.5f;
			float iy = center || justify || lines.isEmpty() ? titleY : y + 15;
			float size = center || justify ? 12 : 16;
			float ix = center ? x + (w - Gfx.width(title, Gfx.S, 8) - 5) / 2 : right ? x + w - 16 : x + 16;
			Gfx.round(g, ix - size / 2, iy - size / 2, size, size, 4, ARGB.multiplyAlpha(kind.color(), a * 0.16f));
			Gfx.icon(g, kind.icon, center || justify ? 8 : 10, ix, iy, ARGB.multiplyAlpha(kind.color(), a));
			int fg = ARGB.multiplyAlpha(Theme.TEXT, a);
			if (right || justify) Gfx.textRight(g, title, Gfx.S, 8, x + w - (right ? 31 : 9), titleY, fg);
			else Gfx.textMid(g, title, Gfx.S, 8, center ? ix + 11 : x + 31, titleY, fg);
			for (int i = 0; i < lines.size(); i++) {
				String line = Gfx.ellipsize(lines.get(i), Gfx.R, 7, w - (center || justify ? 18 : 40));
				float bodyY = y + 21.5f + i * 9;
				int dim = ARGB.multiplyAlpha(Theme.TEXT_DIM, a);
				if (center) Gfx.textCenter(g, line, Gfx.R, 7, x + w / 2f, bodyY, dim);
				else if (right) Gfx.textRight(g, line, Gfx.R, 7, x + w - 31, bodyY, dim);
				else Gfx.textMid(g, line, Gfx.R, 7, x + (justify ? 9 : 31), bodyY, dim);
			}
			Gfx.round(g, x + 8, y + h - 2.5f, (w - 16) * progress, 1, 0.5f, ARGB.multiplyAlpha(kind.color(), a * 0.5f));
		}
	}

	static long lifetimeMs() {
		return 1000L * Math.clamp(TwinlyConfig.get().notificationSeconds, 1, 30);
	}

	/** A preview is rendered directly, never added to the real queue. */
	static NotificationLayout preview(GuiGraphicsExtractor g, int sw, int sh, float progress) {
		Card card = Card.of(Kind.INFO, L10n.t("twinly.notification.sample"), L10n.t("twinly.notification.body"));
		TwinlyConfig c = TwinlyConfig.get();
		int bottom = NotificationLayout.bottom(c, sw, sh, Gfx.unitsPerGamePixel(sw));
		NotificationLayout box = NotificationLayout.at(c, sw, bottom, card.height());
		card.draw(g, box.x(), box.y(), 1, progress, c.notificationAlignment);
		return box;
	}

	public static void render(GuiGraphicsExtractor g, int screenW, int screenH) {
		if (NOTES.isEmpty()) return;
		long now = System.currentTimeMillis(), lifetime = lifetimeMs();
		NOTES.removeIf(n -> now - n.at >= lifetime);
		if (NOTES.isEmpty() || Minecraft.getInstance().gui.screen() instanceof NotificationEditScreen) return;
		TwinlyConfig c = TwinlyConfig.get();
		boolean down = c.notificationY < 0.5f;
		Card[] cards = new Card[NOTES.size()];
		int total = -NotificationLayout.GAP;
		for (int i = 0; i < cards.length; i++) {
			Note n = NOTES.get(i);
			cards[i] = Card.of(n.kind, n.title, n.text);
			total += cards[i].height() + NotificationLayout.GAP;
		}
		float units = Gfx.unitsPerGamePixel(screenW);
		screenH = NotificationLayout.bottom(c, screenW, screenH, units);
		NotificationLayout box = NotificationLayout.at(c, screenW, screenH, cards[0].height());
		if (Minecraft.getInstance().gui.screen() instanceof HubScreen hub) {
			var button = hub.chatMention();
			if (button != null && button.width() > 0) {
				box = box.avoidButton(down, total, screenH, (int) (button.left() * units), (int) (button.top() * units),
					(int) Math.ceil(button.right() * units), (int) Math.ceil(button.bottom() * units));
			}
		}
		int y = box.firstY(down, total, screenH);
		for (int i = 0; i < cards.length; i++) {
			Card card = cards[i];
			float age = Math.max(0, now - NOTES.get(i).at);
			float in = Anim.easeOutCubic(age / 240f);
			float alpha = Math.clamp(Math.min(in, (lifetime - age) / 350f), 0f, 1f);
			int gs = Gfx.scale();
			float slide = Math.round((1 - in) * 20 * gs) / (float) gs;
			float x = Math.clamp(box.x() + (c.notificationX < 0.5f ? -slide : slide), 0, Math.max(0, screenW - box.width()));
			if (i > 0) y += down ? cards[i - 1].height() + NotificationLayout.GAP : -card.height() - NotificationLayout.GAP;
			card.draw(g, x, y, alpha, 1f - age / lifetime, c.notificationAlignment);
		}
	}

	static void renderBanner(GuiGraphicsExtractor g) {
		if (bannerSessionId == 0) return;
		long age = (System.nanoTime() - bannerAt) / 1_000_000;
		Session session = SessionManager.active();
		if (age >= 1800 || session == null || session.closed || session.id != bannerSessionId) {
			bannerSessionId = 0;
			return;
		}
		if (Minecraft.getInstance().gui.screen() instanceof NotificationEditScreen) return;
		float in = Anim.easeOutCubic(age / 260f);
		float out = Math.min(1f, (1800 - age) / 400f);
		float scale = Gfx.bannerScale();
		Gfx.begin(g, scale);
		try {
			SwitchBanner.draw(g, Gfx.uiWidth(scale), Gfx.uiHeight(scale), session, in, Math.min(in, out));
		} finally {
			Gfx.end(g);
		}
	}
}
