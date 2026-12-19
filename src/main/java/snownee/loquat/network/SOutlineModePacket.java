package snownee.loquat.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import snownee.kiwi.network.KPacketSender;
import snownee.kiwi.network.KiwiPacket;
import snownee.kiwi.network.PayloadContext;
import snownee.kiwi.network.PlayPacketHandler;
import snownee.loquat.Loquat;
import snownee.loquat.client.LoquatClient;

@KiwiPacket
public record SOutlineModePacket(boolean enabled) implements CustomPacketPayload {
	public static final Type<SOutlineModePacket> TYPE = new Type<>(Loquat.id("outline_mode"));

	@Override
	public Type<SOutlineModePacket> type() {
		return TYPE;
	}

	public static void sync(ServerPlayer player, boolean enabled) {
		KPacketSender.send(new SOutlineModePacket(enabled), player);
	}

	public static class Handler implements PlayPacketHandler<SOutlineModePacket> {
		public static final StreamCodec<RegistryFriendlyByteBuf, SOutlineModePacket> STREAM_CODEC = StreamCodec.composite(
				ByteBufCodecs.BOOL,
				SOutlineModePacket::enabled,
				SOutlineModePacket::new);

		@Override
		public StreamCodec<RegistryFriendlyByteBuf, SOutlineModePacket> streamCodec() {
			return STREAM_CODEC;
		}

		@Override
		public void handle(SOutlineModePacket packet, PayloadContext context) {
			context.execute(() -> LoquatClient.get().setOutlineMode(packet.enabled()));
		}
	}
}
