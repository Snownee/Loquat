package snownee.loquat.util;

import net.minecraft.world.phys.AABB;
import snownee.loquat.client.render.WorldRenderer;

public interface RenderUtil {

	static void renderLineBox(
			AABB box,
			float red,
			float green,
			float blue,
			float alpha) {
		int color = ColorUtil.argb(
				(int) (alpha * 255),
				(int) (red * 255),
				(int) (green * 255),
				(int) (blue * 255));
		renderLineBox(box, color);
	}

	static void renderLineBox(AABB box, int color) {
		WorldRenderer.lineBox(box, color);
	}
}
