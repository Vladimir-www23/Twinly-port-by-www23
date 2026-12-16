package dev.twinly.ui;

import java.util.HashMap;
import java.util.Map;

/** Frame-rate independent smoothing for hover/selection states, keyed by any object. */
public final class Anim {
	private final Map<Object, Float> values;

	public Anim() {
		this(new HashMap<>());
	}

	Anim(Map<Object, Float> values) {
		this.values = values;
	}

	private long last = System.nanoTime();
	private float dt;

	public void frame() {
		long now = System.nanoTime();
		dt = Math.min(0.1f, (now - last) / 1_000_000_000f);
		last = now;
	}

	/** Approaches target with time constant ~1/speed seconds. */
	public float to(Object key, float target, float speed) {
		float v = values.getOrDefault(key, target);
		v += (target - v) * (1f - (float) Math.exp(-speed * dt));
		if (Math.abs(target - v) < 0.001f) v = target;
		values.put(key, v);
		return v;
	}

	public float dt() {
		return dt;
	}

	public float to(Object key, boolean on) {
		return to(key, on ? 1f : 0f, 14f);
	}

	public static float easeOutCubic(float t) {
		t = Math.max(0, Math.min(1, t));
		float u = 1 - t;
		return 1 - u * u * u;
	}

	public static float easeOutBack(float t) {
		t = Math.max(0, Math.min(1, t));
		float c1 = 1.70158f, c3 = c1 + 1;
		return 1 + c3 * (float) Math.pow(t - 1, 3) + c1 * (float) Math.pow(t - 1, 2);
	}
}
