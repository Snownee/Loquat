package snownee.loquat.core.area;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongCollection;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import snownee.loquat.AreaTypes;
import snownee.loquat.util.AABBSerializer;
import snownee.loquat.util.LoquatUtil;
import snownee.loquat.util.TransformUtil;

public class AABBArea extends Area {

	private static final double TOUCH_EPSILON = 1e-6;

	private final List<AABB> aabbs;
	private final AABB roughAABB;
	private final Object bounds;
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
			return LongSet.of(ChunkPos.pack(minX, minZ));
		}
		LongList list = new LongArrayList((maxX - minX + 1) * (maxZ - minZ + 1));
		for (int x = minX; x <= maxX; x++) {
			for (int z = minZ; z <= maxZ; z++) {
				list.add(ChunkPos.pack(x, z));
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
		public AABBArea deserialize(CompoundTag data) {
			if (data.contains("AABBs")) {
				ListTag list = data.getListOrEmpty("AABBs");
				List<AABB> aabbs = new ArrayList<>(list.size());
				for (int i = 0; i < list.size(); i++) {
					aabbs.add(AABBSerializer.read(list.getListOrEmpty(i)));
				}
				return new AABBArea(aabbs);
			}
			return new AABBArea(AABBSerializer.read(data.getListOrEmpty("AABB")));
		}

		@Override
		public CompoundTag serialize(CompoundTag data, AABBArea area) {
			if (area.aabbs.size() == 1) {
				data.put("AABB", AABBSerializer.write(area.aabbs.get(0)));
			} else {
				ListTag list = new ListTag();
				for (AABB aabb : area.aabbs) {
					list.add(AABBSerializer.write(aabb));
				}
				data.put("AABBs", list);
			}
			return data;
		}

		@Override
		public Meta meta(CompoundTag data) {
			AABBArea area = deserialize(data);
			return new Meta(area.bounds, area.getChunksIn(), area.roughAABB);
		}

	}
}
