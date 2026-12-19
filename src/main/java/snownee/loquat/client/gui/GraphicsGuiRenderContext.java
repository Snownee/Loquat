package snownee.loquat.client.gui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.FormattedCharSequence;

/**
 * 1.20.1 implementation of {@link GuiRenderContext}, backed by {@link GuiGraphics}.
 */
final class GraphicsGuiRenderContext implements GuiRenderContext {
	private final GuiGraphics graphics;

	GraphicsGuiRenderContext(GuiGraphics graphics) {
		this.graphics = graphics;
	}

	@Override
	public void fill(int x0, int y0, int x1, int y1, int color) {
		graphics.fill(x0, y0, x1, y1, color);
	}

	@Override
	public void fillGradient(int x0, int y0, int x1, int y1, int topColor, int bottomColor) {
		graphics.fillGradient(x0, y0, x1, y1, topColor, bottomColor);
	}

	@Override
	public void text(Font font, String text, int x, int y, int color, boolean shadow) {
		int fixedColor = fixTextColor(color);
		if (fixedColor != 0) {
			graphics.drawString(font, text, x, y, fixedColor, shadow);
		}
	}

	@Override
	public void text(Font font, FormattedCharSequence text, int x, int y, int color, boolean shadow) {
		int fixedColor = fixTextColor(color);
		if (fixedColor != 0) {
			graphics.drawString(font, text, x, y, fixedColor, shadow);
		}
	}

	/**
	 * 1.20.1 {@code Font.adjustColor} forces the alpha to 0xFF when the top six alpha bits are zero, so any color with
	 * alpha 1..3 snaps to fully opaque. 26.1 only skips alpha 0 and keeps the remaining alpha values, so we skip alpha 0
	 * ourselves and lift alpha 1..3 to 4, which stays visually transparent while avoiding the opaque snap.
	 */
	private static int fixTextColor(int color) {
		int alpha = color >>> 24;
		if (alpha == 0) {
			return 0;
		}
		if (alpha < 4) {
			return (color & 0x00FFFFFF) | 0x04000000;
		}
		return color;
	}

	@Override
	public void enableScissor(int x0, int y0, int x1, int y1) {
		graphics.enableScissor(x0, y0, x1, y1);
	}

	@Override
	public void disableScissor() {
		graphics.disableScissor();
	}
}
