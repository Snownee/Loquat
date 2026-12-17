package snownee.loquat.util;

import java.util.stream.DoubleStream;

import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.phys.AABB;

public interface AABBSerializer {

	static ListTag write(AABB aabb) {
		ListTag doubleList = new ListTag();
		DoubleStream.of(aabb.minX, aabb.minY, aabb.minZ, aabb.maxX, aabb.maxY, aabb.maxZ)
				.mapToObj(DoubleTag::valueOf)
				.forEach(doubleList::add);
		return doubleList;
	}

	static AABB read(ListTag doubleList) {
		if (doubleList.size() < 6) {
			throw new IllegalArgumentException("Invalid AABB data: expected 6 doubles but got " + doubleList.size());
		}
		return new AABB(
				doubleList.getDoubleOr(0, 0),
				doubleList.getDoubleOr(1, 0),
				doubleList.getDoubleOr(2, 0),
				doubleList.getDoubleOr(3, 0),
				doubleList.getDoubleOr(4, 0),
				doubleList.getDoubleOr(5, 0));
	}

}
