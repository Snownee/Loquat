package snownee.loquat.client;

import java.util.List;

import org.lwjgl.opengl.GL11;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.Util;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import snownee.loquat.client.LoquatClient.SelectedForcefield;
import snownee.loquat.client.render.CameraView;

/**
 * Renders the forcefield overlay of selected areas. Mirrors 26.1's world border pipeline: overlay blending
 * ({@code SRC_ALPHA, ONE}), depth writing with a -3/-3 polygon offset, no back-face culling, and the vanilla
 * {@code position_tex} shader so low-alpha texture pixels are not discarded.
 *
 * <p>On 1.20.1 this is dispatched at {@code RenderLevelStageEvent.Stage.AFTER_WEATHER}, where RenderSystem's model view
 * matrix already contains the camera rotation, so vertices are emitted camera-relative directly.
 */
public class ForcefieldRenderer {
	private static final ResourceLocation FORCEFIELD_LOCATION = new ResourceLocation("textures/misc/forcefield.png");
	private static final float ALPHA = 0.35F;
	private static final long ANIMATION_CYCLE_MS = 6000L;

	public static void render() {
		List<SelectedForcefield> selected = LoquatClient.get().getSelectedForcefields();
		if (selected.isEmpty()) {
			return;
		}
		Vec3 cameraPos = CameraView.current().position();
		float time = (Util.getMillis() % ANIMATION_CYCLE_MS) / (float) ANIMATION_CYCLE_MS;
		RenderSystem.enableDepthTest();
		RenderSystem.depthFunc(GL11.GL_LEQUAL);
		RenderSystem.depthMask(true);
		RenderSystem.enableBlend();
		RenderSystem.blendFuncSeparate(
				GlStateManager.SourceFactor.SRC_ALPHA,
				GlStateManager.DestFactor.ONE,
				GlStateManager.SourceFactor.ONE,
				GlStateManager.DestFactor.ZERO);
		RenderSystem.setShader(GameRenderer::getPositionTexShader);
		RenderSystem.setShaderTexture(0, FORCEFIELD_LOCATION);
		RenderSystem.polygonOffset(-3.0F, -3.0F);
		RenderSystem.enablePolygonOffset();
		RenderSystem.disableCull();
		try {
			for (SelectedForcefield forcefield : selected) {
				float alpha = Math.min(1F, ALPHA * forcefield.opacity());
				if (alpha <= 0.001F) {
					continue;
				}
				int rgb = forcefield.color();
				float red = ((rgb >> 16) & 0xFF) / 255F;
				float green = ((rgb >> 8) & 0xFF) / 255F;
				float blue = (rgb & 0xFF) / 255F;
				float alphaQuantized = Math.round(alpha * 255F) / 255F;
				BufferBuilder builder = Tesselator.getInstance().getBuilder();
				builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
				UnionShell shell = AreaShellCache.get(forcefield.area(), forcefield.inflate());
				for (UnionShell.Face face : shell.faces()) {
					addVertex(builder, face, false, false, cameraPos, time);
					addVertex(builder, face, true, false, cameraPos, time);
					addVertex(builder, face, true, true, cameraPos, time);
					addVertex(builder, face, false, true, cameraPos, time);
				}
				RenderSystem.setShaderColor(red, green, blue, alphaQuantized);
				BufferUploader.drawWithShader(builder.end());
			}
		} finally {
			RenderSystem.enableCull();
			RenderSystem.polygonOffset(0.0F, 0.0F);
			RenderSystem.disablePolygonOffset();
			RenderSystem.disableBlend();
			RenderSystem.defaultBlendFunc();
			RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
			RenderSystem.depthMask(true);
		}
	}

	private static void addVertex(
			BufferBuilder builder,
			UnionShell.Face face,
			boolean highU,
			boolean highV,
			Vec3 cameraPos,
			float time) {
		Vec3 pos = UnionShell.corner(face, highU, highV);
		float u;
		float v;
		switch (face.axis()) {
			case 0 -> {
				u = (float) (pos.z * 0.5);
				v = (float) (pos.y * 0.5);
			}
			case 1 -> {
				u = (float) (pos.x * 0.5);
				v = (float) (pos.z * 0.5);
			}
			default -> {
				u = (float) (pos.x * 0.5);
				v = (float) (pos.y * 0.5);
			}
		}
		builder.vertex(
						pos.x - cameraPos.x,
						pos.y - cameraPos.y,
						pos.z - cameraPos.z)
				.uv(u + time, v + time)
				.endVertex();
	}
}
