package snownee.loquat.network;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

import org.jetbrains.annotations.Nullable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import snownee.kiwi.network.KiwiPacket;
import snownee.kiwi.network.PacketHandler;
import snownee.loquat.core.action.AreaActions;
import snownee.loquat.gui.AreaGuiState;

@KiwiPacket(value = "area_gui_request", dir = KiwiPacket.Direction.PLAY_TO_SERVER)
public class CAreaGuiRequestPacket extends PacketHandler {
	public static CAreaGuiRequestPacket I;

	public static void send(long requestId) {
		I.sendToServer(buf -> buf.writeVarLong(requestId));
	}

	@Override
	@Nullable
	public CompletableFuture<FriendlyByteBuf> receive(
			Function<Runnable, CompletableFuture<FriendlyByteBuf>> executor,
			FriendlyByteBuf buf,
			@Nullable ServerPlayer sender) {
		Objects.requireNonNull(sender);
		long requestId = buf.readVarLong();
		return executor.apply(() -> {
			if (!sender.hasPermissions(2)) {
				SAreaGuiStatePacket.send(sender, requestId, AreaGuiState.empty(sender.getScoreboardName()));
				return;
			}
			SAreaGuiStatePacket.send(sender, requestId, AreaActions.snapshot(sender));
		});
	}
}
