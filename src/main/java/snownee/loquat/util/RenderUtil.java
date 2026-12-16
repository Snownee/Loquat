package snownee.loquat.util;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.AABB;

public interface RenderUtil {

	static void renderLineBox(
			PoseStack poseStack,
			MultiBufferSource bufferSource,
			AABB box,
			float red,
			float green,
			float blue,
			float alpha) {
		VertexConsumer consumer = bufferSource.getBuffer(RenderType.lines());
		LevelRenderer.renderLineBox(poseStack, consumer, box, red, green, blue, alpha);
	}
}
