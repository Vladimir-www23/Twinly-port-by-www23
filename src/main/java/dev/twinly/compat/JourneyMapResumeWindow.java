package dev.twinly.compat;

import java.lang.ref.WeakReference;

/** Client-thread-only scheduling hint; no world, file, job or session is kept alive. */
final class JourneyMapResumeWindow {
	static final long MAX_NANOS = 750_000_000L;
	private WeakReference<Object> level;
	private int target;
	private long started;

	void arm(int sessionId, Object targetLevel, long now) {
		level = new WeakReference<>(targetLevel);
		target = sessionId;
		started = now;
	}

	boolean armed() { return level != null; }

	boolean owns(int sessionId, Object visibleLevel) {
		return level != null && visibleLevel != null && sessionId == target && level.refersTo(visibleLevel);
	}

	boolean hold(int sessionId, Object visibleLevel, int remainingChunks, long now) {
		if (level == null) return false;
		if (owns(sessionId, visibleLevel) && remainingChunks > 0 && now - started < MAX_NANOS) return true;
		clear();
		return false;
	}

	void closed(int sessionId) { if (sessionId == target) clear(); }

	void clear() { level = null; }
}
