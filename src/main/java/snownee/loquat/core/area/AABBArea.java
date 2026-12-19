package snownee.loquat.core.area;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.jetbrains.annotations.Nullable;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongCollection;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import snownee.loquat.AreaTypes;
import snownee.loquat.util.AABBSerializer;
import snownee.loquat.util.LoquatUtil;
import snownee.loquat.util.StreamCodecUtil;
import snownee.loquat.util.TransformUtil;

public class AABBArea extends Area {

	private static final double TOUCH_EPSILON = 1e-6;
	private static final MapCodec<List<AABB>> BOXES_MAP_CODEC = Codec.mapEither(
			AABBSerializer.CODEC.listOf().fieldOf("AABBs"),
			AABBSerializer.CODEC.fieldOf("AABB").xmap(aabb -> List.of(aabb), list -> list.get(0)))
			.xmap(either -> either.map(list -> list, list -> list),
					boxes -> boxes.size() == 1 ? Either.right(boxes) : Either.left(boxes));
	private static final MapCodec<AABBArea> MAP_CODEC = BOXES_MAP_CODEC.flatXmap(
			AABBArea::create,
			area -> DataResult.success(area.getAabbs()));
	private static final MapCodec<Area.Type.Meta> META_MAP_CODEC = BOXES_MAP_CODEC.flatXmap(
			boxes -> create(boxes).map(area -> new Area.Type.Meta(area.getBounds(), area.getChunksIn(), area.getRoughAABB())),
			AABBArea::boxesOfMeta);
	public static final StreamCodec<RegistryFriendlyByteBuf, AABBArea> STREAM_CODEC = StreamCodecUtil.registryFriendly(
			StreamCodec.composite(
					AABBSerializer.STREAM_CODEC.apply(ByteBufCodecs.list()),
					AABBArea::getAabbs,
					AABBArea::new));

	private final List<AABB> aabbs;
	private final AABB roughAABB;
	private final Object bounds;
	@Nullable
	private volatile VoxelShape voxelShape;

	public AABBArea(AABB aabb) {
		this(List.of(aabb));
	}

	public AABBArea(List<AABB> aabbs) {
		if (aabbs.isEmpty()) {
			throw new IllegalArgumentException("An area must contain at least one box");
		}
		for (AABB aabb : aabbs) {
			if (!(aabb.minX < aabb.maxX && aabb.minY < aabb.maxY && aabb.minZ < aabb.maxZ)) {
				throw new IllegalArgumentException("Area boxes must have a positive volume: " + aabb);
			}
		}
		if (!isConnected(aabbs)) {
			throw new IllegalArgumentException("Area boxes must form a single connected component");
		}
		this.aabbs = List.copyOf(aabbs);
		double minX = Double.POSITIVE_INFINITY;
		double minY = Double.POSITIVE_INFINITY;
		double minZ = Double.POSITIVE_INFINITY;
		double maxX = Double.NEGATIVE_INFINITY;
		double maxY = Double.NEGATIVE_INFINITY;
		double maxZ = Double.NEGATIVE_INFINITY;
		for (AABB aabb : aabbs) {
			minX = Math.min(minX, aabb.minX);
			minY = Math.min(minY, aabb.minY);
			minZ = Math.min(minZ, aabb.minZ);
			maxX = Math.max(maxX, aabb.maxX);
			maxY = Math.max(maxY, aabb.maxY);
			maxZ = Math.max(maxZ, aabb.maxZ);
		}
		this.roughAABB = new AABB(minX, minY, minZ, maxX, maxY, maxZ);
		List<AABB> sorted = new ArrayList<>(aabbs);
		sorted.sort(AABBArea::compareBoxes);
		this.bounds = List.copyOf(sorted);
	}

	public static AABBArea of(double x1, double y1, double z1, double x2, double y2, double z2) {
		return new AABBArea(new AABB(x1, y1, z1, x2, y2, z2));
	}

	public static AABBArea of(Vec3 pos1, Vec3 pos2) {
		return new AABBArea(new AABB(pos1, pos2));
	}

	private static DataResult<AABBArea> create(List<AABB> aabbs) {
		try {
			return DataResult.success(new AABBArea(aabbs));
		} catch (IllegalArgumentException e) {
			return DataResult.error(e::getMessage);
		}
	}

	@SuppressWarnings("unchecked")
	private static DataResult<List<AABB>> boxesOfMeta(Area.Type.Meta meta) {
		return DataResult.success((List<AABB>) meta.bounds());
	}

	private static boolean isConnected(List<AABB> boxes) {
		int size = boxes.size();
		if (size <= 1) {
			return true;
		}
		boolean[] visited = new boolean[size];
		int[] stack = new int[size];
		int top = 0;
		stack[top++] = 0;
		visited[0] = true;
		int count = 1;
		while (top > 0) {
			int current = stack[--top];
			AABB box = boxes.get(current);
			for (int i = 0; i < size; i++) {
				if (!visited[i] && touches(box, boxes.get(i))) {
					visited[i] = true;
					count++;
					stack[top++] = i;
				}
			}
		}
		return count == size;
	}

	/**
	 * Two boxes are connected when they overlap with a positive volume or share a face with a positive area.
	 * Touching only along an edge or at a vertex does not connect them.
	 */
	private static boolean touches(AABB a, AABB b) {
		double overlapX = Math.min(a.maxX, b.maxX) - Math.max(a.minX, b.minX);
		double overlapY = Math.min(a.maxY, b.maxY) - Math.max(a.minY, b.minY);
		double overlapZ = Math.min(a.maxZ, b.maxZ) - Math.max(a.minZ, b.minZ);
		if (overlapX < -TOUCH_EPSILON || overlapY < -TOUCH_EPSILON || overlapZ < -TOUCH_EPSILON) {
			return false;
		}
		int positive = 0;
		if (overlapX > TOUCH_EPSILON) {
			positive++;
		}
		if (overlapY > TOUCH_EPSILON) {
			positive++;
		}
		if (overlapZ > TOUCH_EPSILON) {
			positive++;
		}
		return positive >= 2;
	}

	private static int compareBoxes(AABB a, AABB b) {
		int result = Double.compare(a.minX, b.minX);
		if (result != 0) {
			return result;
		}
		result = Double.compare(a.minY, b.minY);
		if (result != 0) {
			return result;
		}
		result = Double.compare(a.minZ, b.minZ);
		if (result != 0) {
			return result;
		}
		result = Double.compare(a.maxX, b.maxX);
		if (result != 0) {
			return result;
		}
		result = Double.compare(a.maxY, b.maxY);
		if (result != 0) {
			return result;
		}
		return Double.compare(a.maxZ, b.maxZ);
	}

	public List<AABB> getAabbs() {
		return aabbs;
	}

	@Override
	public boolean contains(int x, int y, int z) {
		for (AABB aabb : aabbs) {
			if (aabb.intersects(x, y, z, x + 1, y + 1, z + 1)) {
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean contains(double x, double y, double z) {
		for (AABB aabb : aabbs) {
			if (aabb.contains(x, y, z)) {
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean intersects(AABB aabb) {
		for (AABB box : aabbs) {
			if (box.intersects(aabb)) {
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean inside(AABB aabb) {
		for (AABB box : aabbs) {
			if (!LoquatUtil.isAABBFullyInsideAABB(box, aabb)) {
				return false;
			}
		}
		return true;
	}

	@Override
	public boolean contains(AABB aabb) {
		List<AABB> pieces = List.of(aabb);
		for (AABB member : aabbs) {
			if (pieces.isEmpty()) {
				return true;
			}
			List<AABB> remaining = new ArrayList<>(pieces.size() + 4);
			for (AABB piece : pieces) {
				subtract(piece, member, remaining);
			}
			pieces = remaining;
		}
		return pieces.isEmpty();
	}

	private static void subtract(AABB piece, AABB cut, List<AABB> out) {
		double ix1 = Math.max(piece.minX, cut.minX);
		double iy1 = Math.max(piece.minY, cut.minY);
		double iz1 = Math.max(piece.minZ, cut.minZ);
		double ix2 = Math.min(piece.maxX, cut.maxX);
		double iy2 = Math.min(piece.maxY, cut.maxY);
		double iz2 = Math.min(piece.maxZ, cut.maxZ);
		if (!(ix1 < ix2 && iy1 < iy2 && iz1 < iz2)) {
			out.add(piece);
			return;
		}
		if (piece.minX < ix1) {
			out.add(new AABB(piece.minX, piece.minY, piece.minZ, ix1, piece.maxY, piece.maxZ));
		}
		if (ix2 < piece.maxX) {
			out.add(new AABB(ix2, piece.minY, piece.minZ, piece.maxX, piece.maxY, piece.maxZ));
		}
		if (piece.minY < iy1) {
			out.add(new AABB(ix1, piece.minY, piece.minZ, ix2, iy1, piece.maxZ));
		}
		if (iy2 < piece.maxY) {
			out.add(new AABB(ix1, iy2, piece.minZ, ix2, piece.maxY, piece.maxZ));
		}
		if (piece.minZ < iz1) {
			out.add(new AABB(ix1, iy1, piece.minZ, ix2, iy2, iz1));
		}
		if (iz2 < piece.maxZ) {
			out.add(new AABB(ix1, iy1, iz2, ix2, iy2, piece.maxZ));
		}
	}

	@Override
	public Vec3 getCenter() {
		return roughAABB.getCenter();
	}

	@Override
	public Vec3 getOrigin() {
		return roughAABB.getMinPosition();
	}

	@Override
	public AABBArea transform(StructurePlaceSettings settings, BlockPos offset) {
		return new AABBArea(aabbs.stream().map(aabb -> TransformUtil.transform(settings, offset, aabb)).toList());
	}

	@Override
	public Stream<BlockPos> allBlockPosIn() {
		return aabbs.stream()
				.flatMap(aabb -> BlockPos.betweenClosedStream(aabb.deflate(0.25)))
				.mapToLong(BlockPos::asLong)
				.distinct()
				.mapToObj(BlockPos::of);
	}

	@Override
	public Object getBounds() {
		return bounds;
	}

	@Override
	public AABB getRoughAABB() {
		return roughAABB;
	}

	@Override
	public double distanceToSqr(Vec3 vec) {
		double min = Double.MAX_VALUE;
		for (AABB aabb : aabbs) {
			min = Math.min(min, aabb.distanceToSqr(vec));
		}
		return min;
	}

	@Override
	public Optional<Vec3> clip(Vec3 from, Vec3 to) {
		Vec3 delta = to.subtract(from);
		double closestT = Double.MAX_VALUE;
		for (AABB aabb : aabbs) {
			double t = clipBox(aabb, from, delta);
			if (t >= 0 && t < closestT) {
				closestT = t;
			}
		}
		if (closestT == Double.MAX_VALUE) {
			return Optional.empty();
		}
		return Optional.of(from.add(delta.scale(closestT)));
	}

	/**
	 * Returns the parameter of the ray-box intersection in [0, 1], or -1 if the segment misses the box. When the
	 * segment starts inside the box, the exit point is returned so an area containing the camera does not always win
	 * over a closer area the player is actually looking at.
	 */
	private static double clipBox(AABB box, Vec3 from, Vec3 delta) {
		double tMin = 0;
		double tMax = 1;
		if (Math.abs(delta.x) < 1.0E-7) {
			if (from.x < box.minX || from.x > box.maxX) {
				return -1;
			}
		} else {
			double t1 = (box.minX - from.x) / delta.x;
			double t2 = (box.maxX - from.x) / delta.x;
			if (t1 > t2) {
				double tmp = t1;
				t1 = t2;
				t2 = tmp;
			}
			tMin = Math.max(tMin, t1);
			tMax = Math.min(tMax, t2);
			if (tMin > tMax) {
				return -1;
			}
		}
		if (Math.abs(delta.y) < 1.0E-7) {
			if (from.y < box.minY || from.y > box.maxY) {
				return -1;
			}
		} else {
			double t1 = (box.minY - from.y) / delta.y;
			double t2 = (box.maxY - from.y) / delta.y;
			if (t1 > t2) {
				double tmp = t1;
				t1 = t2;
				t2 = tmp;
			}
			tMin = Math.max(tMin, t1);
			tMax = Math.min(tMax, t2);
			if (tMin > tMax) {
				return -1;
			}
		}
		if (Math.abs(delta.z) < 1.0E-7) {
			if (from.z < box.minZ || from.z > box.maxZ) {
				return -1;
			}
		} else {
			double t1 = (box.minZ - from.z) / delta.z;
			double t2 = (box.maxZ - from.z) / delta.z;
			if (t1 > t2) {
				double tmp = t1;
				t1 = t2;
				t2 = tmp;
			}
			tMin = Math.max(tMin, t1);
			tMax = Math.min(tMax, t2);
			if (tMin > tMax) {
				return -1;
			}
		}
		return box.contains(from) ? tMax : tMin;
	}

	@Override
	public Optional<VoxelShape> getVoxelShape() {
		VoxelShape shape = voxelShape;
		if (shape == null) {
			if (aabbs.size() == 1) {
				shape = Shapes.create(aabbs.get(0));
			} else {
				shape = Shapes.empty();
				for (AABB aabb : aabbs) {
					shape = Shapes.or(shape, Shapes.create(aabb));
				}
				shape = shape.optimize();
			}
			voxelShape = shape;
		}
		return Optional.of(shape);
	}

	@Override
	public LongCollection getChunksIn() {
		LongOpenHashSet chunks = new LongOpenHashSet();
		for (AABB aabb : aabbs) {
			chunks.addAll(getChunksIn(aabb));
		}
		return chunks;
	}

	public static LongCollection getChunksIn(AABB aabb) {
		int minX = SectionPos.blockToSectionCoord(aabb.minX);
		int minZ = SectionPos.blockToSectionCoord(aabb.minZ);
		int maxX = SectionPos.blockToSectionCoord(aabb.maxX);
		int maxZ = SectionPos.blockToSectionCoord(aabb.maxZ);
		if (minX == maxX && minZ == maxZ) {
			return LongSet.of(ChunkPos.asLong(minX, minZ));
		}
		LongList list = new LongArrayList((maxX - minX + 1) * (maxZ - minZ + 1));
		for (int x = minX; x <= maxX; x++) {
			for (int z = minZ; z <= maxZ; z++) {
				list.add(ChunkPos.asLong(x, z));
			}
		}
		return list;
	}

	@Override
	public Area.Type<?> getType() {
		return AreaTypes.BOX;
	}

	public static class Type extends Area.Type<AABBArea> {

		@Override
		public MapCodec<AABBArea> codec() {
			return MAP_CODEC;
		}

		@Override
		public MapCodec<Area.Type.Meta> metaCodec() {
			return META_MAP_CODEC;
		}

		@Override
		public StreamCodec<RegistryFriendlyByteBuf, AABBArea> streamCodec() {
			return STREAM_CODEC;
		}

	}
}
