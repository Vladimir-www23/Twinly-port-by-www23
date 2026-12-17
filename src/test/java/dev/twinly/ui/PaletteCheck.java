package dev.twinly.ui;

import com.google.gson.Gson;
import dev.twinly.TwinlyConfig;
import java.util.Arrays;

/** Exercises the same config model as the hub without initializing Minecraft or writing files. */
public final class PaletteCheck {
	private static void check(boolean ok, String message) {
		if (!ok) throw new AssertionError(message);
	}

	public static void main(String[] args) {
		Gson gson = new Gson();
		TwinlyConfig c = gson.fromJson("{\"palette\":\"PINK\",\"hubScalePercent\":125}", TwinlyConfig.class);
		MenuPalettes library = c.menuPalettes;
		library.load(c);
		check(c.palette == Theme.Palette.PINK && Theme.PANEL == Theme.Palette.PINK.panel, "old palette");
		check(library.all().size() == 6 && library.all().stream().allMatch(library::visible), "six defaults");
		for (var preset : library.all()) {
			library.select(c, preset);
			check(Theme.ACCENT == preset.accent() && SessionLabel.color() == preset.highlight(), "stock accent " + preset.id());
		}
		Theme.select(Theme.Palette.PINK);
		c.palette = Theme.Palette.PINK;
		var pink = library.current(c);
		int[] colors = pink.colors().clone();
		colors[3] = 0x00567B15;
		colors[5] = 0x0031AB71;
		colors[6] = 0x0000CAFE;
		library.show(pink, false);
		var saved = library.save(c, null, "  Mint  ", colors, true);
		colors[3] = 0;
		check(library.all().size() == 7 && !library.visible(pink) && library.visible(saved), "hide versus delete");
		check(saved.name().equals("Mint") && library.duplicate("mint", null), "trim and compare");
		check(Theme.ACCENT == 0xFF567B15 && SessionLabel.color() == Theme.ACCENT_HI, "custom highlight");
		check(saved.colors()[5] == Theme.ACCENT && saved.colors()[6] == Theme.ACCENT_HI, "legacy slots follow theme");
		int[] unreadable = saved.colors().clone();
		unreadable[0] = unreadable[4] = 0xFF000000;
		Theme.select(unreadable);
		check(SessionLabel.color() == 0xFFFFFFFF, "dark label and panel");
		unreadable[0] = unreadable[4] = 0xFFFFFFFF;
		Theme.select(unreadable);
		check(SessionLabel.color() == 0xFF000000, "light label and panel");
		library.select(c, saved);
		check(pink.colors()[3] == Theme.Palette.PINK.accent && c.palette == Theme.Palette.PINK, "stock unmodified");
		String json = gson.toJson(c);
		TwinlyConfig copy = gson.fromJson(json, TwinlyConfig.class);
		MenuPalettes m = copy.menuPalettes;
		m.load(copy);
		check(copy.hubScalePercent == 125 && m.current(copy).id().equals(saved.id()), "saved selection");
		check(Arrays.equals(saved.colors(), m.current(copy).colors()) && !m.visible(pink), "colors and hidden after reload");
		var updated = m.save(copy, saved.id(), "Mint 2", saved.colors(), false);
		check(m.all().size() == 7 && updated.id().equals(saved.id()) && !m.visible(updated), "edit in place");
		m.restoreStock();
		check(m.visible(pink) && !m.visible(updated), "restore stock only");
		m.show(updated, true);
		check(m.visible(updated), "return a custom theme to quick select");
		m.remove(copy, pink);
		check(m.all().size() == 7, "no permanent stock deletion");
		m.remove(copy, updated);
		check(m.all().size() == 6 && m.current(copy).id().equals("PINK") && Theme.ACCENT == Theme.Palette.PINK.accent, "active deletion fallback");
		check(!MenuPalettes.validName("  ") && !MenuPalettes.validName("a\nb"), "name validation");
		TwinlyConfig corrupt = gson.fromJson("{\"palette\":\"MISSING\",\"menuPalettes\":{\"hidden\":null,\"custom\":[null,{\"id\":\"user:1\",\"name\":\"Broken\",\"colors\":[1]}]}}", TwinlyConfig.class);
		corrupt.menuPalettes.load(corrupt);
		check(corrupt.menuPalettes.all().size() == 6 && corrupt.palette == Theme.Palette.BLUE, "damaged entries");
		check(PaletteEditorModal.parseHex("#abcdef") == 0xABCDEF && PaletteEditorModal.parseHex("000000") == 0, "valid hex");
		check(PaletteEditorModal.parseHex("+12345") < 0 && PaletteEditorModal.parseHex("zzff01") < 0, "invalid hex");
		System.out.println("Palette config, selection, editing, quick choices and validation passed");
	}
}
