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

	/**
	 * Soft, slightly downward shadow made of a few translucent layers. Only the panel itself receives a shadow;
	 * the rest of the screen is never dimmed or blurred.
	 */
	public static void shadow(GuiGraphicsExtractor graphics, float x, float y, int width, int height, float radius) {
		shadow(graphics, x, y, width, height, radius, 1F, 6);
	}

	public static void shadow(GuiGraphicsExtractor graphics, float x, float y, int width, int height, float radius, float alpha) {
		shadow(graphics, x, y, width, height, radius, alpha, 6);
	}

	public static void shadow(
			GuiGraphicsExtractor graphics,
			float x,
			float y,
			int width,
			int height,
			float radius,
			float alpha,
			int layers
	) {
		if (alpha <= 0F || layers <= 0) {
			return;
		}
		for (int spread = layers; spread >= 1; spread--) {
			float offsetY = 1.5F + spread * 0.65F;
			fillRounded(
					graphics,
					x - spread,
					y - spread + offsetY,
					width + spread * 2,
					height + spread * 2,
					radius + spread,
					withAlpha(AreaGuiTheme.SHADOW, alpha * 0.055F));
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
		shadow(graphics, x, y, width, height, radius, alpha, 7);
		fillRounded(graphics, x, y, width, height, radius, mulAlpha(fill, alpha));
	}

	public static void inset(GuiGraphicsExtractor graphics, float x, float y, int width, int height, int fill) {
		fillRounded(graphics, x, y, width, height, AreaGuiTheme.CARD_RADIUS, fill);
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

	public static String truncateBold(Font font, String text, int maxWidth) {
		if (font.width("§l" + text) <= maxWidth) {
			return text;
		}
		String ellipsis = "...";
		int available = maxWidth - font.width("§l" + ellipsis);
		if (available <= 0) {
			return "";
		}
		StringBuilder result = new StringBuilder();
		for (int i = 0; i < text.length(); ) {
			int codePoint = text.codePointAt(i);
			String next = result + new String(Character.toChars(codePoint));
			if (font.width("§l" + next) > available) {
				break;
			}
			result.appendCodePoint(codePoint);
			i += Character.charCount(codePoint);
		}
		return result + ellipsis;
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

	public static float easeInCubic(float t) {
		float clamped = Math.max(0F, Math.min(1F, t));
		return clamped * clamped * clamped;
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
