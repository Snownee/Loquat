package snownee.loquat.network;

import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

import org.jetbrains.annotations.Nullable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import snownee.kiwi.network.KiwiPacket;
import snownee.kiwi.network.PacketHandler;
import snownee.loquat.core.AreaManager;
import snownee.loquat.core.area.Area;
import snownee.loquat.core.select.SelectionManager;

@KiwiPacket(value = "select_aimed_area", dir = KiwiPacket.Direction.PLAY_TO_SERVER)
public class CSelectAimedAreaPacket extends PacketHandler {
	public static CSelectAimedAreaPacket I;

	public static void send(UUID uuid, Action action) {
		I.sendToServer(buf -> {
			buf.writeUUID(uuid);
			buf.writeVarInt(action.ordinal());
		});
	}

	@Override
	@Nullable
	public CompletableFuture<FriendlyByteBuf> receive(
			Function<Runnable, CompletableFuture<FriendlyByteBuf>> executor,
			FriendlyByteBuf buf,
			@Nullable ServerPlayer sender) {
		Objects.requireNonNull(sender);
		UUID uuid = buf.readUUID();
		Action action = Action.values()[buf.readVarInt()];
		if (!SelectionManager.isHoldingTool(sender)) {
			return null;
		}
		return executor.apply(() -> {
			AreaManager manager = AreaManager.of(sender.serverLevel());
			if (!manager.getShowOutlinePlayers().contains(sender.getUUID())) {
				return;
			}
			Area area = manager.get(uuid);
			if (area == null) {
				return;
			}
			SelectionManager selections = SelectionManager.of(sender);
			var selectedAreas = selections.getSelectedAreas();
			boolean changed = switch (action) {
				case TOGGLE -> selectedAreas.remove(area.getUuid()) || selectedAreas.add(area.getUuid());
				case SELECT -> selectedAreas.add(area.getUuid());
				case DESELECT -> selectedAreas.remove(area.getUuid());
			};
			if (changed) {
				SSyncSelectionPacket.sync(sender);
			}
		});
	}

	public enum Action {
		TOGGLE, SELECT, DESELECT
	}
}
