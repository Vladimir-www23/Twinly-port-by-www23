package dev.twinly.session;

import java.util.ArrayList;
import java.util.List;

/** Worker-side partition of a session's archive. Preserve journal order and exclude live entries. */
record ChatRestorePlan(List<SavedChat> displayed, List<SavedChat> typed) {
	static ChatRestorePlan of(List<SavedChat> rows, long joinedAt) {
		var displayed = new ArrayList<SavedChat>();
		var typed = new ArrayList<SavedChat>();
		for (SavedChat row : rows) {
			// ChatRecall deduplicates typed rows by their monotonic id, including input sent during load.
			if (row.typed() != null) typed.add(row);
			else if (row.at() < joinedAt) displayed.add(row);
		}
		return new ChatRestorePlan(List.copyOf(displayed), List.copyOf(typed));
	}
}
