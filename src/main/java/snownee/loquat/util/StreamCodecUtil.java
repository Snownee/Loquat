package snownee.loquat.util;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

public interface StreamCodecUtil {

	static <V> StreamCodec<RegistryFriendlyByteBuf, V> registryFriendly(StreamCodec<ByteBuf, V> codec) {
		return new StreamCodec<>() {
			@Override
			public V decode(RegistryFriendlyByteBuf buf) {
				return codec.decode(buf);
			}

			@Override
			public void encode(RegistryFriendlyByteBuf buf, V value) {
				codec.encode(buf, value);
			}
		};
	}

}
