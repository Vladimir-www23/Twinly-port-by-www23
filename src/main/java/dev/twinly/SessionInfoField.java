package dev.twinly;

import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/** Stable keys for the two independent session views. A non-zero slotRows means an item grid. */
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
			: EnumSet.complementOf(EnumSet.of(INVENTORY, OFFHAND));
		Set<String> keys = new LinkedHashSet<>();
		for (SessionInfoField field : fields) keys.add(field.name());
		return keys;
	}

	public static EnumSet<SessionInfoField> selected(Set<String> saved, boolean full) {
		EnumSet<SessionInfoField> fields = EnumSet.allOf(SessionInfoField.class);
		if (!full) fields.removeIf(field -> !saved.contains(field.name()));
		return fields;
	}
}
