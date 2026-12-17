package dev.twinly.session;

import dev.twinly.diagnostics.SwitchDiagnostics;
import dev.twinly.diagnostics.SwitchDiagnostics.Kind;

/** No packets or sockets. Echo keys stand in for the game's millisecond clock. */
final class SessionPingCheck {
	private static final long MS = 1_000_000L;

	private static void check(boolean value, String message) {
		if (!value) throw new AssertionError(message);
	}

	static void exercise() {
		SessionPing a = new SessionPing(), b = new SessionPing();
		long t = 1000 * MS;
		a.sent(1, t, 7);
		b.sent(1, t, -8);
		a.reply(12, t + MS);
		check(a.display(t + MS) < 0, "unknown pongs must not seed RTT");
		a.reply(1, t + 20 * MS);
		check(a.display(t + 20 * MS) == 20 && b.display(t + 20 * MS) < 0, "same key, different connection");
		a.reply(1, t + 450 * MS);
		b.reply(1, t + 110 * MS);
		check(a.display(t + 500 * MS) == 20 && b.display(t + 500 * MS) == 110, "first echo consumed once");
		a.sent(2, t + 2000 * MS, -7);
		a.reply(2, t + 2100 * MS);
		check(a.display(t + 2100 * MS) == 52, "smoothing survives role change");
		check(a.display(t + 8100 * MS) < 0, "stale HUD reading");
		a.sent(3, t + 8200 * MS, -7);
		a.reply(3, t + 8225 * MS);
		check(a.display(t + 8300 * MS) == 25, "stale data not blended into next measurement");
		b.sent(2, t + 2000 * MS, 8);
		b.sent(3, t + 4000 * MS, 8);
		b.reply(3, t + 4030 * MS);
		int latest = b.display(t + 4100 * MS);
		b.reply(2, t + 4999 * MS);
		check(latest == 78 && b.display(t + 5000 * MS) == latest, "out-of-order reply never replaces newer sample");
		a.sent(4, t + 10200 * MS, 7);
		a.reset();
		a.reply(4, t + 10230 * MS);
		check(a.display(t + 10230 * MS) < 0, "old backend ignored");
		a.sent(5, t + 12200 * MS, 7);
		a.reply(5, t + 42201 * MS);
		check(a.display(t + 42201 * MS) < 0, "timeout ignored");
		for (int i = 0; i < 17; i++) a.sent(100 + i, t + (50000 + i * 2000L) * MS, 7);
		a.reply(100, t + 82010 * MS);
		a.reply(116, t + 82015 * MS);
		check(a.display(t + 82016 * MS) == 15, "bounded probe ring still accepts latest");
		check(!SwitchDiagnostics.enabled() && SwitchDiagnostics.preview() == null, "HUD-only ping is not opt-in");
		workflow();
	}

	private static String csv() {
		var report = SwitchDiagnostics.preview();
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < report.lineCount(); i++) b.append(report.line(i)).append('\n');
		return b.toString();
	}

	private static void workflow() {
		SessionPing ping = new SessionPing();
		long mockKey = 778899001122334455L;
		ping.sent(mockKey, System.nanoTime(), 11);
		try {
			SwitchDiagnostics.setEnabled(true);
			SwitchDiagnostics.trigger(Kind.MANUAL, 0);
			ping.reply(mockKey, System.nanoTime());
			ping.sample(11, true);
			ping.sent(mockKey + 1, System.nanoTime(), -11);
			ping.reply(mockKey + 1, System.nanoTime());
			ping.reply(mockKey + 1, System.nanoTime());
			ping.sample(11, true);
			ping.sent(mockKey + 2, System.nanoTime(), 11);
			ping.reply(mockKey + 2, System.nanoTime());
			ping.sent(mockKey + 3, System.nanoTime(), 11);
			String report = csv();
			check(report.contains("rtt_samples=2") && !report.contains("77889900112233"), "echo keys and pre-consent RTT not exported");
			check(report.contains(",PING_STATUS,0,0,11,FOREGROUND") && report.contains(",PING_SENT,0,2,11,BACKGROUND"),
				"unknown sample and role at send");
			check(report.lines().anyMatch(s -> s.contains(",PING_RTT,") && s.contains(",2,11,BACKGROUND,"))
				&& report.lines().anyMatch(s -> s.contains(",PING_ABS_DELTA,") && s.contains(",3,11,FOREGROUND,")),
				"matched RTT and adjacent delta after opt-in");
			check(report.lines().filter(s -> s.contains(",PING_ABS_DELTA,")).count() == 1,
				"no derivative from a pre-opt-in sample");
			SwitchDiagnostics.clear();
			SwitchDiagnostics.trigger(Kind.MANUAL, 0);
			ping.reply(mockKey + 3, System.nanoTime());
			ping.sample(11, true);
			report = csv();
			check(report.contains("rtt_samples=0") && report.contains(",PING_STATUS,0,0,11,FOREGROUND")
				&& !report.contains(",PING_RTT,"), "clear invalidates in-flight diagnostics but not the HUD");
			SwitchDiagnostics.setEnabled(false);
			ping.sent(mockKey + 4, System.nanoTime(), 11);
			ping.reply(mockKey + 4, System.nanoTime());
			check(report.equals(csv()), "frozen report survives off-state pongs");
		} finally {
			SwitchDiagnostics.setEnabled(false);
			SwitchDiagnostics.clear();
		}
	}
}
