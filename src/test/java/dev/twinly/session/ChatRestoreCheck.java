package dev.twinly.session;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Large mixed archive, opt-in replay pacing, old/new cutoff, typed id retention, and IO thread check. */
final class ChatRestoreCheck {
	static void run() throws Exception {
		var budget = new ChatRestoreBudget();
		if (budget.tick()) throw new AssertionError("limited before swap");
		budget.onSwitch();
		for (int i = 0; i < 10; i++) {
			if (!budget.tick()) throw new AssertionError("short swap window");
		}
		if (budget.tick() || ChatRestoreBudget.rowLimit(false) != 64 || ChatRestoreBudget.nanosLimit(false) != 850_000)
			throw new AssertionError("normal replay budget changed");
		for (int i = 0; i < 30; i++) {
			budget.onSwitch();
			if (!budget.tick() || ChatRestoreBudget.rowLimit(true) != 8 || ChatRestoreBudget.nanosLimit(true) != 200_000)
				throw new AssertionError("gentle swaps starve or overload replay");
		}
		var folder = Files.createTempDirectory("twinly-cp-replay");
		try (var files = new ChatFiles(folder)) {
			var page = files.open(ChatFiles.key("test") + ".jsonl", SavedChat.class, ignored -> true, 16_384);
			page.ready().get(5, TimeUnit.SECONDS);
			List<SavedChat> expectedDisplay = new ArrayList<>(), expectedTyped = new ArrayList<>();
			for (int i = 0; i < 2_048; i++) {
				var display = new SavedChat(i * 2L + 1, 1, false, List.of(), null);
				page.append(display);
				if (display.at() < 3_000) expectedDisplay.add(display);
				if (i % 16 == 0) {
					var typed = new SavedChat(i * 2L + 2, 1, false, List.of(), "line" + i);
					page.append(typed);
					expectedTyped.add(typed);
				}
			}
			var caller = Thread.currentThread();
			var baseline = page.rows();
			var plan = page.mapSnapshotAsync(rows -> {
				if (Thread.currentThread() == caller) throw new AssertionError("inline archive preparation");
				if (!rows.equals(baseline)) throw new AssertionError("snapshot order or data changed");
				return ChatRestorePlan.of(rows, 3_000);
			}).get(5, TimeUnit.SECONDS);
			if (!plan.displayed().equals(expectedDisplay) || !plan.typed().equals(expectedTyped))
				throw new AssertionError("replay crossed live cutoff, reordered or lost data");
			if (page.rows().size() != 2_176) throw new AssertionError("journal mutated during replay");
		} finally {
			try (var paths = Files.walk(folder)) {
				for (var path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
			}
		}
		System.out.println("Chat Patches experimental replay: ordered worker snapshot, cutoff, typed id retention, bounded swap window OK");
	}
}
