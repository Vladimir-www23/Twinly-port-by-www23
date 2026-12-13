package dev.twinly.ui;

import dev.twinly.TwinlyConfig;
import dev.twinly.L10n;
import dev.twinly.session.Session;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.ARGB;
import org.jspecify.annotations.Nullable;

/** Twinly toasts (bottom-right, stacked upwards) and the "switched to" pill at the top. */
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
		MENTION(Kind.INFO), JOIN(Kind.OK), LEAVE(Kind.DANGER), DEATH(Kind.DANGER), PACKS(Kind.INFO);

		final Kind kind;

		Event(Kind kind) {
			this.kind = kind;
		}

		public boolean enabled() {
			TwinlyConfig c = TwinlyConfig.get();
			if (!c.notifications) return false;
			return switch (this) {
				case MENTION -> c.notifyMentions;
				case JOIN -> c.notifyJoin;
				case LEAVE -> c.notifyLeave;
				case DEATH -> c.notifyDeaths;
				case PACKS -> c.notifyPacks;
			};
		}
	}

	private record Note(Kind kind, String title, String text, long at, @Nullable String group, int count) {}

	private static final List<Note> NOTES = new ArrayList<>();
	private static final long LIFE_MS = 5000;
	private static @Nullable Session bannerSession;
	private static long bannerAt;

	/** The one toast with a progress bar: stays while its task runs, then fades like the others. */
	private static @Nullable String taskTitle;
	private static @Nullable DoubleSupplier taskProgress;
	private static float taskShown;
	private static long taskAt, taskDoneAt;
	private static boolean taskOk;
	private static final long TASK_DONE_MS = 1600;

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
		if (!event.enabled()) return;
		Minecraft mc = Minecraft.getInstance();
		if (mc.isSameThread()) add(event.kind, title, text, group);
		else mc.execute(() -> add(event.kind, title, text, group));
	}

	private static void add(Kind kind, String title, String text) {
		add(kind, title, text, null);
	}

	private static void add(Kind kind, String title, String text, @Nullable String group) {
		long now = System.currentTimeMillis();
		if (group != null) {
			for (int i = 0; i < NOTES.size(); i++) {
				Note n = NOTES.get(i);
				if (group.equals(n.group) && now - n.at < LIFE_MS - 1000) {
					int count = n.count + 1;
					NOTES.set(i, new Note(kind, title, L10n.t("twinly.notify.and_more", L10n.accounts(count - 1)), now - Math.min(now - n.at, 240), group, count));
					return;
				}
			}
		}
		NOTES.removeIf(n -> n.title.equals(title) && n.text.equals(text));
		NOTES.add(0, new Note(kind, title, text, now, group, 1));
		while (NOTES.size() > 4) NOTES.remove(NOTES.size() - 1);
	}

	/** Shows (or replaces) the progress toast; client thread. */
	public static void progress(Event event, String title, DoubleSupplier progress) {
		if (!event.enabled()) return;
		if (taskTitle == null || taskDoneAt != 0) taskAt = System.currentTimeMillis();
		taskTitle = title;
		taskProgress = progress;
		taskShown = 0;
		taskDoneAt = 0;
	}

	/** Ends the progress toast: it shows the result for a moment and fades out. */
	public static void progressDone(boolean ok) {
		if (taskTitle == null || taskDoneAt != 0) return;
		taskDoneAt = System.currentTimeMillis();
		taskOk = ok;
	}

	public static void switched(Session s) {
		bannerSession = s;
		bannerAt = System.currentTimeMillis();
	}

	public static void render(GuiGraphicsExtractor g, int screenW, int screenH) {
		long now = System.currentTimeMillis();
		NOTES.removeIf(n -> now - n.at > LIFE_MS);
		int w = 196;
		float y = screenH - 8;
		y = renderTask(g, screenW, y, w, now);
		for (Note n : NOTES) {
			float age = now - n.at;
			float in = Anim.easeOutCubic(age / 240f);
			float out = age > LIFE_MS - 350 ? 1 - (age - (LIFE_MS - 350)) / 350f : 1f;
			float a = Math.max(0, Math.min(in, out));
			List<String> body = n.text.isEmpty() ? List.of() : Gfx.wrap(n.text, Gfx.R, 7, w - 40, 2);
			int h = body.isEmpty() ? 22 : 22 + body.size() * 9;
			y -= h;
			int gs = Gfx.scale();
			float x = screenW - 8 - w + Math.round((1 - in) * 20 * gs) / (float) gs;
			Gfx.shadow(g, x, y, w, h, 7, 8, a);
			Gfx.panel(g, x, y, w, h, 7, ARGB.multiplyAlpha(Theme.PANEL, a), ARGB.multiplyAlpha(0x1CFFFFFF, a));
			float iy = body.isEmpty() ? y + h / 2f : y + 15;
			Gfx.round(g, x + 8, iy - 8, 16, 16, 4, ARGB.multiplyAlpha(n.kind.color(), a * 0.16f));
			Gfx.icon(g, n.kind.icon, 10, x + 16, iy, ARGB.multiplyAlpha(n.kind.color(), a));
			float tx = x + 31;
			if (n.text.isEmpty()) {
				Gfx.textMid(g, Gfx.ellipsize(n.title, Gfx.S, 8, w - 40), Gfx.S, 8, tx, y + h / 2f, ARGB.multiplyAlpha(Theme.TEXT, a));
			} else {
				Gfx.textMid(g, Gfx.ellipsize(n.title, Gfx.S, 8, w - 40), Gfx.S, 8, tx, y + 10.5f, ARGB.multiplyAlpha(Theme.TEXT, a));
				for (int i = 0; i < body.size(); i++) {
					Gfx.textMid(g, body.get(i), Gfx.R, 7, tx, y + 21.5f + i * 9, ARGB.multiplyAlpha(Theme.TEXT_DIM, a));
				}
			}
			float life = 1 - age / LIFE_MS;
			Gfx.round(g, x + 8, y + h - 2.5f, (w - 16) * life, 1, 0.5f, ARGB.multiplyAlpha(n.kind.color(), a * 0.5f));
			y -= 5;
		}
	}

	private static float renderTask(GuiGraphicsExtractor g, int screenW, float y, int w, long now) {
		String title = taskTitle;
		DoubleSupplier progress = taskProgress;
		if (title == null || progress == null) return y;
		if (taskDoneAt != 0 && now - taskDoneAt > TASK_DONE_MS) {
			taskTitle = null;
			taskProgress = null;
			return y;
		}
		float target = taskDoneAt != 0 ? (taskOk ? 1f : taskShown) : (float) Math.max(0, Math.min(1, progress.getAsDouble()));
		// Reload progress comes in steps; ease towards it like the vanilla loading bar.
		taskShown += (target - taskShown) * Math.min(1f, 0.25f);
		float in = Anim.easeOutCubic((now - taskAt) / 240f);
		float out = taskDoneAt != 0 && now - taskDoneAt > TASK_DONE_MS - 350 ? 1 - (now - taskDoneAt - (TASK_DONE_MS - 350)) / 350f : 1f;
		float a = Math.max(0, Math.min(in, out));
		Kind kind = taskDoneAt == 0 ? Kind.INFO : taskOk ? Kind.OK : Kind.DANGER;
		String text = taskDoneAt == 0 ? L10n.t("twinly.notify.loading_pct", Math.round(taskShown * 100))
			: L10n.t(taskOk ? "twinly.notify.done" : "twinly.notify.load_failed");
		int h = 31;
		y -= h;
		int gs = Gfx.scale();
		float x = screenW - 8 - w + Math.round((1 - in) * 20 * gs) / (float) gs;
		Gfx.shadow(g, x, y, w, h, 7, 8, a);
		Gfx.panel(g, x, y, w, h, 7, ARGB.multiplyAlpha(Theme.PANEL, a), ARGB.multiplyAlpha(0x1CFFFFFF, a));
		float iy = y + 15;
		Gfx.round(g, x + 8, iy - 8, 16, 16, 4, ARGB.multiplyAlpha(kind.color(), a * 0.16f));
		Gfx.icon(g, kind.icon, 10, x + 16, iy, ARGB.multiplyAlpha(kind.color(), a));
		float tx = x + 31;
		Gfx.textMid(g, Gfx.ellipsize(title, Gfx.S, 8, w - 40), Gfx.S, 8, tx, y + 10.5f, ARGB.multiplyAlpha(Theme.TEXT, a));
		Gfx.textMid(g, text, Gfx.R, 7, tx, y + 21.5f, ARGB.multiplyAlpha(Theme.TEXT_DIM, a));
		Gfx.round(g, x + 8, y + h - 2.5f, w - 16, 1, 0.5f, ARGB.multiplyAlpha(0x14FFFFFF, a));
		Gfx.round(g, x + 8, y + h - 2.5f, (w - 16) * taskShown, 1, 0.5f, ARGB.multiplyAlpha(kind.color(), a * 0.8f));
		return y - 5;
	}

	public static void renderBanner(GuiGraphicsExtractor g, int screenW) {
		Session s = bannerSession;
		if (s == null) return;
		long age = System.currentTimeMillis() - bannerAt;
		if (age > 1800) {
			bannerSession = null;
			return;
		}
		float in = Anim.easeOutCubic(age / 260f);
		float out = age > 1400 ? 1 - (age - 1400) / 400f : 1f;
		float a = Math.max(0, Math.min(in, out));
		String name = s.name();
		String sub = Gfx.ellipsize(s.serverAddress(), Gfx.R, 7,
			screenW - 68 - Gfx.width(name, Gfx.S, 8));
		float w = 30 + Gfx.width(name, Gfx.S, 8) + 10 + Gfx.width(sub, Gfx.R, 7) + 12;
		float h = 22;
		float x = Math.round(screenW / 2f - w / 2f);
		int gs = Gfx.scale();
		float y = 8 + Math.round((1 - in) * -8 * gs) / (float) gs;
		Gfx.shadow(g, x, y, w, h, 11, 8, a);
		Gfx.panel(g, x, y, w, h, 11, ARGB.multiplyAlpha(Theme.PANEL, a), ARGB.multiplyAlpha(Theme.ACCENT, a * 0.7f));
		Faces.draw(g, Faces.skin(s), Math.round(x) + 7, Math.round(y) + 5, 12);
		Gfx.textMid(g, name, Gfx.S, 8, x + 25, y + h / 2f, ARGB.multiplyAlpha(Theme.TEXT, a));
		Gfx.textMid(g, sub, Gfx.R, 7, x + 25 + Gfx.width(name, Gfx.S, 8) + 8, y + h / 2f, ARGB.multiplyAlpha(Theme.TEXT_DIM, a));
	}
}
