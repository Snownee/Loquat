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
import snownee.loquat.client.gui.AreaGuiController;
import snownee.loquat.gui.AreaGuiState;

@KiwiPacket
public record SAreaGuiStatePacket(long requestId, AreaGuiState state) implements CustomPacketPayload {
	public static final Type<SAreaGuiStatePacket> TYPE = new Type<>(Loquat.id("area_gui_state"));

	public static final StreamCodec<RegistryFriendlyByteBuf, SAreaGuiStatePacket> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_LONG,
			SAreaGuiStatePacket::requestId,
			AreaGuiState.STREAM_CODEC,
			SAreaGuiStatePacket::state,
			SAreaGuiStatePacket::new);

	@Override
	public Type<SAreaGuiStatePacket> type() {
		return TYPE;
	}

	public static void send(ServerPlayer player, long requestId, AreaGuiState state) {
		KPacketSender.send(new SAreaGuiStatePacket(requestId, state), player);
	}

	public static class Handler implements PlayPacketHandler<SAreaGuiStatePacket> {
		public static final StreamCodec<RegistryFriendlyByteBuf, SAreaGuiStatePacket> STREAM_CODEC = SAreaGuiStatePacket.STREAM_CODEC;

		@Override
		public StreamCodec<RegistryFriendlyByteBuf, SAreaGuiStatePacket> streamCodec() {
			return STREAM_CODEC;
		}

		@Override
		public void handle(SAreaGuiStatePacket packet, PayloadContext context) {
			context.execute(() -> AreaGuiController.onState(packet.requestId(), packet.state()));
		}
	}
}
