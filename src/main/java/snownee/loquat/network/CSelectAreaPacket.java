package snownee.loquat.network;

import java.util.UUID;

import net.minecraft.core.UUIDUtil;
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
import snownee.loquat.core.AreaManager;
import snownee.loquat.core.area.Area;
import snownee.loquat.core.select.SelectionManager;

@KiwiPacket
public record CSelectAreaPacket(boolean select, UUID uuid) implements CustomPacketPayload {
	public static final Type<CSelectAreaPacket> TYPE = new Type<>(Loquat.id("select_area"));

	@Override
	public Type<CSelectAreaPacket> type() {
		return TYPE;
	}

	public static void send(boolean select, UUID uuid) {
		KPacketSender.sendToServer(new CSelectAreaPacket(select, uuid));
	}

	public static class Handler implements PlayPacketHandler<CSelectAreaPacket> {
		public static final StreamCodec<RegistryFriendlyByteBuf, CSelectAreaPacket> STREAM_CODEC = StreamCodec.composite(
				ByteBufCodecs.BOOL,
				CSelectAreaPacket::select,
				UUIDUtil.STREAM_CODEC,
				CSelectAreaPacket::uuid,
				CSelectAreaPacket::new);

		@Override
		public StreamCodec<RegistryFriendlyByteBuf, CSelectAreaPacket> streamCodec() {
			return STREAM_CODEC;
		}

		@Override
		public void handle(CSelectAreaPacket packet, PayloadContext context) {
			ServerPlayer sender = context.serverPlayer();
			if (!sender.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
				return;
			}
			context.execute(() -> {
				AreaManager manager = AreaManager.of(sender.level());
				Area area = manager.get(packet.uuid());
				if (area == null) {
					return;
				}
				SelectionManager selections = SelectionManager.of(sender);
				if (packet.select()) {
					selections.getSelectedAreas().add(area.getUuid());
				} else {
					selections.getSelectedAreas().remove(area.getUuid());
				}
				SSyncSelectionPacket.sync(sender);
			});
		}
	}
}
