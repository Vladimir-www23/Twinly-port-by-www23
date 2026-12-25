package dev.twinly.compat;

import java.util.LinkedHashSet;
import java.util.WeakHashMap;
import java.util.function.LongConsumer;

/** Bounded, world-keyed visual invalidations. Values never retain the world or any packet. */
final class DeferredVisualUpdates<W> {
	static final int LIMIT = 128;
	private final WeakHashMap<W, Pending> worlds = new WeakHashMap<>();

	static final class Pending {
		final LinkedHashSet<Long> schematicChunks = new LinkedHashSet<>();
		boolean miniHud;

		void replay(LongConsumer schematic, Runnable hud) {
			for (long chunk : schematicChunks) schematic.accept(chunk);
			if (miniHud) hud.run();
		}
	}

	boolean schematic(W world, long chunk) {
		var pending = worlds.computeIfAbsent(world, k -> new Pending());
		// Fall back to native scheduling for new positions beyond the bound. Never drop a notification.
		if (pending.schematicChunks.size() == LIMIT) return pending.schematicChunks.contains(chunk);
		pending.schematicChunks.add(chunk);
		return true;
	}

	void miniHud(W world) {
		worlds.computeIfAbsent(world, k -> new Pending()).miniHud = true;
	}

	Pending take(W world) {
		return worlds.remove(world);
	}

	void discard(W world) {
		worlds.remove(world);
	}
}
