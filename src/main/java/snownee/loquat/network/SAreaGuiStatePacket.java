package snownee.loquat.network;

import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

import org.jetbrains.annotations.Nullable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import snownee.kiwi.network.KiwiPacket;
import snownee.kiwi.network.PacketHandler;
import snownee.loquat.client.gui.AreaGuiController;
import snownee.loquat.gui.AreaGuiState;

@KiwiPacket(value = "area_gui_state", dir = KiwiPacket.Direction.PLAY_TO_CLIENT)
public class SAreaGuiStatePacket extends PacketHandler {
	public static SAreaGuiStatePacket I;

	public static void send(ServerPlayer player, long requestId, AreaGuiState state) {
		I.send(player, buf -> {
			buf.writeVarLong(requestId);
			AreaGuiState.write(buf, state);
		});
	}

	@Override
	@Nullable
	public CompletableFuture<FriendlyByteBuf> receive(
			Function<Runnable, CompletableFuture<FriendlyByteBuf>> executor,
			FriendlyByteBuf buf,
			@Nullable ServerPlayer sender) {
		long requestId = buf.readVarLong();
		AreaGuiState state = AreaGuiState.read(buf);
		return executor.apply(() -> AreaGuiController.onState(requestId, state));
	}
}
