package snownee.loquat.util;

import java.util.List;
import java.util.stream.DoubleStream;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;

import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.AABB;

public interface AABBSerializer {

	Codec<AABB> CODEC = Codec.DOUBLE.listOf().flatXmap(
			values -> values.size() == 6 ?
					DataResult.success(new AABB(values.get(0), values.get(1), values.get(2), values.get(3), values.get(4), values.get(5))) :
					DataResult.error(() -> "Invalid AABB data: expected 6 doubles but got " + values.size()),
			aabb -> DataResult.success(List.of(aabb.minX, aabb.minY, aabb.minZ, aabb.maxX, aabb.maxY, aabb.maxZ)));

	static void write(FriendlyByteBuf buf, AABB aabb) {
		buf.writeDouble(aabb.minX);
		buf.writeDouble(aabb.minY);
		buf.writeDouble(aabb.minZ);
		buf.writeDouble(aabb.maxX);
		buf.writeDouble(aabb.maxY);
		buf.writeDouble(aabb.maxZ);
	}

	static AABB read(FriendlyByteBuf buf) {
		return new AABB(
				buf.readDouble(),
				buf.readDouble(),
				buf.readDouble(),
				buf.readDouble(),
				buf.readDouble(),
				buf.readDouble());
	}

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
				doubleList.getDouble(0),
				doubleList.getDouble(1),
				doubleList.getDouble(2),
				doubleList.getDouble(3),
				doubleList.getDouble(4),
				doubleList.getDouble(5));
	}

}
