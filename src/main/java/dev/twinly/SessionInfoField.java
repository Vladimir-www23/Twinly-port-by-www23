package dev.twinly;

import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/** Stable keys for the independent session views. A non-zero slotRows means an item grid. */
public enum SessionInfoField {
	CPU, CHUNK_MEMORY, ALLOCATIONS, RECEIVED, SENT, TICK, FPS, PACKETS,
	CHUNKS, QUEUED, BUFFER, PING, HEALTH, HUNGER, MOUNT,
	ARMOR(1), OFFHAND(1), HOTBAR(1), INVENTORY(3);

	public final int slotRows;
	public final String key;

	SessionInfoField() {
		this(0);
	}

	SessionInfoField(int slotRows) {
		this.slotRows = slotRows;
		this.key = "twinly.info." + name().toLowerCase(Locale.ROOT);
	}

	// Persist names, not enum ordinals. Unknown fields from another version are ignored.
	public static Set<String> defaults(boolean tooltip) {
		EnumSet<SessionInfoField> fields = tooltip
			? EnumSet.of(CPU, CHUNK_MEMORY, PING, CHUNKS, HEALTH, HUNGER)
			: EnumSet.allOf(SessionInfoField.class);
		Set<String> keys = new LinkedHashSet<>();
		for (SessionInfoField field : fields) keys.add(field.name());
		return keys;
	}

	public static Set<String> defaultPins() {
		Set<String> pins = new LinkedHashSet<>();
		pins.add(CPU.name());
		pins.add(CHUNK_MEMORY.name());
		return pins;
	}

	public static EnumSet<SessionInfoField> pinned(Set<String> saved) {
		EnumSet<SessionInfoField> fields = selected(saved, false);
		fields.removeIf(field -> field.slotRows != 0);
		return fields;
	}

	public void togglePin(Set<String> saved) {
		if (slotRows == 0 && !saved.remove(name())) saved.add(name());
	}

	public static EnumSet<SessionInfoField> selected(Set<String> saved, boolean full) {
		EnumSet<SessionInfoField> fields = EnumSet.allOf(SessionInfoField.class);
		if (!full) fields.removeIf(field -> !saved.contains(field.name()));
		return fields;
	}
}
