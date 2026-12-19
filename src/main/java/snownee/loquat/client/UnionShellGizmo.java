package snownee.loquat.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.Vec3;
import snownee.loquat.client.render.RenderStyle;

/**
 * 1.20.1 adaptation of 26.1's union shell gizmo. Fill faces use the shared gizmo fill type (no back-face culling and
 * no depth writes), so the shell stays visible from inside the area without occluding later passes. Stroke edges are
 * emitted into the vanilla debug line buffer.
 */
public record UnionShellGizmo(UnionShell shell, RenderStyle style) {
	public void emit(PoseStack poseStack, MultiBufferSource bufferSource) {
		PoseStack.Pose pose = poseStack.last();
		if (style.hasFill()) {
			int color = style.fillColor();
			int red = red(color);
			int green = green(color);
			int blue = blue(color);
			int alpha = alpha(color);
			VertexConsumer consumer = bufferSource.getBuffer(DoubleSidedCuboidGizmo.GIZMO_FILL);
			for (UnionShell.Face face : shell.faces()) {
				addVertex(consumer, pose, UnionShell.corner(face, false, false), red, green, blue, alpha);
				addVertex(consumer, pose, UnionShell.corner(face, true, false), red, green, blue, alpha);
				addVertex(consumer, pose, UnionShell.corner(face, true, true), red, green, blue, alpha);
				addVertex(consumer, pose, UnionShell.corner(face, false, true), red, green, blue, alpha);
			}
		}
		if (style.hasStroke()) {
			int color = style.strokeColor();
			int red = red(color);
			int green = green(color);
			int blue = blue(color);
			int alpha = alpha(color);
			VertexConsumer consumer = bufferSource.getBuffer(DoubleSidedCuboidGizmo.lineType(style.strokeWidth(), alpha < 0xFF));
			for (UnionShell.Edge edge : shell.edges()) {
				Vec3 from = edge.from();
				Vec3 to = edge.to();
				float dx = (float) (to.x - from.x);
				float dy = (float) (to.y - from.y);
				float dz = (float) (to.z - from.z);
				consumer.vertex(pose.pose(), (float) from.x, (float) from.y, (float) from.z)
						.color(red, green, blue, alpha)
						.normal(pose.normal(), dx, dy, dz)
						.endVertex();
				consumer.vertex(pose.pose(), (float) to.x, (float) to.y, (float) to.z)
						.color(red, green, blue, alpha)
						.normal(pose.normal(), dx, dy, dz)
						.endVertex();
			}
		}
	}

	private static void addVertex(
			VertexConsumer consumer,
			PoseStack.Pose pose,
			Vec3 pos,
			int red,
			int green,
			int blue,
			int alpha) {
		consumer.vertex(pose.pose(), (float) pos.x, (float) pos.y, (float) pos.z)
				.color(red, green, blue, alpha)
				.endVertex();
	}

	private static int red(int color) {
		return (color >> 16) & 0xFF;
	}

	private static int green(int color) {
		return (color >> 8) & 0xFF;
	}

	private static int blue(int color) {
		return color & 0xFF;
	}

	private static int alpha(int color) {
		return (color >>> 24) & 0xFF;
	}
}
