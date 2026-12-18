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
import snownee.loquat.gui.AreaGuiAction;
import snownee.loquat.gui.AreaGuiResult;
import snownee.loquat.gui.AreaGuiState;

@KiwiPacket
public record CAreaGuiActionPacket(long requestId, AreaGuiAction action) implements CustomPacketPayload {
	public static final Type<CAreaGuiActionPacket> TYPE = new Type<>(Loquat.id("area_gui_action"));

	public static final StreamCodec<RegistryFriendlyByteBuf, CAreaGuiActionPacket> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_LONG,
			CAreaGuiActionPacket::requestId,
			AreaGuiAction.STREAM_CODEC,
			CAreaGuiActionPacket::action,
			CAreaGuiActionPacket::new);

	@Override
	public Type<CAreaGuiActionPacket> type() {
		return TYPE;
	}

	public static void send(long requestId, AreaGuiAction action) {
		KPacketSender.sendToServer(new CAreaGuiActionPacket(requestId, action));
	}

	public static class Handler implements PlayPacketHandler<CAreaGuiActionPacket> {
		public static final StreamCodec<RegistryFriendlyByteBuf, CAreaGuiActionPacket> STREAM_CODEC = CAreaGuiActionPacket.STREAM_CODEC;

		@Override
		public StreamCodec<RegistryFriendlyByteBuf, CAreaGuiActionPacket> streamCodec() {
			return STREAM_CODEC;
		}

		@Override
		public void handle(CAreaGuiActionPacket packet, PayloadContext context) {
			ServerPlayer sender = context.serverPlayer();
			context.execute(() -> {
				if (!sender.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
					KPacketSender.send(
							new SAreaGuiResultPacket(
									packet.requestId(),
									AreaGuiResult.failure("loquat.gui.error.notAllowed"),
									AreaGuiState.empty(sender.getScoreboardName())),
							sender);
					return;
				}
				AreaGuiResult result = AreaActions.perform(sender, packet.action());
				AreaGuiState state = AreaActions.snapshot(sender);
				KPacketSender.send(new SAreaGuiResultPacket(packet.requestId(), result, state), sender);
			});
		}
	}
}
