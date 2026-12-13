package dev.twinly.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.jspecify.annotations.Nullable;

interface HubModal {
	int width();

	int height();

	void draw(GuiGraphicsExtractor g, int x, int y, int w, int h);

	default boolean fitHeight() { return false; }

	default void tick() {}

	default void closed() {}

	default void opened() {}

	default @Nullable HubModal back() {
		return null;
	}

	/** When true and {@link #back()} is present, renders the parent modal dimmed underneath. */
	default boolean isOverlay() {
		return false;
	}
}
