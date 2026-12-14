package dev.twinly.diagnostics;

import dev.twinly.diagnostics.SwitchDiagnostics.Kind;
import dev.twinly.diagnostics.SwitchDiagnostics.Recorder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** Standalone regression tests. No client, real account, network or game directory needed. */
public final class SwitchDiagnosticsCheck {
	private static final long SECOND = 1_000_000_000L;

	private static void check(boolean value, String message) {
		if (!value) throw new AssertionError(message);
	}

	public static void main(String[] args) throws Exception {
		check(!SwitchDiagnostics.enabled(), "must start disabled");
		check(!SwitchDiagnostics.frame() && SwitchDiagnostics.beginSwitch() == 0, "off hooks");
		check(SwitchDiagnostics.startTimer() == 0 && SwitchDiagnostics.captureCount() == 0, "off data");
		StackTraceElement other = new StackTraceElement("example.Private", "privateCall", "Secret.java", 3);
		StackTraceElement map = new StackTraceElement("journeymap.client.Test", "test", "Test.java", 5);
		check(SwitchDiagnostics.subsystem(new StackTraceElement[]{other}) == 0, "unknown frames anonymized");
		check(SwitchDiagnostics.subsystem(new StackTraceElement[]{other, map}) == 1, "map classification");
		check(SwitchDiagnostics.subsystem(new StackTraceElement[0]) == 0, "no stack");
		windows();
		bounds();
		export();
		System.out.println("Switch diagnostics checks passed");
	}

	private static void windows() {
		Recorder r = new Recorder();
		r.start(0);
		r.frame(SECOND / 2);
		r.frame(SECOND);
		r.frame(2 * SECOND);
		int a = r.begin(3 * SECOND);
		r.add(3 * SECOND + 1, Kind.CHUNK_PRIORITY, 0, 11);
		r.add(3 * SECOND + 2, Kind.PACK_STACK_KEPT, 0, 0);
		r.end(a, 3 * SECOND + 3);
		r.frame(4 * SECOND);
		int b = r.begin(4 * SECOND + 1);
		r.end(b, 4 * SECOND + 2);
		r.frame(5 * SECOND);
		check(!r.snapshots().getFirst().reading().complete(), "wait for two seconds from switch return");
		r.frame(5 * SECOND + 3);
		var first = r.snapshots().getFirst();
		check(first.reading().complete() && first.reading().frames() == 5, "full window");
		check(first.reading().baselineNs() == 750_000_000L && first.reading().peakNs() == 2 * SECOND, "frame stats");
		check(first.data().time[0] == SECOND, "left boundary");
		check(Arrays.asList(first.data().kind).containsAll(java.util.List.of(Kind.CHUNK_PRIORITY, Kind.PACK_STACK_KEPT)), "markers");
		check(!r.snapshots().getLast().reading().complete(), "overlap independent");
		r.frame(6 * SECOND + 2);
		check(r.snapshots().getLast().reading().complete() && r.snapshots().getFirst() == first, "immutable snapshot");
		r.stop();
		r.start(8 * SECOND);
		r.begin(8 * SECOND + 1);
		r.stop();
		check(r.snapshots().size() == 3 && !r.snapshots().getLast().finished(), "interrupted trace preserved");
	}

	private static void bounds() {
		Recorder r = new Recorder();
		r.start(0);
		for (int i = 1; i <= 11; i++) {
			int id = r.begin(3 * SECOND + i);
			r.end(id, 3 * SECOND + i + 1);
		}
		check(r.snapshots().size() == 8 && r.snapshots().getFirst().id() == 4, "latest eight switches");
		for (int i = 0; i < Recorder.SIZE + 100; i++) r.add(4 * SECOND + i, Kind.GAME_RENDER, 100, 0);
		r.frame(6 * SECOND);
		var last = r.snapshots().getLast();
		check(last.overflow() && !last.reading().complete(), "overflow must be explicit");
		check(last.data().time.length == Recorder.SIZE, "hard ring bound");
		for (int i = 1; i < last.data().time.length; i++) {
			check(last.data().time[i] >= last.data().time[i - 1], "chronology after wraparound");
		}
	}

	private static void export() throws Exception {
		Path temp = Files.createTempDirectory("twinly-trace-test-");
		Path first = null, second = null;
		try {
			try {
				SwitchDiagnostics.export(temp);
				throw new AssertionError("empty export");
			} catch (IOException expected) {
				check(!Files.exists(temp.resolve("logs")), "empty exports must not create files");
			}
			SwitchDiagnostics.setEnabled(true);
			SwitchDiagnostics.frame();
			int id = SwitchDiagnostics.beginSwitch();
			SwitchDiagnostics.mark(Kind.CHUNK_PRIORITY, 42);
			SwitchDiagnostics.mark(Kind.SWITCH_CONTEXT, 12);
			SwitchDiagnostics.finishSlowTimer(Kind.SLOW_PACKETS, 0);
			SwitchDiagnostics.finishTimer(Kind.GAME_RENDER, SwitchDiagnostics.startTimer());
			SwitchDiagnostics.endSwitch(id);
			SwitchDiagnostics.frame();
			check(SwitchDiagnostics.latest().pending(), "post-window");
			SwitchDiagnostics.setEnabled(false);
			check(!SwitchDiagnostics.latest().pending() && !SwitchDiagnostics.latest().complete(), "early stop");
			check(!Files.exists(temp.resolve("logs")), "no automatic output");
			first = SwitchDiagnostics.export(temp);
			var inProgress = SwitchDiagnostics.exportAsync(temp);
			SwitchDiagnostics.clear();
			second = inProgress.join();
			check(SwitchDiagnostics.captureCount() == 0 && !first.equals(second), "clear and unique filenames");
			check(first.getParent().equals(temp.resolve("logs").resolve("twinly")), "local destination");
			String csv = Files.readString(first);
			check(csv.equals(Files.readString(second)), "export uses click-time snapshot");
			check(csv.contains("complete=false") && csv.contains(",CHUNK_PRIORITY,0,42") && csv.contains(",FRAME,"), "partial CSV data");
			check(csv.contains(",SWITCH_BEGIN,") && csv.contains(",SWITCH_END,") && csv.contains(",GAME_RENDER,"), "timing data");
			for (String row : csv.lines().toList()) {
				if (row.startsWith("#") || row.startsWith("switch_id,")) continue;
				check(row.matches("[0-9]+,-?[0-9]+,[A-Z_]+,[0-9]+,-?[0-9]+"), "only numeric data and enum labels");
			}
			check(csv.contains(",SWITCH_CONTEXT,0,12") && !csv.contains(",SLOW_PACKETS,"), "context and disabled timer");
			check(!csv.contains(temp.toString()) && !csv.contains("Secret.java"), "no local path in export");
		} finally {
			SwitchDiagnostics.setEnabled(false);
			SwitchDiagnostics.clear();
			if (first != null) Files.deleteIfExists(first);
			if (second != null) Files.deleteIfExists(second);
			Files.deleteIfExists(temp.resolve("logs").resolve("twinly"));
			Files.deleteIfExists(temp.resolve("logs"));
			Files.deleteIfExists(temp);
		}
	}
}
