package snownee.loquat.network;

import java.util.UUID;

import net.minecraft.core.UUIDUtil;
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
import snownee.loquat.core.area.Area;
import snownee.loquat.core.select.SelectionManager;

@KiwiPacket
public record CSelectAimedAreaPacket(UUID uuid, Action action) implements CustomPacketPayload {
	public static final Type<CSelectAimedAreaPacket> TYPE = new Type<>(Loquat.id("select_aimed_area"));

	@Override
	public Type<CSelectAimedAreaPacket> type() {
		return TYPE;
	}

	public static void send(UUID uuid, Action action) {
		KPacketSender.sendToServer(new CSelectAimedAreaPacket(uuid, action));
	}

	public static class Handler implements PlayPacketHandler<CSelectAimedAreaPacket> {
		private static final StreamCodec<RegistryFriendlyByteBuf, Action> ACTION_STREAM_CODEC = new StreamCodec<>() {
			@Override
			public Action decode(RegistryFriendlyByteBuf buf) {
				return Action.values()[buf.readVarInt()];
			}

			@Override
			public void encode(RegistryFriendlyByteBuf buf, Action action) {
				buf.writeVarInt(action.ordinal());
			}
		};
		public static final StreamCodec<RegistryFriendlyByteBuf, CSelectAimedAreaPacket> STREAM_CODEC = StreamCodec.composite(
				UUIDUtil.STREAM_CODEC,
				CSelectAimedAreaPacket::uuid,
				ACTION_STREAM_CODEC,
				CSelectAimedAreaPacket::action,
				CSelectAimedAreaPacket::new);

		@Override
		public StreamCodec<RegistryFriendlyByteBuf, CSelectAimedAreaPacket> streamCodec() {
			return STREAM_CODEC;
		}

		@Override
		public void handle(CSelectAimedAreaPacket packet, PayloadContext context) {
			ServerPlayer sender = context.serverPlayer();
			if (!SelectionManager.isHoldingTool(sender)) {
				return;
			}
			context.execute(() -> {
				AreaManager manager = AreaManager.of(sender.serverLevel());
				if (!manager.getShowOutlinePlayers().contains(sender.getUUID())) {
					return;
				}
				Area area = manager.get(packet.uuid());
				if (area == null) {
					return;
				}
				SelectionManager selections = SelectionManager.of(sender);
				var selectedAreas = selections.getSelectedAreas();
				boolean changed = switch (packet.action()) {
					case TOGGLE -> selectedAreas.remove(area.getUuid()) || selectedAreas.add(area.getUuid());
					case SELECT -> selectedAreas.add(area.getUuid());
					case DESELECT -> selectedAreas.remove(area.getUuid());
				};
				if (changed) {
					SSyncSelectionPacket.sync(sender);
				}
			});
		}
	}

	public enum Action {
		TOGGLE, SELECT, DESELECT
	}
}
