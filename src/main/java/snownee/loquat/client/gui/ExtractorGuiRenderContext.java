package snownee.loquat.client.gui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.FormattedCharSequence;

/**
 * 26.1 implementation of {@link GuiRenderContext}. Ports replace this class with an adapter over their GuiGraphics.
 */
final class ExtractorGuiRenderContext implements GuiRenderContext {
	private final GuiGraphicsExtractor graphics;

	ExtractorGuiRenderContext(GuiGraphicsExtractor graphics) {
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
		graphics.text(font, text, x, y, color, shadow);
	}

	@Override
	public void text(Font font, FormattedCharSequence text, int x, int y, int color, boolean shadow) {
		graphics.text(font, text, x, y, color, shadow);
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
