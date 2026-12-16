package snownee.loquat.network;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import snownee.kiwi.network.KiwiPacket;
import snownee.kiwi.network.PayloadContext;
import snownee.kiwi.network.PlayPacketHandler;
import snownee.loquat.Loquat;
import snownee.loquat.core.select.SelectionManager;

@KiwiPacket
public record CSelectionClickPacket(BlockPos pos) implements CustomPacketPayload {
	public static final Type<CSelectionClickPacket> TYPE = new Type<>(Loquat.id("selection_click"));

	@Override
	public Type<CSelectionClickPacket> type() {
		return TYPE;
	}

	public static void send(BlockPos pos) {
		ClientPlayNetworking.send(new CSelectionClickPacket(pos));
	}

	public static class Handler implements PlayPacketHandler<CSelectionClickPacket> {
		public static final StreamCodec<RegistryFriendlyByteBuf, CSelectionClickPacket> STREAM_CODEC = StreamCodec.composite(
				BlockPos.STREAM_CODEC,
				CSelectionClickPacket::pos,
				CSelectionClickPacket::new);

		@Override
		public StreamCodec<RegistryFriendlyByteBuf, CSelectionClickPacket> streamCodec() {
			return STREAM_CODEC;
		}

		@Override
		public void handle(CSelectionClickPacket packet, PayloadContext context) {
			ServerPlayer sender = context.serverPlayer();
			context.execute(() -> SelectionManager.of(sender).leftClickBlock(sender.serverLevel(), packet.pos(), sender));
		}
	}
}
