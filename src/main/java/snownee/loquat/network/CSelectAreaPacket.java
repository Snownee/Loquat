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

@KiwiPacket(value = "select_area", dir = KiwiPacket.Direction.PLAY_TO_SERVER)
public class CSelectAreaPacket extends PacketHandler {
	public static CSelectAreaPacket I;

	@Override
	@Nullable
	public CompletableFuture<FriendlyByteBuf> receive(
			Function<Runnable, CompletableFuture<FriendlyByteBuf>> executor,
			FriendlyByteBuf buf,
			@Nullable ServerPlayer sender) {
		if (!Objects.requireNonNull(sender).hasPermissions(2)) {
			return null;
		}
		boolean select = buf.readBoolean();
		UUID uuid = buf.readUUID();
		return executor.apply(() -> {
			AreaManager manager = AreaManager.of(sender.serverLevel());
			Area area = manager.get(uuid);
			if (area == null) {
				return;
			}
			SelectionManager selections = SelectionManager.of(sender);
			if (select) {
				selections.getSelectedAreas().add(area.getUuid());
			} else {
				selections.getSelectedAreas().remove(area.getUuid());
			}
			SSyncSelectionPacket.sync(sender);
		});
	}

	public static void send(boolean select, UUID uuid) {
		I.sendToServer(buf -> {
			buf.writeBoolean(select);
			buf.writeUUID(uuid);
		});
	}
}
