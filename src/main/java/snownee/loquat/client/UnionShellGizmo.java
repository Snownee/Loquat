package snownee.loquat.client;

import net.minecraft.gizmos.Gizmo;
import net.minecraft.gizmos.GizmoPrimitives;
import net.minecraft.world.phys.Vec3;
import snownee.loquat.client.render.RenderStyle;
import snownee.loquat.util.ColorUtil;

/**
 * Renders the outer shell of a union of boxes. Like {@link DoubleSidedCuboidGizmo}, fill quads are emitted with both
 * winding orders so they stay visible from inside the area.
 */
public record UnionShellGizmo(UnionShell shell, RenderStyle style) implements Gizmo {
	@Override
	public void emit(GizmoPrimitives primitives, float alphaMultiplier) {
		if (style.hasFill()) {
			int color = ColorUtil.multiplyAlpha(style.fillColor(), alphaMultiplier);
			for (UnionShell.Face face : shell.faces()) {
				Vec3 a = UnionShell.corner(face, false, false);
				Vec3 b = UnionShell.corner(face, true, false);
				Vec3 c = UnionShell.corner(face, true, true);
				Vec3 d = UnionShell.corner(face, false, true);
				addDoubleSidedQuad(primitives, a, b, c, d, color);
			}
		}
		if (style.hasStroke()) {
			int color = ColorUtil.multiplyAlpha(style.strokeColor(), alphaMultiplier);
			for (UnionShell.Edge edge : shell.edges()) {
				primitives.addLine(edge.from(), edge.to(), color, style.strokeWidth());
			}
		}
	}

	private static void addDoubleSidedQuad(GizmoPrimitives primitives, Vec3 a, Vec3 b, Vec3 c, Vec3 d, int color) {
		primitives.addQuad(a, b, c, d, color);
		primitives.addQuad(d, c, b, a, color);
	}
}
