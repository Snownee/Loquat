package snownee.loquat.util;

import java.util.List;

import com.mojang.serialization.Codec;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.phys.AABB;

public interface AABBSerializer {

	Codec<AABB> CODEC = Codec.DOUBLE.listOf(6, 6).xmap(
			values -> new AABB(values.get(0), values.get(1), values.get(2), values.get(3), values.get(4), values.get(5)),
			aabb -> List.of(aabb.minX, aabb.minY, aabb.minZ, aabb.maxX, aabb.maxY, aabb.maxZ));

	StreamCodec<ByteBuf, AABB> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.DOUBLE,
			aabb -> aabb.minX,
			ByteBufCodecs.DOUBLE,
			aabb -> aabb.minY,
			ByteBufCodecs.DOUBLE,
			aabb -> aabb.minZ,
			ByteBufCodecs.DOUBLE,
			aabb -> aabb.maxX,
			ByteBufCodecs.DOUBLE,
			aabb -> aabb.maxY,
			ByteBufCodecs.DOUBLE,
			aabb -> aabb.maxZ,
			AABB::new);

}
