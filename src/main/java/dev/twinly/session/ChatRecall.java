package dev.twinly.session;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;

/**
 * One chronological command ledger for the installation. Origin survives mode changes.
 * Typed free text belongs to the exact session and never enters the shared ledger.
 */
final class ChatRecall {
	record Input(long at, String account, String value) {
		boolean command() { return value != null && value.startsWith("/"); }
		boolean valid() {
			return at > 0 && account != null && account.length() == 64 && command() && ChatPrivacy.recallScope(value) == ChatPrivacy.Scope.SHARED_COMMAND;
		}
	}
	static final int LIMIT = 256;
	private static long previous;
	private static long nextTime() {
		return previous = Math.max(System.currentTimeMillis(), previous + 1);
	}
	private final ChatFiles.Page<Input> commands;
	private final List<String> old;
	private final String owner;
	private final TreeMap<Long, Input> typed = new TreeMap<>();

	ChatRecall(ChatFiles files, String owner, List<String> legacy) {
		this.owner = owner;
		old = legacy.stream().filter(c -> ChatPrivacy.recallScope(c) == ChatPrivacy.Scope.SHARED_COMMAND).toList();
		commands = files.open("commands.jsonl", Input.class, Input::valid, LIMIT);
	}

	long remember(String text) {
		return remember(text, ChatPrivacy.recallScope(text));
	}

	long remember(String text, ChatPrivacy.Scope scope) {
		if (scope == ChatPrivacy.Scope.NONE) return -1;
		Input line = new Input(nextTime(), owner, text);
		if (scope == ChatPrivacy.Scope.SHARED_COMMAND) commands.append(line);
		else addTyped(line);
		return line.at();
	}

	void restoreTyped(long time, String text) {
		if (ChatPrivacy.recallScope(text) != ChatPrivacy.Scope.ENDPOINT) return;
		addTyped(new Input(time, owner, text));
	}

	private void addTyped(Input line) {
		// Archive loading is asynchronous. Pre-existing rows can arrive after live submissions.
		typed.putIfAbsent(line.at(), line);
		if (typed.size() > LIMIT) typed.pollFirstEntry();
	}

	List<String> recent(boolean separate) {
		var merged = new ArrayList<>(typed.values());
		for (var command : commands.rows()) {
			if (!separate || owner.equals(command.account())) merged.add(command);
		}
		merged.sort(Comparator.comparingLong(Input::at));
		var result = new ArrayDeque<String>();
		if (!separate) for (String value : old) add(result, value);
		for (Input entry : merged) add(result, entry.value());
		return List.copyOf(result);
	}

	void clearTyped() { typed.clear(); }

	private static void add(ArrayDeque<String> output, String value) {
		if (value.equals(output.peekLast())) return;
		if (output.size() >= LIMIT) output.removeFirst();
		output.addLast(value);
	}
}
