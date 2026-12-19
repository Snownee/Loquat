package snownee.loquat.network;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

import org.jetbrains.annotations.Nullable;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import snownee.kiwi.network.KiwiPacket;
import snownee.kiwi.network.PacketHandler;
import snownee.loquat.client.ClientHooks;
import snownee.loquat.client.LoquatClient;
import snownee.loquat.core.AreaManager;
import snownee.loquat.core.area.Area;

@KiwiPacket(value = "outline_echo", dir = KiwiPacket.Direction.PLAY_TO_CLIENT)
public class SOutlineEchoPacket extends PacketHandler {
	public static final float DEFAULT_DURATION = 1F;
	public static SOutlineEchoPacket I;

	public static void play(ServerLevel level, Collection<? extends Area> areas, float duration) {
		play(level.players(), areas, duration);
	}

	public static void play(Collection<? extends ServerPlayer> players, Collection<? extends Area> areas, float duration) {
		if (players.isEmpty() || areas.isEmpty()) {
			return;
		}
		CompoundTag tag = new CompoundTag();
		tag.put("0", AreaManager.saveAreas(List.copyOf(areas)));
		for (ServerPlayer player : players) {
			I.send(player, buf -> {
				buf.writeNbt(tag);
				buf.writeFloat(duration);
			});
		}
	}

	@Override
	@Nullable
	public CompletableFuture<FriendlyByteBuf> receive(
			Function<Runnable, CompletableFuture<FriendlyByteBuf>> executor,
			FriendlyByteBuf buf,
			@Nullable ServerPlayer sender) {
		if (ClientHooks.getLevel() == null) {
			return null;
		}
		CompoundTag tag = Objects.requireNonNull(buf.readNbt());
		float duration = buf.readFloat();
		List<Area> areas = AreaManager.loadAreas(tag.getList("0", Tag.TAG_COMPOUND));
		return executor.apply(() -> LoquatClient.get().playOutlineEcho(areas, duration));
	}
}
