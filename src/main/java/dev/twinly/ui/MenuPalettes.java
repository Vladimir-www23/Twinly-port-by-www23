package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.TwinlyConfig;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Stock enum keys stay valid in old configs; user themes have stable IDs independent of labels. */
public final class MenuPalettes {
	static final int NAME_LIMIT = 32;
	// Keep the seven-slot on-disk shape for rollback. The last two used to override the logo.
	static final int COLORS = 7;
	private static final List<Entry> STOCK = Arrays.stream(Theme.Palette.values()).map(Entry::stock).toList();

	private List<Entry> custom = new ArrayList<>();
	private Set<String> hidden = new HashSet<>();
	private @Nullable String selected;
	private transient @Nullable List<Entry> choices;

	record Entry(String id, String name, int[] colors) {
		static Entry stock(Theme.Palette p) {
			return new Entry(p.name(), "", new int[]{p.panel, p.control, p.controlHover, p.accent,
				p.accentHi, p.accent, p.accentHi});
		}

		boolean builtin() { return !id.startsWith("user:"); }

		String label() {
			return builtin() ? L10n.t("twinly.settings.palette_" + id.toLowerCase(Locale.ROOT)) : name;
		}

		int accent() { return colors[3]; }
		int highlight() { return colors[4]; }
	}

	/** Ignore a damaged or missing theme without resetting unrelated Minecraft or Twinly settings. */
	public void load(TwinlyConfig config) {
		if (config.palette == null) config.palette = Theme.Palette.BLUE;
		List<Entry> valid = new ArrayList<>();
		Set<String> ids = new HashSet<>();
		for (Entry e : STOCK) ids.add(e.id);
		if (custom != null) {
			for (Entry e : custom) {
				if (e == null || e.id == null || e.builtin() || !validName(e.name)
					|| e.colors == null || e.colors.length != COLORS || !ids.add(e.id)) continue;
				valid.add(new Entry(e.id, e.name.strip(), normalize(e.colors)));
			}
		}
		custom = valid;
		if (hidden == null) hidden = new HashSet<>();
		else hidden.retainAll(ids);
		choices = null;
		select(config, current(config));
	}

	static boolean validName(@Nullable String name) {
		return name != null && !name.isBlank() && name.length() <= NAME_LIMIT
			&& name.codePoints().noneMatch(cp -> Character.isISOControl(cp) || cp == 0xA7 || Character.getType(cp) == Character.FORMAT);
	}

	static int[] normalize(int[] source) {
		int[] copy = source.clone();
		for (int i = 0; i < copy.length; i++) copy[i] = (i == 0 ? 0xF5000000 : 0xFF000000) | (copy[i] & 0xFFFFFF);
		copy[5] = copy[3];
		copy[6] = copy[4];
		return copy;
	}

	List<Entry> all() {
		if (choices == null) {
			ArrayList<Entry> list = new ArrayList<>(STOCK);
			list.addAll(custom);
			choices = List.copyOf(list);
		}
		return choices;
	}

	boolean visible(Entry entry) { return !hidden.contains(entry.id); }

	void show(Entry entry, boolean value) {
		if (value) hidden.remove(entry.id);
		else hidden.add(entry.id);
	}

	void restoreStock() {
		for (Entry e : STOCK) show(e, true);
	}

	Entry current(TwinlyConfig config) {
		if (selected != null) {
			for (Entry entry : custom) if (entry.id.equals(selected)) return entry;
		}
		return STOCK.get(config.palette.ordinal());
	}

	void select(TwinlyConfig config, Entry entry) {
		if (entry.builtin()) {
			config.palette = Theme.Palette.valueOf(entry.id);
			selected = null;
			Theme.select(config.palette);
		} else {
			selected = entry.id;
			Theme.select(entry.colors);
		}
	}

	boolean duplicate(String name, @Nullable String editing) {
		for (Entry item : custom) {
			if (!item.id.equals(editing) && item.name.equalsIgnoreCase(name.strip())) return true;
		}
		return false;
	}

	/** Editing a stock palette always saves a copy, never overwrites a stock ID. */
	Entry save(TwinlyConfig config, @Nullable String editing, String name, int[] colors, boolean suggested) {
		if (!validName(name) || duplicate(name, editing) || colors.length != COLORS) throw new IllegalArgumentException();
		int index = -1;
		for (int i = 0; i < custom.size(); i++) if (custom.get(i).id.equals(editing)) index = i;
		String id = index < 0 ? "user:" + UUID.randomUUID() : custom.get(index).id;
		Entry entry = new Entry(id, name.strip(), normalize(colors));
		if (index < 0) custom.add(entry);
		else custom.set(index, entry);
		choices = null;
		show(entry, suggested);
		select(config, entry);
		return entry;
	}

	void remove(TwinlyConfig config, Entry entry) {
		if (entry.builtin()) return;
		custom.removeIf(e -> e.id.equals(entry.id));
		hidden.remove(entry.id);
		choices = null;
		if (entry.id.equals(selected)) select(config, STOCK.get(config.palette.ordinal()));
	}
}
