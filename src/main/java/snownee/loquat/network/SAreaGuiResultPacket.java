package snownee.loquat.network;

import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

import org.jetbrains.annotations.Nullable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import snownee.kiwi.network.KiwiPacket;
import snownee.kiwi.network.PacketHandler;
import snownee.loquat.client.gui.AreaGuiController;
import snownee.loquat.gui.AreaGuiResult;
import snownee.loquat.gui.AreaGuiState;

@KiwiPacket(value = "area_gui_result", dir = KiwiPacket.Direction.PLAY_TO_CLIENT)
public class SAreaGuiResultPacket extends PacketHandler {
	public static SAreaGuiResultPacket I;

	public static void send(ServerPlayer player, long requestId, AreaGuiResult result, AreaGuiState state) {
		I.send(player, buf -> {
			buf.writeVarLong(requestId);
			AreaGuiResult.write(buf, result);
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
		AreaGuiResult result = AreaGuiResult.read(buf);
		AreaGuiState state = AreaGuiState.read(buf);
		return executor.apply(() -> AreaGuiController.onResult(requestId, result, state));
	}
}
