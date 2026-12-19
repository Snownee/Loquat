package snownee.loquat.client.render;

/**
 * Version-neutral description of a world-space shape. Backends translate it to their own rendering primitives.
 */
public record RenderStyle(int strokeColor, float strokeWidth, int fillColor) {

	public static RenderStyle stroke(int color, float width) {
		return new RenderStyle(color, width, 0);
	}

	public static RenderStyle strokeAndFill(int strokeColor, float width, int fillColor) {
		return new RenderStyle(strokeColor, width, fillColor);
	}

	public boolean hasFill() {
		return fillColor != 0;
	}

	public boolean hasStroke() {
		return strokeColor != 0 && strokeWidth > 0F;
	}
}
