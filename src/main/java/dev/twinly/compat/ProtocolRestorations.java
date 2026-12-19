package dev.twinly.compat;

import java.util.ArrayList;
import java.util.List;

/** Guarded by its caller's translator lock. A background join does not select a new UI owner. */
public final class ProtocolRestorations<C,V> {
	private record Entry<C,V>(C channel, V version, V selection) {
		boolean owns(V current) { return current != null && (current == version || current == selection); }
	}
	private final List<Entry<C,V>> channels = new ArrayList<>();
	private V baseline;

	public boolean add(C channel, V version, V selection, V beforeJoin, boolean foreground) {
		if ((version == null && selection == null) || channels.stream().anyMatch(e -> e.channel == channel)) return false;
		if (channels.isEmpty()) baseline = beforeJoin != null ? beforeJoin : selection != null ? selection : version;
		Entry<C,V> entry = new Entry<>(channel, version, selection);
		channels.add(foreground ? channels.size() : 0, entry);
		return true;
	}

	/** Vanilla registers the close listener before an asynchronous pipeline necessarily publishes its target. */
	public void resolve(java.util.function.Function<C,V> negotiated) {
		for (int i = 0; i < channels.size(); i++) {
			Entry<C,V> e = channels.get(i);
			if (e.version != null) continue;
			V actual = negotiated.apply(e.channel);
			if (actual != null) channels.set(i, new Entry<>(e.channel, actual, e.selection));
		}
	}

	/** Explicit player selection only. Swap UI rules to the chosen socket's observed version;
	 * never change wire protocol or overwrite a manual protocol picker change. */
	public V select(java.util.function.Predicate<C> matches, V current) {
		for (int i = 0; i < channels.size(); i++) {
			Entry<C,V> selected = channels.get(i);
			if (!matches.test(selected.channel)) continue;
			Entry<C,V> old = channels.get(channels.size() - 1);
			channels.add(channels.remove(i));
			return old.owns(current) && selected.version != current ? selected.version : null;
		}
		return null;
	}

	/** Returns a known protocol to restore, or null to leave the existing selection alone. */
	public V close(C channel, V selected) {
		for (int i = 0; i < channels.size(); i++) {
			Entry<C,V> entry = channels.get(i);
			if (entry.channel != channel) continue;
			boolean owner = i == channels.size() - 1;
			channels.remove(i);
			V next = channels.isEmpty() ? baseline : channels.get(channels.size() - 1).version;
			if (channels.isEmpty()) baseline = null;
			// A stale callback must not revert a newer user/protocol selection.
			return owner && entry.owns(selected) && next != selected ? next : null;
		}
		return null;
	}
}
