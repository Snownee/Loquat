package snownee.loquat.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import snownee.kiwi.network.KPacketSender;
import snownee.kiwi.network.KiwiPacket;
import snownee.kiwi.network.PayloadContext;
import snownee.kiwi.network.PlayPacketHandler;
import snownee.loquat.Loquat;
import snownee.loquat.core.AreaManager;
import snownee.loquat.core.action.AreaActions;
import snownee.loquat.core.select.SelectionManager;

@KiwiPacket
public record CEnableOutlineModePacket() implements CustomPacketPayload {
	public static final Type<CEnableOutlineModePacket> TYPE = new Type<>(Loquat.id("enable_outline_mode"));

	public static final StreamCodec<RegistryFriendlyByteBuf, CEnableOutlineModePacket> STREAM_CODEC = StreamCodec.unit(
			new CEnableOutlineModePacket());

	@Override
	public Type<CEnableOutlineModePacket> type() {
		return TYPE;
	}

	public static void send() {
		KPacketSender.sendToServer(new CEnableOutlineModePacket());
	}

	public static class Handler implements PlayPacketHandler<CEnableOutlineModePacket> {
		public static final StreamCodec<RegistryFriendlyByteBuf, CEnableOutlineModePacket> STREAM_CODEC = CEnableOutlineModePacket.STREAM_CODEC;

		@Override
		public StreamCodec<RegistryFriendlyByteBuf, CEnableOutlineModePacket> streamCodec() {
			return STREAM_CODEC;
		}

		@Override
		public void handle(CEnableOutlineModePacket packet, PayloadContext context) {
			ServerPlayer sender = context.serverPlayer();
			if (!SelectionManager.isHoldingTool(sender)) {
				return;
			}
			context.execute(() -> AreaActions.setOutlineMode(sender, AreaManager.of(sender.serverLevel()), true));
		}
	}
}
