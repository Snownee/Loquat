package snownee.loquat.client;

import net.minecraft.gizmos.Gizmo;
import net.minecraft.gizmos.GizmoPrimitives;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Same as vanilla {@link net.minecraft.gizmos.CuboidGizmo}, but emits fill quads with both winding orders.
 * Vanilla renders gizmo fills with back-face culling, so the faces disappear when viewed from inside the box.
 */
public record DoubleSidedCuboidGizmo(AABB aabb, GizmoStyle style) implements Gizmo {
	@Override
	public void emit(GizmoPrimitives primitives, float alphaMultiplier) {
		double x0 = aabb.minX;
		double y0 = aabb.minY;
		double z0 = aabb.minZ;
		double x1 = aabb.maxX;
		double y1 = aabb.maxY;
		double z1 = aabb.maxZ;
		if (style.hasFill()) {
			int color = style.multipliedFill(alphaMultiplier);
			addDoubleSidedQuad(primitives, new Vec3(x1, y0, z0), new Vec3(x1, y1, z0), new Vec3(x1, y1, z1), new Vec3(x1, y0, z1), color);
			addDoubleSidedQuad(primitives, new Vec3(x0, y0, z0), new Vec3(x0, y0, z1), new Vec3(x0, y1, z1), new Vec3(x0, y1, z0), color);
			addDoubleSidedQuad(primitives, new Vec3(x0, y0, z0), new Vec3(x0, y1, z0), new Vec3(x1, y1, z0), new Vec3(x1, y0, z0), color);
			addDoubleSidedQuad(primitives, new Vec3(x0, y0, z1), new Vec3(x1, y0, z1), new Vec3(x1, y1, z1), new Vec3(x0, y1, z1), color);
			addDoubleSidedQuad(primitives, new Vec3(x0, y1, z0), new Vec3(x0, y1, z1), new Vec3(x1, y1, z1), new Vec3(x1, y1, z0), color);
			addDoubleSidedQuad(primitives, new Vec3(x0, y0, z0), new Vec3(x1, y0, z0), new Vec3(x1, y0, z1), new Vec3(x0, y0, z1), color);
		}

		if (style.hasStroke()) {
			int color = style.multipliedStroke(alphaMultiplier);
			primitives.addLine(new Vec3(x0, y0, z0), new Vec3(x1, y0, z0), color, style.strokeWidth());
			primitives.addLine(new Vec3(x0, y0, z0), new Vec3(x0, y1, z0), color, style.strokeWidth());
			primitives.addLine(new Vec3(x0, y0, z0), new Vec3(x0, y0, z1), color, style.strokeWidth());
			primitives.addLine(new Vec3(x1, y0, z0), new Vec3(x1, y1, z0), color, style.strokeWidth());
			primitives.addLine(new Vec3(x1, y1, z0), new Vec3(x0, y1, z0), color, style.strokeWidth());
			primitives.addLine(new Vec3(x0, y1, z0), new Vec3(x0, y1, z1), color, style.strokeWidth());
			primitives.addLine(new Vec3(x0, y1, z1), new Vec3(x0, y0, z1), color, style.strokeWidth());
			primitives.addLine(new Vec3(x0, y0, z1), new Vec3(x1, y0, z1), color, style.strokeWidth());
			primitives.addLine(new Vec3(x1, y0, z1), new Vec3(x1, y0, z0), color, style.strokeWidth());
			primitives.addLine(new Vec3(x0, y1, z1), new Vec3(x1, y1, z1), color, style.strokeWidth());
			primitives.addLine(new Vec3(x1, y0, z1), new Vec3(x1, y1, z1), color, style.strokeWidth());
			primitives.addLine(new Vec3(x1, y1, z0), new Vec3(x1, y1, z1), color, style.strokeWidth());
		}
	}

	private static void addDoubleSidedQuad(GizmoPrimitives primitives, Vec3 a, Vec3 b, Vec3 c, Vec3 d, int color) {
		primitives.addQuad(a, b, c, d, color);
		primitives.addQuad(d, c, b, a, color);
	}
}
