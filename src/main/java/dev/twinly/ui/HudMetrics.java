package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.TwinlyConfig;
import dev.twinly.session.Session;
import java.util.Locale;
import java.util.Map;
import java.util.StringJoiner;
import java.util.WeakHashMap;
import org.jspecify.annotations.Nullable;

/** Short optional per-session labels. Never sample the active client's stats for other rows. */
final class HudMetrics {
	private record Snapshot(long time, int flags, String text) {}
	private static final Map<Session, Snapshot> RECENT = new WeakHashMap<>();

	private HudMetrics() {}

	static String text(@Nullable Session session, int index) {
		TwinlyConfig c = TwinlyConfig.get();
		int flags = (c.hudCpu ? 1 : 0) | (c.hudChunks ? 2 : 0) | (c.hudHealth ? 4 : 0) | (c.hudFood ? 8 : 0);
		if (flags == 0) return "";
		// Editor uses the same formatting but never touches a real player or level.
		boolean first = index == 0;
		if (session == null) return format(c, first ? 3.2 : 0.4, first ? 441 : 169, first ? 20 : 16, first ? 18 : 20);
		long now = System.nanoTime();
		Snapshot cached = RECENT.get(session);
		if (cached != null && cached.flags == flags && now - cached.time < 500_000_000L) return cached.text;
		var player = c.hudHealth || c.hudFood ? session.player() : null;
		var level = c.hudChunks ? session.level() : null;
		double cpu = c.hudCpu ? session.loadMetrics().cpuPercent() : -1;
		int chunks = level == null ? -1 : level.getChunkSource().getLoadedChunksCount();
		int health = player == null || !c.hudHealth ? -1 : (int) Math.ceil(player.getHealth());
		int food = player == null || !c.hudFood ? -1 : player.getFoodData().getFoodLevel();
		String text = format(c, cpu, chunks, health, food);
		RECENT.put(session, new Snapshot(now, flags, text));
		return text;
	}

	private static String format(TwinlyConfig config, double cpu, int chunks, int health, int food) {
		var parts = new StringJoiner(" · ");
		if (config.hudCpu) parts.add(L10n.t("twinly.hud.cpu", cpu < 0 ? "-" : String.format(Locale.ROOT, "%.2f%%", cpu)));
		if (config.hudChunks) parts.add(L10n.t("twinly.hud.chunks", chunks < 0 ? "-" : Integer.toString(chunks)));
		if (config.hudHealth) parts.add(L10n.t("twinly.hud.health", health < 0 ? "-" : Integer.toString(health)));
		if (config.hudFood) parts.add(L10n.t("twinly.hud.food", food < 0 ? "-" : Integer.toString(food)));
		return parts.toString();
	}
}
