package snownee.loquat.network;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

import org.jetbrains.annotations.Nullable;

import com.google.common.collect.Lists;
import com.google.common.math.LongMath;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import snownee.kiwi.network.KiwiPacket;
import snownee.kiwi.network.PacketHandler;
import snownee.loquat.core.AreaManager;
import snownee.loquat.core.area.Area;

@KiwiPacket(value = "request_outlines", dir = KiwiPacket.Direction.PLAY_TO_SERVER)
public class CRequestOutlinesPacket extends PacketHandler {
	public static CRequestOutlinesPacket I;

	@Override
	@Nullable
	public CompletableFuture<FriendlyByteBuf> receive(
			Function<Runnable, CompletableFuture<FriendlyByteBuf>> executor,
			FriendlyByteBuf buf,
			@Nullable ServerPlayer sender) {
		if (!Objects.requireNonNull(sender).hasPermissions(2)) {
			return null;
		}
		long delta = buf.readVarLong();
		boolean all = buf.readBoolean();
		List<UUID> requested = null;
		if (!all) {
			int size = buf.readVarInt();
			if (size < 0 || size > buf.readableBytes() / 16) {
				return null;
			}
			requested = Lists.newArrayListWithCapacity(size);
			for (int i = 0; i < size; i++) {
				requested.add(buf.readUUID());
			}
		}
		List<UUID> uuids = requested;
		return executor.apply(() -> {
			ServerLevel level = sender.serverLevel();
			long expire = LongMath.saturatedAdd(delta, level.getGameTime());
			AreaManager manager = AreaManager.of(level);
			List<Area> areas;
			if (all) {
				areas = manager.areas();
			} else {
				areas = Lists.newArrayListWithCapacity(uuids.size());
				for (UUID uuid : uuids) {
					Area area = manager.get(uuid);
					if (area != null) {
						areas.add(area);
					}
				}
			}
			if (!areas.isEmpty()) {
				SOutlinesPacket.outlines(sender, expire, false, true, areas);
			}
		});
	}

	public static void requestAll(long time) {
		I.sendToServer(buf -> {
			buf.writeVarLong(time);
			buf.writeBoolean(true);
		});
	}

	public static void request(long time, Collection<UUID> uuids) {
		I.sendToServer(buf -> {
			buf.writeVarLong(time);
			buf.writeBoolean(false);
			buf.writeVarInt(uuids.size());
			for (UUID uuid : uuids) {
				buf.writeUUID(uuid);
			}
		});
	}
}
