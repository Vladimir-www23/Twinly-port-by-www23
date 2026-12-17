package dev.twinly.compat;

import java.nio.file.Path;

/** Exact world and directory identity are both required, even if dimensions have the same key. */
public final class JourneyMapBindingCheck {
	public static void main(String[] args) {
		Object first = new String("overworld");
		Object second = new String("overworld");
		Path folder = Path.of("A", "overworld");
		var binding = new JourneyMapCompat.Binding(first, folder, null, true);
		check(binding.needsGuard());
		check(binding.owns(first) && !binding.owns(second) && !binding.owns(null));
		check(binding.accepts(first, Path.of("A", "overworld")));
		check(!binding.accepts(first, Path.of("B", "overworld")));
		check(!binding.accepts(first, Path.of("A", "the_nether")));
		check(!binding.accepts(second, folder));
		check(!binding.accepts(first, null));
		check(!binding.accepts(null, folder));

		check(JourneyMapCompat.destinationAgrees(false, null, folder.resolve("chunk_cache")));
		check(!JourneyMapCompat.destinationAgrees(true, null, folder.resolve("chunk_cache")));
		check(JourneyMapCompat.destinationAgrees(true, folder, folder.resolve("chunk_cache")));
		check(!JourneyMapCompat.destinationAgrees(true, folder, Path.of("B", "overworld", "chunk_cache")));
		check(!JourneyMapCompat.destinationAgrees(true, folder, Path.of("A", "the_nether", "chunk_cache")));

		binding.level().clear();
		check(!binding.owns(first) && !binding.owns(null));
		check(!binding.accepts(first, folder));
		check(!binding.accepts(null, folder));

		var queue = new TestWriter();
		var drain = new JourneyMapCompat.Drain(queue, 100);
		drain.enqueue();
		check(drain.pending(100));
		check(drain.pending(1_200_000_100L));
		check(queue.submitted == 1);
		queue.last.run();
		check(!drain.pending(4_000_000_100L));
		check(queue.submitted == 1);

		// Lost marker or stalled writer: re-post only once, never purge an unconfirmed save.
		var stuck = new JourneyMapCompat.Drain(queue, 120);
		stuck.enqueue();
		check(stuck.pending(3_000_000_119L));
		check(queue.submitted == 2);
		check(stuck.pending(3_000_000_120L));
		check(stuck.pending(60_000_000_120L));
		check(queue.submitted == 3);
		queue.last.run();
		check(!stuck.pending(60_000_000_121L));
	}

	private static final class TestWriter implements JourneyMapCompat.Writer {
		private int submitted;
		private Runnable last;

		@Override
		public void flushToDiskAsync(boolean force) {
			throw new AssertionError("Marker must not request another flush");
		}

		@Override
		public void twinly$enqueue(Runnable task) {
			last = task;
			submitted++;
		}
	}

	private static void check(boolean value) {
		if (!value) throw new AssertionError("Map ownership check failed");
	}
}
