package snownee.loquat.client.gui;

import net.minecraft.client.gui.Font;
import net.minecraft.util.FormattedCharSequence;

/**
 * Version-neutral 2D drawing surface used by the workbench UI. Ports implement this on top of their own GuiGraphics
 * class; shared UI code only depends on this interface and the Font metric API.
 */
public interface GuiRenderContext {
	void fill(int x0, int y0, int x1, int y1, int color);

	void fillGradient(int x0, int y0, int x1, int y1, int topColor, int bottomColor);

	void text(Font font, String text, int x, int y, int color, boolean shadow);

	default void text(Font font, String text, int x, int y, int color) {
		text(font, text, x, y, color, false);
	}

	void text(Font font, FormattedCharSequence text, int x, int y, int color, boolean shadow);

	default void text(Font font, FormattedCharSequence text, int x, int y, int color) {
		text(font, text, x, y, color, false);
	}

	void enableScissor(int x0, int y0, int x1, int y1);

	void disableScissor();
}
