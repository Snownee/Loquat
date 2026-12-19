package snownee.loquat.client.render;

import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import snownee.loquat.client.DoubleSidedCuboidGizmo;
import snownee.loquat.client.UnionShell;
import snownee.loquat.client.UnionShellGizmo;

/**
 * Version-neutral entry point for world-space overlays. This is the only shared class that talks to Minecraft's
 * gizmo API; a port replaces this implementation with one backed by that version's renderer.
 */
public final class WorldRenderer {
	private WorldRenderer() {
	}

	public static void box(AABB box, RenderStyle style) {
		Gizmos.addGizmo(new DoubleSidedCuboidGizmo(box, style));
	}

	public static void shell(UnionShell shell, RenderStyle style) {
		Gizmos.addGizmo(new UnionShellGizmo(shell, style));
	}

	public static void lineBox(AABB box, int color) {
		Gizmos.cuboid(box, GizmoStyle.stroke(color));
	}

	public static void billboardText(String text, Vec3 pos, int color, float scale) {
		Gizmos.billboardText(text, pos, TextGizmo.Style.forColorAndCentered(color).withScale(scale));
	}
}
