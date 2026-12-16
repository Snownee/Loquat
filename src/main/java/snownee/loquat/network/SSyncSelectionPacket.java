package snownee.loquat.network;

import java.util.List;
import java.util.UUID;

import com.google.common.collect.Lists;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import snownee.kiwi.network.KiwiPacket;
import snownee.kiwi.network.PayloadContext;
import snownee.kiwi.network.PlayPacketHandler;
import snownee.loquat.Loquat;
import snownee.loquat.client.ClientHooks;
import snownee.loquat.client.LoquatClient;
import snownee.loquat.core.select.PosSelection;
import snownee.loquat.core.select.SelectionManager;

@KiwiPacket
public record SSyncSelectionPacket(List<PosSelection> selections, List<UUID> selectedAreas, String newZone) implements CustomPacketPayload {
	public static final Type<SSyncSelectionPacket> TYPE = new Type<>(Loquat.id("sync_selection"));

	@Override
	public Type<SSyncSelectionPacket> type() {
		return TYPE;
	}

	public static void sync(ServerPlayer player) {
		sync(player, "");
	}

	public static void sync(ServerPlayer player, String newZone) {
		var manager = SelectionManager.of(player);
		ServerPlayNetworking.send(
				player,
				new SSyncSelectionPacket(
						Lists.newArrayList(manager.getSelections()),
						Lists.newArrayList(manager.getSelectedAreas()),
						newZone));
	}

	public static class Handler implements PlayPacketHandler<SSyncSelectionPacket> {
		public static final StreamCodec<RegistryFriendlyByteBuf, SSyncSelectionPacket> STREAM_CODEC = new StreamCodec<>() {
			@Override
			public SSyncSelectionPacket decode(RegistryFriendlyByteBuf buf) {
				int size = buf.readVarInt();
				List<PosSelection> selections = Lists.newArrayListWithExpectedSize(size);
				for (int i = 0; i < size; i++) {
					selections.add(new PosSelection(buf.readBlockPos(), buf.readBlockPos()));
				}
				size = buf.readVarInt();
				List<UUID> selectedAreas = Lists.newArrayListWithExpectedSize(size);
				for (int i = 0; i < size; i++) {
					selectedAreas.add(buf.readUUID());
				}
				String newZone = buf.readUtf();
				return new SSyncSelectionPacket(selections, selectedAreas, newZone);
			}

			@Override
			public void encode(RegistryFriendlyByteBuf buf, SSyncSelectionPacket packet) {
				buf.writeVarInt(packet.selections().size());
				for (var selection : packet.selections()) {
					buf.writeBlockPos(selection.pos1);
					buf.writeBlockPos(selection.pos2);
				}
				buf.writeVarInt(packet.selectedAreas().size());
				for (var uuid : packet.selectedAreas()) {
					buf.writeUUID(uuid);
				}
				buf.writeUtf(packet.newZone());
			}
		};

		@Override
		public StreamCodec<RegistryFriendlyByteBuf, SSyncSelectionPacket> streamCodec() {
			return STREAM_CODEC;
		}

		@Override
		public void handle(SSyncSelectionPacket packet, PayloadContext context) {
			Player player = ClientHooks.getPlayer();
			if (player == null) {
				return;
			}
			context.execute(() -> {
				var manager = SelectionManager.of(player);
				manager.getSelections().clear();
				manager.getSelections().addAll(packet.selections());
				manager.getSelectedAreas().clear();
				manager.getSelectedAreas().addAll(packet.selectedAreas());
				if (!packet.newZone().isEmpty()) {
					LoquatClient.get().newZoneAdded(packet.newZone());
				}
			});
		}
	}
}
