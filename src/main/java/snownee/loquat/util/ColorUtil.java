package snownee.loquat.util;

public final class ColorUtil {
	private ColorUtil() {
	}

	public static int argb(int alpha, int red, int green, int blue) {
		return ((alpha & 0xFF) << 24) | ((red & 0xFF) << 16) | ((green & 0xFF) << 8) | (blue & 0xFF);
	}

	public static int argb(int alpha, int rgb) {
		return ((alpha & 0xFF) << 24) | (rgb & 0x00FFFFFF);
	}

	public static int multiplyAlpha(int color, float multiplier) {
		if (color == 0 || multiplier <= 0F) {
			return 0;
		}
		if (multiplier >= 1F) {
			return color;
		}
		int alpha = (int) Math.floor((((color >>> 24) & 0xFF) / 255F) * multiplier * 255F);
		return (alpha << 24) | (color & 0x00FFFFFF);
	}
}
