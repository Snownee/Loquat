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
import snownee.loquat.gui.AreaGuiAction;
import snownee.loquat.gui.AreaGuiResult;
import snownee.loquat.gui.AreaGuiState;

@KiwiPacket(value = "area_gui_action", dir = KiwiPacket.Direction.PLAY_TO_SERVER)
public class CAreaGuiActionPacket extends PacketHandler {
	public static CAreaGuiActionPacket I;

	public static void send(long requestId, AreaGuiAction action) {
		I.sendToServer(buf -> {
			buf.writeVarLong(requestId);
			AreaGuiAction.write(buf, action);
		});
	}

	@Override
	@Nullable
	public CompletableFuture<FriendlyByteBuf> receive(
			Function<Runnable, CompletableFuture<FriendlyByteBuf>> executor,
			FriendlyByteBuf buf,
			@Nullable ServerPlayer sender) {
		Objects.requireNonNull(sender);
		long requestId = buf.readVarLong();
		AreaGuiAction action = AreaGuiAction.read(buf);
		return executor.apply(() -> {
			if (!sender.hasPermissions(2)) {
				SAreaGuiResultPacket.send(
						sender,
						requestId,
						AreaGuiResult.failure("loquat.gui.error.notAllowed"),
						AreaGuiState.empty(sender.getScoreboardName()));
				return;
			}
			AreaGuiResult result = AreaActions.perform(sender, action);
			AreaGuiState state = AreaActions.snapshot(sender);
			SAreaGuiResultPacket.send(sender, requestId, result, state);
		});
	}
}
