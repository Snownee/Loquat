package snownee.loquat.client;

import java.util.Map;
import java.util.WeakHashMap;

import snownee.loquat.core.area.AABBArea;

public final class AreaShellCache {
	public static final double BASE_INFLATE = 0.01;
	private static final Map<AABBArea, UnionShell> CACHE = new WeakHashMap<>();

	private AreaShellCache() {
	}

	public static UnionShell get(AABBArea area, double inflate) {
		if (inflate == BASE_INFLATE) {
			synchronized (CACHE) {
				return CACHE.computeIfAbsent(area, $ -> build(area, inflate));
			}
		}
		return build(area, inflate);
	}

	private static UnionShell build(AABBArea area, double inflate) {
		return UnionShell.build(area.getAabbs().stream().map(aabb -> aabb.inflate(inflate)).toList());
	}
}
