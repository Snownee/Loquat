package snownee.loquat.client;

import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.gizmos.Gizmo;
import net.minecraft.gizmos.GizmoPrimitives;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.world.phys.Vec3;
import snownee.loquat.core.area.AABBArea;

/**
 * Renders the outer shell of a union of boxes. Like {@link DoubleSidedCuboidGizmo}, fill quads are emitted with both
 * winding orders so they stay visible from inside the area.
 */
public record UnionShellGizmo(UnionShell shell, GizmoStyle style) implements Gizmo {

	private static final Map<AABBArea, UnionShell> CACHE = new WeakHashMap<>();

	public static UnionShellGizmo of(AABBArea area, GizmoStyle style) {
		UnionShell shell;
		synchronized (CACHE) {
			shell = CACHE.computeIfAbsent(area, $ -> UnionShell.build(area.getAabbs().stream().map(aabb -> aabb.inflate(0.01)).toList()));
		}
		return new UnionShellGizmo(shell, style);
	}

	@Override
	public void emit(GizmoPrimitives primitives, float alphaMultiplier) {
		if (style.hasFill()) {
			int color = style.multipliedFill(alphaMultiplier);
			for (UnionShell.Face face : shell.faces()) {
				Vec3 a = UnionShell.corner(face, false, false);
				Vec3 b = UnionShell.corner(face, true, false);
				Vec3 c = UnionShell.corner(face, true, true);
				Vec3 d = UnionShell.corner(face, false, true);
				addDoubleSidedQuad(primitives, a, b, c, d, color);
			}
		}
		if (style.hasStroke()) {
			int color = style.multipliedStroke(alphaMultiplier);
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
