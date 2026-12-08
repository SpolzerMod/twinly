package dev.twinly.ui;

import net.minecraft.client.gui.GuiGraphics;
import org.jspecify.annotations.Nullable;

interface HubModal {
	int width();

	int height();

	void draw(GuiGraphics g, int x, int y, int w, int h);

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
