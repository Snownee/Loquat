package snownee.loquat.network;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

import org.jetbrains.annotations.Nullable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import snownee.kiwi.network.KiwiPacket;
import snownee.kiwi.network.PacketHandler;
import snownee.loquat.core.AreaManager;
import snownee.loquat.core.action.AreaActions;
import snownee.loquat.core.select.SelectionManager;

@KiwiPacket(value = "enable_outline_mode", dir = KiwiPacket.Direction.PLAY_TO_SERVER)
public class CEnableOutlineModePacket extends PacketHandler {
	public static CEnableOutlineModePacket I;

	public static void send() {
		I.sendToServer(buf -> {
		});
	}

	@Override
	@Nullable
	public CompletableFuture<FriendlyByteBuf> receive(
			Function<Runnable, CompletableFuture<FriendlyByteBuf>> executor,
			FriendlyByteBuf buf,
			@Nullable ServerPlayer sender) {
		Objects.requireNonNull(sender);
		if (!SelectionManager.isHoldingTool(sender)) {
			return null;
		}
		return executor.apply(() -> AreaActions.setOutlineMode(sender, AreaManager.of(sender.serverLevel()), true));
	}
}
