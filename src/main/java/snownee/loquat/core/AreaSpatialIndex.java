package snownee.loquat.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import org.jetbrains.annotations.Nullable;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;

/**
 * A region-partitioned, lazily built AABB tree. Regions keep the index sparse for distant area clusters, while the
 * per-region tree avoids scanning every area in a dense cluster. Each item is stored under every region its bounds
 * intersect, so queries must deduplicate items that span multiple regions.
 */
final class AreaSpatialIndex<T> {

	private static final int REGION_CHUNK_SHIFT = 4;
	private final Function<T, AABB> boundsGetter;
	private final Long2ObjectMap<Region<T>> regions = new Long2ObjectOpenHashMap<>();

	AreaSpatialIndex(Function<T, AABB> boundsGetter) {
		this.boundsGetter = boundsGetter;
	}

	void add(T item) {
		AABB bounds = boundsGetter.apply(item);
		int minX = regionCoord(bounds.minX);
		int minZ = regionCoord(bounds.minZ);
		int maxX = regionCoord(bounds.maxX);
		int maxZ = regionCoord(bounds.maxZ);
		for (int x = minX; x <= maxX; x++) {
			for (int z = minZ; z <= maxZ; z++) {
				Region<T> region = regions.computeIfAbsent(ChunkPos.asLong(x, z), $ -> new Region<>());
				if (region.items.add(item)) {
					region.dirty = true;
				}
			}
		}
	}

	void remove(T item) {
		AABB bounds = boundsGetter.apply(item);
		int minX = regionCoord(bounds.minX);
		int minZ = regionCoord(bounds.minZ);
		int maxX = regionCoord(bounds.maxX);
		int maxZ = regionCoord(bounds.maxZ);
		for (int x = minX; x <= maxX; x++) {
			for (int z = minZ; z <= maxZ; z++) {
				long key = ChunkPos.asLong(x, z);
				Region<T> region = regions.get(key);
				if (region.items.remove(item)) {
					if (region.items.isEmpty()) {
						regions.remove(key);
					} else {
						region.dirty = true;
						region.root = null;
					}
				}
			}
		}
	}

	/**
	 * Fills {@code out} with the unique items whose bounds intersect {@code aabb}. Both buffers are cleared first.
	 */
	void query(AABB aabb, List<T> out, Set<T> seen) {
		out.clear();
		seen.clear();
		int minX = regionCoord(aabb.minX);
		int minZ = regionCoord(aabb.minZ);
		int maxX = regionCoord(aabb.maxX);
		int maxZ = regionCoord(aabb.maxZ);
		for (int x = minX; x <= maxX; x++) {
			for (int z = minZ; z <= maxZ; z++) {
				long key = ChunkPos.asLong(x, z);
				if (!regions.containsKey(key)) {
					continue;
				}
				Region<T> region = regions.get(key);
				if (region.dirty || region.root == null) {
					rebuild(region);
				}
				queryNode(region.root, aabb, out, seen);
			}
		}
	}

	private void rebuild(Region<T> region) {
		List<T> items = new ArrayList<>(region.items);
		region.root = build(items, 0, items.size());
		region.dirty = false;
	}

	private Node<T> build(List<T> items, int from, int to) {
		AABB first = boundsGetter.apply(items.get(from));
		double minX = first.minX;
		double minY = first.minY;
		double minZ = first.minZ;
		double maxX = first.maxX;
		double maxY = first.maxY;
		double maxZ = first.maxZ;
		for (int i = from + 1; i < to; i++) {
			AABB bounds = boundsGetter.apply(items.get(i));
			minX = Math.min(minX, bounds.minX);
			minY = Math.min(minY, bounds.minY);
			minZ = Math.min(minZ, bounds.minZ);
			maxX = Math.max(maxX, bounds.maxX);
			maxY = Math.max(maxY, bounds.maxY);
			maxZ = Math.max(maxZ, bounds.maxZ);
		}
		AABB bounds = new AABB(minX, minY, minZ, maxX, maxY, maxZ);
		if (to - from == 1) {
			return new Node<>(bounds, items.get(from), null, null);
		}
		double dx = maxX - minX;
		double dy = maxY - minY;
		double dz = maxZ - minZ;
		Comparator<T> comparator;
		if (dx >= dy && dx >= dz) {
			comparator = Comparator.comparingDouble(item -> {
				AABB b = boundsGetter.apply(item);
				return b.minX + b.maxX;
			});
		} else if (dy >= dz) {
			comparator = Comparator.comparingDouble(item -> {
				AABB b = boundsGetter.apply(item);
				return b.minY + b.maxY;
			});
		} else {
			comparator = Comparator.comparingDouble(item -> {
				AABB b = boundsGetter.apply(item);
				return b.minZ + b.maxZ;
			});
		}
		items.subList(from, to).sort(comparator);
		int mid = (from + to) >>> 1;
		return new Node<>(bounds, null, build(items, from, mid), build(items, mid, to));
	}

	private void queryNode(@Nullable Node<T> node, AABB aabb, List<T> out, Set<T> seen) {
		if (node == null || !intersects(node.bounds, aabb)) {
			return;
		}
		if (node.item != null) {
			if (seen.add(node.item)) {
				out.add(node.item);
			}
			return;
		}
		queryNode(node.left, aabb, out, seen);
		queryNode(node.right, aabb, out, seen);
	}

	private static int regionCoord(double blockCoord) {
		return SectionPos.blockToSectionCoord(blockCoord) >> REGION_CHUNK_SHIFT;
	}

	private static boolean intersects(AABB a, AABB b) {
		return a.minX <= b.maxX && a.maxX >= b.minX &&
				a.minY <= b.maxY && a.maxY >= b.minY &&
				a.minZ <= b.maxZ && a.maxZ >= b.minZ;
	}

	private static final class Region<T> {
		private final Set<T> items = new HashSet<>();
		@Nullable
		private Node<T> root;
		private boolean dirty = true;
	}

	private static final class Node<T> {
		private final AABB bounds;
		@Nullable
		private final T item;
		@Nullable
		private final Node<T> left;
		@Nullable
		private final Node<T> right;

		private Node(AABB bounds, @Nullable T item, @Nullable Node<T> left, @Nullable Node<T> right) {
			this.bounds = bounds;
			this.item = item;
			this.left = left;
			this.right = right;
		}
	}
}
