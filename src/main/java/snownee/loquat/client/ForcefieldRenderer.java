package snownee.loquat.client;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.WeakHashMap;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.jetbrains.annotations.Nullable;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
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
import snownee.loquat.client.LoquatClient.SelectedForcefield;
import snownee.loquat.core.area.AABBArea;

public class ForcefieldRenderer {
	private static final Identifier FORCEFIELD_LOCATION = Identifier.withDefaultNamespace("textures/misc/forcefield.png");
	private static final double BASE_INFLATE = 0.01;
	private static final float ALPHA = 0.35F;
	private static final long ANIMATION_CYCLE_MS = 6000L;
	private static final Map<AABBArea, UnionShell> SHELL_CACHE = new WeakHashMap<>();
	private static final RenderSystem.AutoStorageIndexBuffer INDICES = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
	private static final Object UNIFORM_ARGUMENT = new Object();
	@Nullable
	private static GpuBuffer vertexBuffer;
	private static int quadCount;
	private static List<GeometryKey> lastGeometry = List.of();
	private static List<Range> ranges = List.of();

	public static void render() {
		List<SelectedForcefield> selected = LoquatClient.get().getSelectedForcefields();
		List<GeometryKey> geometry = new ArrayList<>(selected.size());
		for (SelectedForcefield area : selected) {
			geometry.add(new GeometryKey(area.area(), area.inflate()));
		}
		if (!geometry.equals(lastGeometry)) {
			lastGeometry = List.copyOf(geometry);
			rebuild(selected);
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
			colorTexture = Objects.requireNonNull(weatherTarget.getColorTextureView());
			depthTexture = weatherTarget.getDepthTextureView();
		} else {
			colorTexture = Objects.requireNonNull(mainTarget.getColorTextureView());
			depthTexture = mainTarget.getDepthTextureView();
		}
		Map<Tint, List<Range>> byTint = new LinkedHashMap<>();
		for (int i = 0; i < selected.size(); i++) {
			SelectedForcefield forcefield = selected.get(i);
			float alpha = Math.min(1F, ALPHA * forcefield.opacity());
			if (alpha <= 0.001F) {
				continue;
			}
			int rgb = forcefield.color();
			Tint tint = new Tint(
					(rgb >> 16) & 0xFF,
					(rgb >> 8) & 0xFF,
					rgb & 0xFF,
					Math.round(alpha * 255F));
			byTint.computeIfAbsent(tint, $ -> new ArrayList<>()).add(ranges.get(i));
		}
		if (byTint.isEmpty()) {
			return;
		}
		int indexCount = quadCount * 6;
		GpuBuffer indexBuffer = INDICES.getBuffer(indexCount);
		float time = (Util.getMillis() % ANIMATION_CYCLE_MS) / (float) ANIMATION_CYCLE_MS;
		Matrix4f animationMatrix = new Matrix4f().translation(time, time, 0);
		Vector3f offset = new Vector3f((float) -cameraPos.x, (float) -cameraPos.y, (float) -cameraPos.z);
		List<ColorBatch> batches = new ArrayList<>(byTint.size());
		for (Map.Entry<Tint, List<Range>> entry : byTint.entrySet()) {
			Tint tint = entry.getKey();
			GpuBufferSlice transforms = RenderSystem.getDynamicUniforms().writeTransform(
					RenderSystem.getModelViewMatrix(),
					new Vector4f(tint.red() / 255F, tint.green() / 255F, tint.blue() / 255F, tint.alpha() / 255F),
					offset,
					animationMatrix);
			batches.add(new ColorBatch(transforms, entry.getValue()));
		}
		try (RenderPass renderPass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
				() -> "Loquat selected area forcefield",
				colorTexture,
				OptionalInt.empty(),
				depthTexture,
				OptionalDouble.empty())) {
			renderPass.setPipeline(RenderPipelines.WORLD_BORDER);
			RenderSystem.bindDefaultUniforms(renderPass);
			renderPass.setIndexBuffer(indexBuffer, INDICES.type());
			renderPass.bindTexture("Sampler0", texture.getTextureView(), texture.getSampler());
			renderPass.setVertexBuffer(0, Objects.requireNonNull(vertexBuffer));
			for (ColorBatch batch : batches) {
				renderPass.setUniform("DynamicTransforms", batch.transforms());
				List<RenderPass.Draw<Object>> draws = new ArrayList<>(batch.ranges().size());
				for (Range range : batch.ranges()) {
					if (range.indexCount() > 0) {
						draws.add(new RenderPass.Draw<>(
								0,
								vertexBuffer,
								indexBuffer,
								INDICES.type(),
								range.firstIndex(),
								range.indexCount(),
								0));
					}
				}
				if (!draws.isEmpty()) {
					renderPass.drawMultipleIndexed(draws, null, null, List.of(), UNIFORM_ARGUMENT);
				}
			}
		}
	}

	private static void rebuild(List<SelectedForcefield> selected) {
		if (selected.isEmpty()) {
			quadCount = 0;
			ranges = List.of();
			return;
		}
		List<UnionShell> shells = new ArrayList<>(selected.size());
		int faceCount = 0;
		for (SelectedForcefield area : selected) {
			UnionShell shell = shellOf(area.area(), area.inflate());
			shells.add(shell);
			faceCount += shell.faces().size();
		}
		if (faceCount == 0) {
			quadCount = 0;
			ranges = List.of();
			return;
		}
		List<Range> newRanges = new ArrayList<>(selected.size());
		int vertexSize = DefaultVertexFormat.POSITION_TEX.getVertexSize();
		try (ByteBufferBuilder byteBuffer = ByteBufferBuilder.exactlySized(faceCount * 4 * vertexSize)) {
			BufferBuilder builder = new BufferBuilder(byteBuffer, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
			int faceIndex = 0;
			for (UnionShell shell : shells) {
				int start = faceIndex;
				for (UnionShell.Face face : shell.faces()) {
					addFace(builder, face);
					faceIndex++;
				}
				newRanges.add(new Range(start * 6, (faceIndex - start) * 6));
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
		ranges = newRanges;
	}

	private static UnionShell shellOf(AABBArea area, double inflate) {
		if (inflate == BASE_INFLATE) {
			synchronized (SHELL_CACHE) {
				return SHELL_CACHE.computeIfAbsent(
						area,
						$ -> UnionShell.build(area.getAabbs().stream().map(aabb -> aabb.inflate(inflate)).toList()));
			}
		}
		return UnionShell.build(area.getAabbs().stream().map(aabb -> aabb.inflate(inflate)).toList());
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

	private record GeometryKey(AABBArea area, double inflate) {
	}

	private record Range(int firstIndex, int indexCount) {
	}

	private record Tint(int red, int green, int blue, int alpha) {
	}

	private record ColorBatch(GpuBufferSlice transforms, List<Range> ranges) {
	}
}
