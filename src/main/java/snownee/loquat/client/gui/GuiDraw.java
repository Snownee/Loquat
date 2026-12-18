package snownee.loquat.client.gui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Low-level drawing primitives shared by every workbench panel. Keeping rounded rectangles and typography here
 * makes hover, focus, disabled and danger states render identically throughout the GUI.
 */
public final class GuiDraw {
	private GuiDraw() {
	}

	public static void fillRounded(GuiGraphicsExtractor graphics, float x, float y, int width, int height, float radius, int color) {
		if (width <= 0 || height <= 0) {
			return;
		}
		int ix = Math.round(x);
		int iy = Math.round(y);
		int r = Math.min(Math.round(radius), Math.min(width, height) / 2);
		if (r <= 0) {
			graphics.fill(ix, iy, ix + width, iy + height, color);
			return;
		}
		for (int row = 0; row < r; row++) {
			double distance = r - row - 0.5D;
			int inset = (int) Math.round(r - Math.sqrt((double) r * r - distance * distance));
			graphics.fill(ix + inset, iy + row, ix + width - inset, iy + row + 1, color);
			graphics.fill(ix + inset, iy + height - row - 1, ix + width - inset, iy + height - row, color);
		}
		graphics.fill(ix, iy + r, ix + width, iy + height - r, color);
	}

	public static void borderedRounded(
			GuiGraphicsExtractor graphics,
			float x,
			float y,
			int width,
			int height,
			float radius,
			int fill,
			int border
	) {
		fillRounded(graphics, x, y, width, height, radius, border);
		fillRounded(graphics, x + 1, y + 1, width - 2, height - 2, Math.max(0, radius - 1), fill);
	}

	/**
	 * Soft shadow made of a few translucent layers. Only the panel itself receives a shadow; the rest of the
	 * screen is never dimmed or blurred.
	 */
	public static void shadow(GuiGraphicsExtractor graphics, float x, float y, int width, int height, float radius) {
		shadow(graphics, x, y, width, height, radius, 1F);
	}

	public static void shadow(GuiGraphicsExtractor graphics, float x, float y, int width, int height, float radius, float alpha) {
		int shadow = mulAlpha(AreaGuiTheme.SHADOW, alpha);
		for (int spread = 4; spread >= 1; spread--) {
			fillRounded(
					graphics,
					x - spread,
					y - spread + 2,
					width + spread * 2,
					height + spread * 2,
					radius + spread,
					shadow);
		}
	}

	public static void panel(GuiGraphicsExtractor graphics, float x, float y, int width, int height) {
		panel(graphics, x, y, width, height, AreaGuiTheme.PANEL, AreaGuiTheme.PANEL_RADIUS);
	}

	public static void panel(GuiGraphicsExtractor graphics, float x, float y, int width, int height, int fill, float radius) {
		panel(graphics, x, y, width, height, fill, radius, 1F);
	}

	public static void panel(
			GuiGraphicsExtractor graphics,
			float x,
			float y,
			int width,
			int height,
			int fill,
			float radius,
			float alpha
	) {
		if (alpha <= 0F) {
			return;
		}
		shadow(graphics, x, y, width, height, radius, alpha);
		borderedRounded(
				graphics,
				x,
				y,
				width,
				height,
				radius,
				mulAlpha(fill, alpha),
				mulAlpha(AreaGuiTheme.BORDER_STRONG, alpha));
		float radiusInt = radius - 1;
		int ix = Math.round(x) + 1;
		int iy = Math.round(y) + 1;
		int r = Math.min(Math.round(radiusInt), (width - 2) / 2);
		if (r > 0 && width > 2 * r + 8) {
			graphics.fill(ix + r, iy, ix + width - 2 - r, iy + 1, mulAlpha(AreaGuiTheme.HIGHLIGHT, alpha));
		}
	}

	public static void inset(GuiGraphicsExtractor graphics, float x, float y, int width, int height, int fill) {
		borderedRounded(graphics, x, y, width, height, AreaGuiTheme.CARD_RADIUS, fill, AreaGuiTheme.BORDER);
	}

	public static void divider(GuiGraphicsExtractor graphics, float x, float y, int width) {
		graphics.fill(Math.round(x), Math.round(y), Math.round(x) + width, Math.round(y) + 1, AreaGuiTheme.DIVIDER);
	}

	public static int text(GuiGraphicsExtractor graphics, Font font, String text, int x, int y, int color) {
		graphics.text(font, text, x, y, color, false);
		return font.width(text);
	}

	public static int centeredText(GuiGraphicsExtractor graphics, Font font, String text, int centerX, int y, int color) {
		return text(graphics, font, text, centerX - font.width(text) / 2, y, color);
	}

	public static int rightText(GuiGraphicsExtractor graphics, Font font, String text, int rightX, int y, int color) {
		return text(graphics, font, text, rightX - font.width(text), y, color);
	}

	/**
	 * Cuts a single line to fit the given width, appending "..." only when something was actually removed.
	 */
	public static String truncate(Font font, String text, int maxWidth) {
		if (font.width(text) <= maxWidth) {
			return text;
		}
		String ellipsis = "...";
		int available = maxWidth - font.width(ellipsis);
		if (available <= 0) {
			return "";
		}
		return font.plainSubstrByWidth(text, available) + ellipsis;
	}

	public static int withAlpha(int color, float alpha) {
		int a = Math.round(Math.max(0F, Math.min(1F, alpha)) * 255F);
		return (color & 0x00FFFFFF) | (a << 24);
	}

	public static int mulAlpha(int color, float factor) {
		float alpha = ((color >>> 24) & 0xFF) / 255F;
		return withAlpha(color, alpha * factor);
	}

	public static int argb(int alpha, int rgb) {
		return ((alpha & 0xFF) << 24) | (rgb & 0x00FFFFFF);
	}

	public static int mix(int colorA, int colorB, float amount) {
		float t = Math.max(0F, Math.min(1F, amount));
		int a = Math.round(((colorA >>> 24) & 0xFF) + (((colorB >>> 24) & 0xFF) - ((colorA >>> 24) & 0xFF)) * t);
		int r = Math.round(((colorA >>> 16) & 0xFF) + (((colorB >>> 16) & 0xFF) - ((colorA >>> 16) & 0xFF)) * t);
		int g = Math.round(((colorA >>> 8) & 0xFF) + (((colorB >>> 8) & 0xFF) - ((colorA >>> 8) & 0xFF)) * t);
		int b = Math.round((colorA & 0xFF) + ((colorB & 0xFF) - (colorA & 0xFF)) * t);
		return (a << 24) | (r << 16) | (g << 8) | b;
	}

	public static float easeOutCubic(float t) {
		float clamped = Math.max(0F, Math.min(1F, t));
		float remaining = 1F - clamped;
		return 1F - remaining * remaining * remaining;
	}

	public static float easeInOutCubic(float t) {
		float clamped = Math.max(0F, Math.min(1F, t));
		if (clamped < 0.5F) {
			return 4F * clamped * clamped * clamped;
		}
		float remaining = -2F * clamped + 2F;
		return 1F - remaining * remaining * remaining / 2F;
	}

	public static float approach(float current, float target, float speed, float deltaSeconds) {
		float next = current + (target - current) * (1F - (float) Math.exp(-speed * deltaSeconds));
		return Math.abs(target - next) < 0.001F ? target : next;
	}
}
