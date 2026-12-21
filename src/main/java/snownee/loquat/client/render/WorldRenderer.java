package snownee.loquat.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.debug.DebugRenderer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import snownee.loquat.client.DoubleSidedCuboidGizmo;
import snownee.loquat.client.UnionShell;
import snownee.loquat.client.UnionShellGizmo;

/**
 * Version-neutral entry point for world-space overlays. 26.1 emits gizmos into a per-frame collector; on 1.20.1 there
 * is no gizmo pipeline, so shapes are written immediately into the level render buffers, translated by the current
 * camera position and rotated like the level pose stack. Callers must flush the level buffer source after the render
 * pass.
 */
public final class WorldRenderer {
	// 26.1 gizmo text scale is the font transform scale times 16 (0.32 matches DebugRenderer's default 0.02F).
	private static final float TEXT_SCALE = 0.02F / 0.32F;

	private WorldRenderer() {
	}

	public static void box(AABB box, RenderStyle style) {
		new DoubleSidedCuboidGizmo(box, style).emit(poseStack(), bufferSource());
	}

	public static void shell(UnionShell shell, RenderStyle style) {
		new UnionShellGizmo(shell, style).emit(poseStack(), bufferSource());
	}

	public static void lineBox(AABB box, int color) {
		DoubleSidedCuboidGizmo.emitLineBox(poseStack(), bufferSource(), box, color, 2.5F);
	}

	public static void billboardText(String text, Vec3 pos, int color, float scale) {
		// 1.20.1's DebugRenderer.renderFloatingText adds the billboard rotation itself but expects the passed pose
		// stack to already carry the level's camera rotation (vanilla debug renderers pass the level pose stack).
		// Passing an identity stack leaves the text in unrotated world space, so it projects to the wrong screen
		// position whenever the camera is not looking along the world axes.
		DebugRenderer.renderFloatingText(
				viewPoseStack(),
				bufferSource(),
				text,
				pos.x,
				pos.y,
				pos.z,
				color,
				scale * TEXT_SCALE,
				true,
				0.0F,
				false);
	}

	private static PoseStack poseStack() {
		// On 1.20.1 the level pose stack passed to RenderLevelStageEvent carries the camera rotation and geometry
		// vertices are camera-relative. At the stages where the gizmos are emitted (before the clouds/weather pass)
		// RenderSystem's model view matrix is still identity, so reproduce the camera rotation here.
		PoseStack poseStack = viewPoseStack();
		CameraView camera = CameraView.current();
		Vec3 cameraPos = camera.position();
		poseStack.translate(-cameraPos.x, -cameraPos.y, -cameraPos.z);
		return poseStack;
	}

	private static PoseStack viewPoseStack() {
		CameraView camera = CameraView.current();
		PoseStack poseStack = new PoseStack();
		poseStack.mulPose(Axis.XP.rotationDegrees(camera.xRot()));
		poseStack.mulPose(Axis.YP.rotationDegrees(camera.yRot() + 180.0F));
		return poseStack;
	}

	private static MultiBufferSource bufferSource() {
		return Minecraft.getInstance().renderBuffers().bufferSource();
	}
}
