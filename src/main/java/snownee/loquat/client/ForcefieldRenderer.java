package snownee.loquat.client;

import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.WeakHashMap;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;
import snownee.loquat.core.area.AABBArea;

public class ForcefieldRenderer {
	private static final Identifier FORCEFIELD_LOCATION = Identifier.withDefaultNamespace("textures/misc/forcefield.png");
	private static final float TINT_R = 140F / 255F;
	private static final float TINT_G = 1F;
	private static final float TINT_B = 180F / 255F;
	private static final float ALPHA = 0.35F;
	private static final long ANIMATION_CYCLE_MS = 6000L;
	private static final Map<AABBArea, UnionShell> SHELL_CACHE = new WeakHashMap<>();
	private static final RenderSystem.AutoStorageIndexBuffer INDICES = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
	private static GpuBuffer vertexBuffer;
	private static int quadCount;
	private static List<AABBArea> lastAreas = List.of();

	public static void render() {
		List<AABBArea> areas = LoquatClient.get().getSelectedForcefields();
		if (!areas.equals(lastAreas)) {
			lastAreas = List.copyOf(areas);
			rebuild(lastAreas);
		}
		if (quadCount == 0) {
			return;
		}
		Minecraft minecraft = Minecraft.getInstance();
		Vec3 cameraPos = minecraft.gameRenderer.getMainCamera().position();
		TextureManager textureManager = minecraft.getTextureManager();
		AbstractTexture texture = textureManager.getTexture(FORCEFIELD_LOCATION);
		RenderTarget mainTarget = minecraft.getMainRenderTarget();
		RenderTarget weatherTarget = minecraft.levelRenderer.getWeatherTarget();
		GpuTextureView colorTexture;
		GpuTextureView depthTexture;
		if (weatherTarget != null) {
			colorTexture = weatherTarget.getColorTextureView();
			depthTexture = weatherTarget.getDepthTextureView();
		} else {
			colorTexture = mainTarget.getColorTextureView();
			depthTexture = mainTarget.getDepthTextureView();
		}
		int indexCount = quadCount * 6;
		GpuBuffer indexBuffer = INDICES.getBuffer(indexCount);
		float time = (Util.getMillis() % ANIMATION_CYCLE_MS) / (float) ANIMATION_CYCLE_MS;
		var transforms = RenderSystem.getDynamicUniforms().writeTransform(
				RenderSystem.getModelViewMatrix(),
				new Vector4f(TINT_R, TINT_G, TINT_B, ALPHA),
				new Vector3f((float) -cameraPos.x, (float) -cameraPos.y, (float) -cameraPos.z),
				new Matrix4f().translation(time, time, 0));
		try (RenderPass renderPass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
				() -> "Loquat selected area forcefield",
				colorTexture,
				OptionalInt.empty(),
				depthTexture,
				OptionalDouble.empty())) {
			renderPass.setPipeline(RenderPipelines.WORLD_BORDER);
			RenderSystem.bindDefaultUniforms(renderPass);
			renderPass.setUniform("DynamicTransforms", transforms);
			renderPass.setIndexBuffer(indexBuffer, INDICES.type());
			renderPass.bindTexture("Sampler0", texture.getTextureView(), texture.getSampler());
			renderPass.setVertexBuffer(0, vertexBuffer);
			renderPass.drawMultipleIndexed(
					List.of(new RenderPass.Draw<>(0, vertexBuffer, indexBuffer, INDICES.type(), 0, indexCount, 0)),
					null,
					null,
					List.of(),
					null);
		}
	}

	private static void rebuild(List<AABBArea> areas) {
		if (areas.isEmpty()) {
			quadCount = 0;
			return;
		}
		int faceCount = 0;
		for (AABBArea area : areas) {
			faceCount += shellOf(area).faces().size();
		}
		if (faceCount == 0) {
			quadCount = 0;
			return;
		}
		int vertexSize = DefaultVertexFormat.POSITION_TEX.getVertexSize();
		try (ByteBufferBuilder byteBuffer = ByteBufferBuilder.exactlySized(faceCount * 4 * vertexSize)) {
			BufferBuilder builder = new BufferBuilder(byteBuffer, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
			for (AABBArea area : areas) {
				for (UnionShell.Face face : shellOf(area).faces()) {
					addFace(builder, face);
				}
			}
			try (MeshData mesh = builder.buildOrThrow()) {
				long required = mesh.vertexBuffer().remaining();
				if (vertexBuffer == null || vertexBuffer.size() < required) {
					if (vertexBuffer != null) {
						vertexBuffer.close();
					}
					long capacity = Math.max(required, 4096L);
					vertexBuffer = RenderSystem.getDevice().createBuffer(
							() -> "Loquat selected area forcefield",
							GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_VERTEX,
							capacity);
				}
				RenderSystem.getDevice().createCommandEncoder().writeToBuffer(vertexBuffer.slice(), mesh.vertexBuffer());
			}
		}
		quadCount = faceCount;
	}

	private static UnionShell shellOf(AABBArea area) {
		synchronized (SHELL_CACHE) {
			return SHELL_CACHE.computeIfAbsent(
					area,
					$ -> UnionShell.build(area.getAabbs().stream().map(aabb -> aabb.inflate(0.01)).toList()));
		}
	}

	private static void addFace(BufferBuilder builder, UnionShell.Face face) {
		addVertex(builder, face, false, false);
		addVertex(builder, face, true, false);
		addVertex(builder, face, true, true);
		addVertex(builder, face, false, true);
	}

	private static void addVertex(BufferBuilder builder, UnionShell.Face face, boolean highU, boolean highV) {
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
		builder.addVertex((float) pos.x, (float) pos.y, (float) pos.z).setUv(u, v);

	}
}
