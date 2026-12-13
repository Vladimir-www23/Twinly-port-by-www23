package dev.twinly.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.InputConstants.Key;
import dev.twinly.L10n;
import dev.twinly.TwinlyClient;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.client.input.KeyEvent;
import org.jspecify.annotations.Nullable;

/**
 * Edits Minecraft's registered KeyMappings, not a second set of keys in the mod config.
 * Only a choice awaiting confirmation lives in the modal; all rows read the current mapping.
 */
final class KeybindModal implements HubModal {
	private final HubScreen hub;
	private final KeyMapping[] actions = {TwinlyClient.hubKey(), TwinlyClient.nextKey(), TwinlyClient.prevKey()};
	private int selected;
	private boolean listening;
	private @Nullable Key pending;

	private record Choice(int code, String label) {}

	private final Choice[][] suggestions = {
		{new Choice(InputConstants.KEY_GRAVE, L10n.t("twinly.keys.grave")),
			new Choice(InputConstants.KEY_INSERT, "Ins"), new Choice(InputConstants.KEY_F6, "F6")},
		{new Choice(InputConstants.KEY_PAGEDOWN, "PgDn"),
			new Choice(InputConstants.KEY_END, "End"), new Choice(InputConstants.KEY_F8, "F8")},
		{new Choice(InputConstants.KEY_PAGEUP, "PgUp"),
			new Choice(InputConstants.KEY_HOME, "Home"), new Choice(InputConstants.KEY_F7, "F7")}
	};

	KeybindModal(HubScreen hub) {
		this.hub = hub;
	}

	void select(int index) {
		selected = index;
		listening = false;
		pending = null;
	}

	void startCapture() {
		listening = true;
		pending = null;
	}

	boolean capture(KeyEvent event) {
		if (event.isEscape() && (listening || pending != null)) {
			select(selected);
			return true;
		}
		if (!listening) return false;
		Key key = InputConstants.getKey(event);
		if (!InputConstants.UNKNOWN.equals(key)) choose(key);
		return true;
	}

	private @Nullable KeyMapping conflict(KeyMapping target, @Nullable Key proposed) {
		for (KeyMapping other : hub.mc().options.keyMappings) {
			if (other == target || other.isUnbound()) continue;
			if (proposed == null ? target.same(other) : other.matches(proposed)) return other;
		}
		return null;
	}

	void choose(Key candidate) {
		select(selected);
		KeyMapping target = actions[selected];
		if (target.matches(candidate) || (target.isUnbound() && InputConstants.UNKNOWN.equals(candidate))) return;
		if (conflict(target, candidate) == null) apply(candidate);
		else pending = candidate;
	}

	boolean pendingConflict() {
		return pending != null;
	}

	void confirm() {
		if (pending != null) apply(pending);
	}

	private void apply(Key key) {
		// Mirror vanilla's KeyBindsScreen. Never unbind the other action, even on confirmation.
		actions[selected].setKey(key);
		KeyMapping.resetMapping();
		hub.mc().options.save();
		select(selected);
	}

	@Override
	public int width() { return 300; }

	@Override
	public int height() { return 220; }

	@Override
	public void draw(GuiGraphicsExtractor g, int x, int y, int w, int h) {
		hub.modalHeader(g, x, y, w, L10n.t("twinly.settings.keybinds"));
		for (int i = 0; i < actions.length; i++) drawRow(g, x + 12, y + 32 + i * 24, w - 24, i);
		KeyMapping target = actions[selected];
		int by = y + 111;
		for (int i = 0; i < suggestions[selected].length; i++) {
			Choice choice = suggestions[selected][i];
			Key key = InputConstants.Type.KEYBOARD.getOrCreate(choice.code);
			hub.button(g, x + 12 + 44 * i, by, 40, 18, choice.label,
				target.matches(key) ? TwinlyScreen.Style.PRIMARY : TwinlyScreen.Style.SECONDARY, () -> choose(key));
		}
		hub.button(g, x + 144, by, 84, 18, L10n.t(listening ? "twinly.btn.cancel" : "twinly.keys.custom"),
			TwinlyScreen.Style.SECONDARY, () -> {
				if (listening) select(selected);
				else startCapture();
			});
		hub.button(g, x + 232, by, 56, 18, L10n.t("twinly.keys.clear"), 0, TwinlyScreen.Style.GHOST,
			!target.isUnbound() || listening, () -> choose(InputConstants.UNKNOWN));
		drawStatus(g, x + 14, y + 142, w - 28, target);

		int bottom = y + h - 31;
		hub.button(g, x + 12, bottom, 119, 19, L10n.t("twinly.keys.controls"), TwinlyScreen.Style.GHOST, () -> {
			hub.closeModal();
			hub.mc().gui.setScreen(new KeyBindsScreen(hub, hub.mc().options));
		});
		hub.button(g, x + 136, bottom, 76, 19, L10n.t("twinly.btn.reset"), 0, TwinlyScreen.Style.SECONDARY,
			!target.isDefault(), () -> choose(target.getDefaultKey()));
		hub.button(g, x + 218, bottom, 70, 19, L10n.t("twinly.btn.done"), TwinlyScreen.Style.PRIMARY, hub::closeModal);
	}

	private void drawRow(GuiGraphicsExtractor g, int x, int y, int w, int index) {
		KeyMapping action = actions[index];
		boolean active = selected == index;
		boolean hover = hub.hovered(x, y, w, 22);
		// Gfx.panel paints the full border layer underneath; a translucent fill would
		// leak the bright accent through the text, especially in Monochrome.
		int fill = active ? Theme.CONTROL : hover ? Theme.CONTROL_HOVER : Theme.ROW;
		Gfx.panel(g, x, y, w, 22, 4, fill, active ? Theme.ACCENT_HI : Theme.ROW_BORDER);
		Gfx.icon(g, Icon.KEY, 8, x + 11, y + 11, active ? Theme.ACCENT_HI : Theme.TEXT_DIM);
		String label = L10n.t(action.getName());
		Gfx.textMid(g, Gfx.ellipsize(label, Gfx.S, 8, w - 133), Gfx.S, 8, x + 22, y + 11, active ? Theme.TEXT : Theme.TEXT_DIM);
		String key = action.isUnbound() ? L10n.t("twinly.keys.missing") : Hud.keyName(action);
		KeyMapping clash = conflict(action, null);
		if (clash != null) Gfx.icon(g, Icon.WARNING, 8, x + w - 99, y + 11, Theme.WARN);
		Gfx.textRight(g, Gfx.ellipsize(key, Gfx.S, 8, 84), Gfx.S, 8, x + w - 9, y + 11,
			clash != null ? Theme.WARN : action.isUnbound() ? Theme.TEXT_DIM : Theme.TEXT);
		if (hover) {
			if (clash != null) hub.tooltip(L10n.t("twinly.keys.conflict", L10n.t(clash.getName())));
			else if (Gfx.width(key, Gfx.S, 8) > 84 || Gfx.width(label, Gfx.S, 8) > w - 133) hub.tooltip(label + ": " + key);
		}
		hub.hit(x, y, w, 22, () -> select(index));
	}

	private void drawStatus(GuiGraphicsExtractor g, int x, int y, int w, KeyMapping action) {
		KeyMapping clash = conflict(action, pending);
		String text;
		if (listening) text = L10n.t("twinly.keys.press");
		else if (pending != null && clash != null) {
			text = L10n.t("twinly.keys.occupied", pending.getDisplayName().getString(), L10n.t(clash.getName()));
		} else if (clash != null) text = L10n.t("twinly.keys.conflict", L10n.t(clash.getName()));
		else text = L10n.t("twinly.keys.hint");
		int color = listening ? Theme.ACCENT_HI : clash != null ? Theme.WARN : Theme.TEXT_DIM;
		Gfx.textMid(g, Gfx.ellipsize(text, Gfx.R, 8, w), Gfx.R, 8, x, y, color);
		if (hub.hovered(x, y - 6, w, 12) && Gfx.width(text, Gfx.R, 8) > w) hub.tooltip(text);
		if (pendingConflict()) {
			Gfx.textMid(g, L10n.t("twinly.keys.keep"), Gfx.R, 7, x, y + 22, Theme.TEXT_DIM);
			hub.button(g, x + w - 144, y + 13, 65, 18, L10n.t("twinly.btn.cancel"), TwinlyScreen.Style.GHOST, () -> select(selected));
			hub.button(g, x + w - 76, y + 13, 76, 18, L10n.t("twinly.keys.confirm"), TwinlyScreen.Style.SECONDARY, this::confirm);
		} else {
			Gfx.textMid(g, L10n.t("twinly.keys.shared"), Gfx.R, 7, x, y + 22, Theme.TEXT_DIM);
		}
	}
}
