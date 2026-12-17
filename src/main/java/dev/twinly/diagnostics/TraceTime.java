package dev.twinly.diagnostics;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Anchor one recording to a wall clock without taking a calendar reading on every
 * frame. Keep nanosecond offsets monotonic even across a clock or daylight change.
 * Never serialize the region ID; the numeric offset suffices for log correlation.
 */
record TraceTime(long ticks, Instant wall, ZoneId zone) {
	private static final DateTimeFormatter EVENT = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSxxx", Locale.ROOT);
	private static final DateTimeFormatter FILE = DateTimeFormatter.ofPattern("uuuu-MM-dd_HH-mm-ss", Locale.ROOT);

	static TraceTime now(long ticks) {
		Instant wall = Instant.now();
		try {
			return new TraceTime(ticks, wall, ZoneId.systemDefault());
		} catch (DateTimeException | SecurityException unavailable) {
			return new TraceTime(ticks, wall, ZoneOffset.UTC);
		}
	}

	String event(long time) {
		return EVENT.format(wall.plusNanos(time - ticks).atZone(zone));
	}

	/** Per export, not global. Many packet and session rows share a millisecond.
	 * Include the anchor's fractional millisecond, even when elapsed is negative. */
	static final class Cursor {
		private TraceTime anchor;
		private long millis;
		private String formatted;

		String event(TraceTime clock, long time) {
			long ms = Math.floorDiv(time - clock.ticks + clock.wall.getNano() % 1_000_000L, 1_000_000L);
			if (anchor != clock || millis != ms) {
				formatted = clock.event(time);
				anchor = clock;
				millis = ms;
			}
			return formatted;
		}
	}

	String filename(long time) {
		return FILE.format(wall.plusNanos(time - ticks).atZone(zone));
	}
}
