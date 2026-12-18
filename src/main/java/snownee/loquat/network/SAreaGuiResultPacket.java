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
import snownee.loquat.gui.AreaGuiResult;
import snownee.loquat.gui.AreaGuiState;

@KiwiPacket
public record SAreaGuiResultPacket(long requestId, AreaGuiResult result, AreaGuiState state) implements CustomPacketPayload {
	public static final Type<SAreaGuiResultPacket> TYPE = new Type<>(Loquat.id("area_gui_result"));

	public static final StreamCodec<RegistryFriendlyByteBuf, SAreaGuiResultPacket> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_LONG,
			SAreaGuiResultPacket::requestId,
			AreaGuiResult.STREAM_CODEC,
			SAreaGuiResultPacket::result,
			AreaGuiState.STREAM_CODEC,
			SAreaGuiResultPacket::state,
			SAreaGuiResultPacket::new);

	@Override
	public Type<SAreaGuiResultPacket> type() {
		return TYPE;
	}

	public static void send(ServerPlayer player, long requestId, AreaGuiResult result, AreaGuiState state) {
		KPacketSender.send(new SAreaGuiResultPacket(requestId, result, state), player);
	}

	public static class Handler implements PlayPacketHandler<SAreaGuiResultPacket> {
		public static final StreamCodec<RegistryFriendlyByteBuf, SAreaGuiResultPacket> STREAM_CODEC = SAreaGuiResultPacket.STREAM_CODEC;

		@Override
		public StreamCodec<RegistryFriendlyByteBuf, SAreaGuiResultPacket> streamCodec() {
			return STREAM_CODEC;
		}

		@Override
		public void handle(SAreaGuiResultPacket packet, PayloadContext context) {
			context.execute(() -> AreaGuiController.onResult(packet.requestId(), packet.result(), packet.state()));
		}
	}
}
