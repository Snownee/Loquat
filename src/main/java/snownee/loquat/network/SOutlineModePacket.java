package snownee.loquat.network;

import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

import org.jetbrains.annotations.Nullable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import snownee.kiwi.network.KiwiPacket;
import snownee.kiwi.network.PacketHandler;
import snownee.loquat.client.LoquatClient;

@KiwiPacket(value = "outline_mode", dir = KiwiPacket.Direction.PLAY_TO_CLIENT)
public class SOutlineModePacket extends PacketHandler {
	public static SOutlineModePacket I;

	public static void sync(ServerPlayer player, boolean enabled) {
		I.send(player, buf -> buf.writeBoolean(enabled));
	}

	@Override
	@Nullable
	public CompletableFuture<FriendlyByteBuf> receive(
			Function<Runnable, CompletableFuture<FriendlyByteBuf>> executor,
			FriendlyByteBuf buf,
			@Nullable ServerPlayer sender) {
		boolean enabled = buf.readBoolean();
		return executor.apply(() -> LoquatClient.get().setOutlineMode(enabled));
	}
}
