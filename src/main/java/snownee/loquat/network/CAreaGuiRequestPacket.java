package snownee.loquat.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import snownee.kiwi.network.KPacketSender;
import snownee.kiwi.network.KiwiPacket;
import snownee.kiwi.network.PayloadContext;
import snownee.kiwi.network.PlayPacketHandler;
import snownee.loquat.Loquat;
import snownee.loquat.core.action.AreaActions;
import snownee.loquat.gui.AreaGuiState;

@KiwiPacket
public record CAreaGuiRequestPacket(long requestId) implements CustomPacketPayload {
	public static final Type<CAreaGuiRequestPacket> TYPE = new Type<>(Loquat.id("area_gui_request"));

	public static final StreamCodec<RegistryFriendlyByteBuf, CAreaGuiRequestPacket> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_LONG,
			CAreaGuiRequestPacket::requestId,
			CAreaGuiRequestPacket::new);

	@Override
	public Type<CAreaGuiRequestPacket> type() {
		return TYPE;
	}

	public static void send(long requestId) {
		KPacketSender.sendToServer(new CAreaGuiRequestPacket(requestId));
	}

	public static class Handler implements PlayPacketHandler<CAreaGuiRequestPacket> {
		public static final StreamCodec<RegistryFriendlyByteBuf, CAreaGuiRequestPacket> STREAM_CODEC = CAreaGuiRequestPacket.STREAM_CODEC;

		@Override
		public StreamCodec<RegistryFriendlyByteBuf, CAreaGuiRequestPacket> streamCodec() {
			return STREAM_CODEC;
		}

		@Override
		public void handle(CAreaGuiRequestPacket packet, PayloadContext context) {
			ServerPlayer sender = context.serverPlayer();
			context.execute(() -> {
				if (!sender.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
					KPacketSender.send(
							new SAreaGuiStatePacket(packet.requestId(), AreaGuiState.empty(sender.getScoreboardName())),
							sender);
					return;
				}
				KPacketSender.send(new SAreaGuiStatePacket(packet.requestId(), AreaActions.snapshot(sender)), sender);
			});
		}
	}
}
