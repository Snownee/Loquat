package snownee.loquat.client;

import org.jetbrains.annotations.Nullable;

public final class AreaOutlineColors {
	public static final int DEFAULT_UNSELECTED = 0xFFFFFF;
	public static final int DEFAULT_SELECTED = 0xB4FFB4;

	private AreaOutlineColors() {
	}

	public static int unselected(@Nullable Integer outlineColor) {
		return outlineColor == null ? DEFAULT_UNSELECTED : outlineColor & 0xFFFFFF;
	}

	public static int selected(@Nullable Integer outlineColor) {
		if (outlineColor == null) {
			return DEFAULT_SELECTED;
		}
		return deriveSelected(outlineColor & 0xFFFFFF);
	}

	private static int deriveSelected(int rgb) {
		float r = ((rgb >> 16) & 0xFF) / 255F;
		float g = ((rgb >> 8) & 0xFF) / 255F;
		float b = (rgb & 0xFF) / 255F;
		float max = Math.max(r, Math.max(g, b));
		float min = Math.min(r, Math.min(g, b));
		float l = (max + min) / 2F;
		float h = 0;
		float s = 0;
		if (max != min) {
			float d = max - min;
			s = l > 0.5F ? d / (2F - max - min) : d / (max + min);
			if (max == r) {
				h = ((g - b) / d + (g < b ? 6F : 0F)) / 6F;
			} else if (max == g) {
				h = ((b - r) / d + 2F) / 6F;
			} else {
				h = ((r - g) / d + 4F) / 6F;
			}
		}
		if (s < 0.1F) {
			return DEFAULT_SELECTED;
		}
		float newS = Math.min(1F, s + 0.15F);
		float newL = l <= 0.55F ? Math.min(0.8F, l + 0.28F) : Math.max(0.45F, l - 0.25F);
		int selected = hslToRgb(h, newS, newL);
		return selected == rgb ? DEFAULT_SELECTED : selected;
	}

	private static int hslToRgb(float h, float s, float l) {
		float r;
		float g;
		float b;
		if (s == 0) {
			r = g = b = l;
		} else {
			float q = l < 0.5F ? l * (1F + s) : l + s - l * s;
			float p = 2F * l - q;
			r = hueToRgb(p, q, h + 1F / 3F);
			g = hueToRgb(p, q, h);
			b = hueToRgb(p, q, h - 1F / 3F);
		}
		return (clampByte(r) << 16) | (clampByte(g) << 8) | clampByte(b);
	}

	private static float hueToRgb(float p, float q, float t) {
		if (t < 0) {
			t += 1;
		}
		if (t > 1) {
			t -= 1;
		}
		if (t < 1F / 6F) {
			return p + (q - p) * 6F * t;
		}
		if (t < 0.5F) {
			return q;
		}
		if (t < 2F / 3F) {
			return p + (q - p) * (2F / 3F - t) * 6F;
		}
		return p;
	}

	private static int clampByte(float value) {
		return Math.round(Math.max(0F, Math.min(1F, value)) * 255F);
	}
}
