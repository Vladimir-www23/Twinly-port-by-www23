package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.SessionInfoField;
import dev.twinly.TwinlyConfig;
import dev.twinly.session.Session;
import java.util.Map;
import java.util.ArrayList;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;

/** Numeric HUD fields only. This is not the list of pins shown inside the Sessions tab. */
final class HudMetrics {
	static final int SECOND_LINE = 11;
	private static final int LINE_LIMIT = 210;

	// Bind the table directly to the existing saved booleans. No secondary settings to sync.
	enum Option {
		CPU(SessionInfoField.CPU, 55, c -> c.hudCpu, (c, v) -> c.hudCpu = v),
		CHUNKS(SessionInfoField.CHUNKS, 58, c -> c.hudChunks, (c, v) -> c.hudChunks = v),
		HEALTH(SessionInfoField.HEALTH, 35, c -> c.hudHealth, (c, v) -> c.hudHealth = v),
		FOOD(SessionInfoField.HUNGER, 38, c -> c.hudFood, (c, v) -> c.hudFood = v),
		MEMORY(SessionInfoField.CHUNK_MEMORY, 98, c -> c.hudChunkMemory, (c, v) -> c.hudChunkMemory = v),
		ALLOCATIONS(SessionInfoField.ALLOCATIONS, 84, c -> c.hudAllocations, (c, v) -> c.hudAllocations = v),
		PACKETS(SessionInfoField.PACKETS, 60, c -> c.hudPackets, (c, v) -> c.hudPackets = v),
		// The status slot (ping text + bars) is drawn separately, never as a numeric pin.
		PING(SessionInfoField.PING, 0, c -> c.hudPing, (c, v) -> c.hudPing = v);

		final SessionInfoField field;
		final int width;
		final Predicate<TwinlyConfig> selected;
		final BiConsumer<TwinlyConfig, Boolean> set;

		Option(SessionInfoField field, int width, Predicate<TwinlyConfig> selected, BiConsumer<TwinlyConfig, Boolean> set) {
			this.field = field;
			this.width = width;
			this.selected = selected;
			this.set = set;
		}
	}

	private static final Option[] OPTIONS = Option.values();
	record Lines(String primary, String secondary) {}
	private record Snapshot(long time, int flags, Lines lines) {}
	private static final Lines EMPTY = new Lines("", "");
	private static final Map<Session, Snapshot> RECENT = new WeakHashMap<>();

	private HudMetrics() {}

	static @Nullable Option option(SessionInfoField field) {
		for (Option option : OPTIONS) if (option.field == field) return option;
		return null;
	}

	/** Reserve space by field selection, not the changing digits, so the widget never jitters. */
	static int width(TwinlyConfig c, boolean second) {
		int primary = 0, extra = 0;
		for (Option option : OPTIONS) {
			if (!option.selected.test(c)) continue;
			if (option == Option.MEMORY || option == Option.ALLOCATIONS || option == Option.PACKETS) {
				extra += option.width;
			} else primary += option.width;
		}
		if (primary == 0 || primary + extra <= LINE_LIMIT) return second ? 0 : primary + extra;
		return second ? extra : primary;
	}

	static Lines lines(@Nullable Session session, int index) {
		TwinlyConfig c = TwinlyConfig.get();
		int flags = 0;
		for (Option option : OPTIONS) if (option != Option.PING && option.selected.test(c)) flags |= 1 << option.ordinal();
		if (flags == 0) return EMPTY;
		if (c.hudAlignment == TwinlyConfig.HudAlignment.RIGHT) flags |= 1 << OPTIONS.length;
		// The editor never touches a real player or level.
		boolean first = index == 0;
		if (session == null) return format(c, first ? 3.2 : 0.4, first ? 441 : 169, first ? 20 : 16,
			first ? 18 : 20, first ? 48234496 : 6291456, first ? 2097152 : 98304, first ? 85 : 9);
		long now = System.nanoTime();
		Snapshot cached = RECENT.get(session);
		if (cached != null && cached.flags == flags && now - cached.time < 500_000_000L) return cached.lines;
		var player = c.hudHealth || c.hudFood ? session.player() : null;
		var level = c.hudChunks ? session.level() : null;
		var load = c.hudCpu || c.hudChunkMemory || c.hudAllocations ? session.loadMetrics() : null;
		double cpu = load == null ? -1 : load.cpuPercent();
		int chunks = level == null ? -1 : level.getChunkSource().getLoadedChunksCount();
		int health = player == null || !c.hudHealth ? -1 : (int) Math.ceil(player.getHealth());
		int food = player == null || !c.hudFood ? -1 : player.getFoodData().getFoodLevel();
		Lines lines = format(c, cpu, chunks, health, food, load == null ? -1 : load.chunkBytes(),
			load == null ? -1 : load.allocatedBytesPerSecond(), c.hudPackets ? session.packetsPerSecond() : -1);
		RECENT.put(session, new Snapshot(now, flags, lines));
		return lines;
	}

	private static Lines format(TwinlyConfig c, double cpu, int chunks, int health, int food,
			long chunkBytes, long allocations, int packets) {
		var primary = new ArrayList<String>();
		var secondary = new ArrayList<String>();
		if (c.hudCpu) primary.add(L10n.t("twinly.hud.cpu", cpu < 0 ? "-" : AccountLoadDisplay.decimal(cpu, 2) + "%"));
		if (c.hudChunks) primary.add(L10n.t("twinly.hud.chunks", chunks < 0 ? "-" : Integer.toString(chunks)));
		if (c.hudHealth) primary.add(L10n.t("twinly.hud.health", health < 0 ? "-" : Integer.toString(health)));
		if (c.hudFood) primary.add(L10n.t("twinly.hud.food", food < 0 ? "-" : Integer.toString(food)));
		var extra = width(c, true) == 0 ? primary : secondary;
		if (c.hudChunkMemory) extra.add(L10n.t("twinly.hud.chunk_memory", chunkBytes < 0 ? "-"
			: "≈" + L10n.t("twinly.info.mib", AccountLoadDisplay.decimal(chunkBytes / 1048576.0, 1))));
		if (c.hudAllocations) extra.add(L10n.t("twinly.hud.allocations", AccountLoadDisplay.rate(allocations)));
		if (c.hudPackets) extra.add(L10n.t("twinly.hud.packets", packets < 0 ? "-" : Integer.toString(packets)));
		boolean right = c.hudAlignment == TwinlyConfig.HudAlignment.RIGHT;
		return new Lines(String.join(" · ", right ? primary.reversed() : primary),
			String.join(" · ", right ? secondary.reversed() : secondary));
	}
}
