package dev.twinly.compat;

/** Offline lifecycle reproducer for the two-channel VFP 5.1.1 revert bug. No server or login. */
public final class ProtocolRestorationsCheck {
	private static final Object AUTO = new Object(), A = new Object(), B = new Object(), MANUAL = new Object();
	private static void check(boolean ok) { if (!ok) throw new AssertionError(); }

	public static void main(String[] args) {
		// Exact old callback shape: both callbacks read the same pointer at close time.
		Object[] legacy = { AUTO, A };
		Runnable upstreamClose = () -> { legacy[1] = legacy[0]; legacy[0] = null; };
		upstreamClose.run();
		upstreamClose.run();
		check(legacy[1] == null);

		for (Object b : new Object[] { A, B }) {
			for (boolean oldFirst : new boolean[] { false, true }) {
				var r = new ProtocolRestorations<Object,Object>();
				Object first = new Object(), second = new Object();
				check(r.add(first, A, A, AUTO, true));
				check(r.add(second, b, b, A, true));
				check(!r.add(second, b, b, A, true));
				if (oldFirst) {
					check(r.close(first, b) == null);
					check(r.close(first, b) == null);
					check(r.close(second, b) == AUTO);
				} else {
					check(r.close(second, b) == (b == A ? null : A));
					check(r.close(first, A) == AUTO);
					check(r.close(second, AUTO) == null);
				}
			}
		}
		var r = new ProtocolRestorations<Object,Object>();
		Object first = new Object(), second = new Object();
		check(r.add(first, A, A, AUTO, true));
		check(r.add(second, B, null, null, false));
		check(r.close(second, A) == null); // background close cannot choose a foreground protocol
		check(r.close(first, MANUAL) == null); // explicit change wins
		check(r.add(first, A, A, AUTO, true));
		check(r.add(second, B, B, A, true));
		check(r.select(key -> key == first, B) == A);
		check(r.close(second, A) == null); // switched back to the original socket
		check(r.close(first, A) == AUTO);
		check(!r.add(first, null, null, null, true));
		check(r.add(first, A, A, null, true));
		check(r.close(first, A) == null); // no pre-login override
		check(r.add(first, A, A, AUTO, true));
		check(r.add(second, B, AUTO, A, true)); // AUTO probe timed out; native fallback B on wire
		check(r.close(second, AUTO) == A);
		check(r.close(first, A) == AUTO);
		check(r.add(first, A, A, AUTO, true));
		check(r.add(second, B, B, A, true));
		check(r.select(key -> key == first, MANUAL) == null); // do not silently change user preference
		check(r.close(second, MANUAL) == null);
		check(r.close(first, MANUAL) == null);
		check(r.add(first, null, AUTO, AUTO, true)); // close listener bound before asynchronous initialization
		check(r.add(second, B, B, AUTO, true));
		check(r.select(key -> key == first, B) == null); // never substitute AUTO for a live socket
		r.select(key -> key == second, B);
		r.resolve(key -> key == first ? A : B);
		check(r.select(key -> key == first, B) == A);
		check(r.close(second, A) == null && r.close(first, A) == AUTO);
		System.out.println("VFP legacy null reproduced; channel ordering, explicit resume, AUTO timeout and cleanup passed.");
	}
}
