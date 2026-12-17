package snownee.loquat.core.area;

import java.util.List;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.phys.AABB;
import snownee.loquat.util.AABBSerializer;

public record Zone(List<AABB> aabbs) {

	public static final Codec<Zone> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			AABBSerializer.CODEC.listOf().fieldOf("AABBs").forGetter(Zone::aabbs)
	).apply(instance, Zone::new));

	public static final StreamCodec<ByteBuf, Zone> STREAM_CODEC = StreamCodec.composite(
			AABBSerializer.STREAM_CODEC.apply(ByteBufCodecs.list()),
			Zone::aabbs,
			Zone::new);

}
