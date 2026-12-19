package snownee.loquat.network;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

import org.jetbrains.annotations.Nullable;

import io.netty.handler.codec.DecoderException;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import snownee.kiwi.network.KiwiPacket;
import snownee.kiwi.network.PacketHandler;
import snownee.loquat.client.ClientHooks;
import snownee.loquat.client.LoquatClient;
import snownee.loquat.core.AreaManager;
import snownee.loquat.core.RestrictInstance;
import snownee.loquat.core.area.Area;

@KiwiPacket(value = "sync_restriction", dir = KiwiPacket.Direction.PLAY_TO_CLIENT)
public class SSyncRestrictionPacket extends PacketHandler {
	public static SSyncRestrictionPacket I;

	public static void sync(ServerPlayer player) {
		I.send(player, buf -> {
			var manager = RestrictInstance.of(player);
			List<Area> areas = new ArrayList<>();
			IntList flags = new IntArrayList();
			manager.forEachRules((area, flag) -> {
				areas.add(area);
				flags.add(flag.intValue());
			});
			CompoundTag tag = new CompoundTag();
			tag.put("0", AreaManager.saveAreas(areas));
			tag.putIntArray("Flags", flags.toIntArray());
			buf.writeNbt(tag);
		});
	}

	@Override
	@Nullable
	public CompletableFuture<FriendlyByteBuf> receive(
			Function<Runnable, CompletableFuture<FriendlyByteBuf>> executor,
			FriendlyByteBuf buf,
			@Nullable ServerPlayer sender) {
		Player player = ClientHooks.getPlayer();
		if (player == null) {
			return null;
		}
		CompoundTag tag = Objects.requireNonNull(buf.readNbt());
		int[] flags = tag.getIntArray("Flags");
		List<Area> areas = AreaManager.loadAreas(tag.getList("0", Tag.TAG_COMPOUND));
		if (areas.size() != flags.length) {
			throw new DecoderException("Restriction rule count mismatch: " + areas.size() + " areas, " + flags.length + " flags");
		}
		return executor.apply(() -> {
			var manager = LoquatClient.get().restrictionOf(player);
			manager.resetForClient();
			Object2IntMap<Area> rules = Objects.requireNonNull(manager.getRules());
			for (int i = 0; i < areas.size(); i++) {
				rules.put(areas.get(i), flags[i]);
			}
		});
	}
}
