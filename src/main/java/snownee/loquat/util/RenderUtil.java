package snownee.loquat.util;

import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.AABB;

public interface RenderUtil {

	static void renderLineBox(
			AABB box,
			float red,
			float green,
			float blue,
			float alpha) {
		Gizmos.cuboid(box, GizmoStyle.stroke(ARGB.color((int) (alpha * 255), (int) (red * 255), (int) (green * 255), (int) (blue * 255))));
	}
}
