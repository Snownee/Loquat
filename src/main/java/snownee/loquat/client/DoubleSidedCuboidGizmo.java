package snownee.loquat.client;

import java.util.OptionalDouble;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import snownee.loquat.client.render.RenderStyle;

/**
 * 1.20.1 adaptation of 26.1's double-sided cuboid gizmo. Fill faces are emitted through a custom debug-quad render
 * type that disables back-face culling and depth writes, matching 26.1's gizmo pipeline so gizmo fills never occlude
 * later passes such as the forcefield overlay. Stroke edges use the vanilla debug line shader, with a render type per
 * line width and translucency.
 */
public record DoubleSidedCuboidGizmo(AABB aabb, RenderStyle style) {
	public static final RenderType GIZMO_FILL = States.createGizmoFill();
	private static final RenderType[][] LINE_TYPES = new RenderType[2][33];

	public void emit(PoseStack poseStack, MultiBufferSource bufferSource) {
		if (style.hasFill()) {
			VertexConsumer consumer = bufferSource.getBuffer(GIZMO_FILL);
			emitFill(consumer, poseStack.last(), aabb, style.fillColor());
		}
		if (style.hasStroke()) {
			emitLineBox(poseStack, bufferSource, aabb, style.strokeColor(), style.strokeWidth());
		}
	}

	public static void emitLineBox(PoseStack poseStack, MultiBufferSource bufferSource, AABB aabb, int color, float width) {
		VertexConsumer consumer = bufferSource.getBuffer(lineType(width, alpha(color) < 0xFF));
		LevelRenderer.renderLineBox(poseStack, consumer, aabb, red(color) / 255F, green(color) / 255F, blue(color) / 255F, alpha(color) / 255F);
	}

	public static RenderType lineType(float width, boolean translucent) {
		int variant = translucent ? 1 : 0;
		int halfPixels = Mth.clamp(Math.round(width * 2F), 1, LINE_TYPES[variant].length - 1);
		RenderType type = LINE_TYPES[variant][halfPixels];
		if (type == null) {
			type = States.createLines(halfPixels, translucent);
			LINE_TYPES[variant][halfPixels] = type;
		}
		return type;
	}

	private static void emitFill(VertexConsumer consumer, PoseStack.Pose pose, AABB aabb, int color) {
		int red = red(color);
		int green = green(color);
		int blue = blue(color);
		int alpha = alpha(color);
		double x0 = aabb.minX;
		double y0 = aabb.minY;
		double z0 = aabb.minZ;
		double x1 = aabb.maxX;
		double y1 = aabb.maxY;
		double z1 = aabb.maxZ;
		addQuad(consumer, pose, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, red, green, blue, alpha);
		addQuad(consumer, pose, x0, y0, z1, x0, y1, z1, x0, y1, z0, x0, y0, z0, red, green, blue, alpha);
		addQuad(consumer, pose, x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0, red, green, blue, alpha);
		addQuad(consumer, pose, x1, y0, z1, x0, y0, z1, x0, y1, z1, x1, y1, z1, red, green, blue, alpha);
		addQuad(consumer, pose, x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1, red, green, blue, alpha);
		addQuad(consumer, pose, x0, y0, z1, x1, y0, z1, x1, y0, z0, x0, y0, z0, red, green, blue, alpha);
	}

	private static void addQuad(
			VertexConsumer consumer,
			PoseStack.Pose pose,
			double x0,
			double y0,
			double z0,
			double x1,
			double y1,
			double z1,
			double x2,
			double y2,
			double z2,
			double x3,
			double y3,
			double z3,
			int red,
			int green,
			int blue,
			int alpha) {
		consumer.vertex(pose.pose(), (float) x0, (float) y0, (float) z0).color(red, green, blue, alpha).endVertex();
		consumer.vertex(pose.pose(), (float) x1, (float) y1, (float) z1).color(red, green, blue, alpha).endVertex();
		consumer.vertex(pose.pose(), (float) x2, (float) y2, (float) z2).color(red, green, blue, alpha).endVertex();
		consumer.vertex(pose.pose(), (float) x3, (float) y3, (float) z3).color(red, green, blue, alpha).endVertex();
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

	/**
	 * Exposes the protected 1.20.1 RenderStateShard constants needed to build the custom render types. On 1.21.1 those
	 * constants are public; on 1.20.1 they are only accessible from within a RenderStateShard subclass.
	 */
	private static final class States extends RenderStateShard {
		private States() {
			super("loquat_render_states", () -> {
			}, () -> {
			});
		}

		private static RenderType createGizmoFill() {
			return RenderType.create(
					"loquat_gizmo_fill",
					DefaultVertexFormat.POSITION_COLOR,
					VertexFormat.Mode.QUADS,
					1536,
					false,
					true,
					RenderType.CompositeState.builder()
							.setShaderState(POSITION_COLOR_SHADER)
							.setTransparencyState(TRANSLUCENT_TRANSPARENCY)
							.setCullState(NO_CULL)
							.setLayeringState(VIEW_OFFSET_Z_LAYERING)
							.setWriteMaskState(COLOR_WRITE)
							.createCompositeState(false));
		}

		private static RenderType createLines(int halfPixels, boolean translucent) {
			return RenderType.create(
					"loquat_lines_" + halfPixels + (translucent ? "_translucent" : ""),
					DefaultVertexFormat.POSITION_COLOR_NORMAL,
					VertexFormat.Mode.LINES,
					1536,
					false,
					false,
					RenderType.CompositeState.builder()
							.setShaderState(RENDERTYPE_LINES_SHADER)
							.setLineState(new LineStateShard(OptionalDouble.of(halfPixels / 2F)))
							.setLayeringState(VIEW_OFFSET_Z_LAYERING)
							.setTransparencyState(TRANSLUCENT_TRANSPARENCY)
							.setCullState(NO_CULL)
							.setWriteMaskState(translucent ? COLOR_WRITE : COLOR_DEPTH_WRITE)
							.createCompositeState(false));
		}
	}
}
