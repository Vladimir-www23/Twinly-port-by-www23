package dev.twinly.compat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Synthetic world identities and native refresh sinks: background floods don't grow replay work. */
public final class MalilibVisualUpdatesCheck {
	public static void main(String[] args) {
		var queue = new DeferredVisualUpdates<Object>();
		var a = new Object();
		var b = new Object();
		var c = new Object();
		for (int i = 0; i < 100_000; i++) {
			check(queue.schematic(a, i % 64), "duplicate notification fell through");
			queue.miniHud(a);
		}
		check(queue.schematic(b, 700), "second world failed to queue");
		for (int i = 64; i < DeferredVisualUpdates.LIMIT; i++) check(queue.schematic(a, i), "default capacity");
		check(!queue.schematic(a, 129), "overflow doesn't fall back to native function");
		check(queue.schematic(a, 63), "existing invalidation lost at capacity");
		check(queue.take(c) == null, "replay leaked to unrelated world");
		List<Long> replay = new ArrayList<>();
		var mini = new AtomicInteger();
		queue.take(b).replay(replay::add, mini::incrementAndGet);
		check(replay.equals(List.of(700L)) && mini.get() == 0, "another world's overlay state was applied");
		replay.clear();
		queue.take(a).replay(replay::add, mini::incrementAndGet);
		check(replay.size() == 128 && mini.get() == 1, "unbounded or incomplete replay");
		for (int i = 0; i < 128; i++) check(replay.get(i) == i, "replay order");
		check(queue.take(a) == null, "stale replay on repeat swap");
		queue.miniHud(c);
		queue.discard(c);
		check(queue.take(c) == null, "closing a session leaves old world queued");
		System.out.println("MaLiLib visual updates: 100k background notifications coalesced, bounds, world isolation and close OK");
	}

	private static void check(boolean ok, String message) {
		if (!ok) throw new AssertionError(message);
	}
}
