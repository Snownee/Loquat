package snownee.loquat.network;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import com.google.common.collect.Lists;
import com.google.common.math.LongMath;

import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import snownee.kiwi.network.KPacketSender;
import snownee.kiwi.network.KiwiPacket;
import snownee.kiwi.network.PayloadContext;
import snownee.kiwi.network.PlayPacketHandler;
import snownee.loquat.Loquat;
import snownee.loquat.core.AreaManager;
import snownee.loquat.core.area.Area;

@KiwiPacket
public record CRequestOutlinesPacket(long time, boolean all, List<UUID> uuids) implements CustomPacketPayload {
	public static final Type<CRequestOutlinesPacket> TYPE = new Type<>(Loquat.id("request_outlines"));

	@Override
	public Type<CRequestOutlinesPacket> type() {
		return TYPE;
	}

	public static void requestAll(long time) {
		KPacketSender.sendToServer(new CRequestOutlinesPacket(time, true, List.of()));
	}

	public static void request(long time, Collection<UUID> uuids) {
		KPacketSender.sendToServer(new CRequestOutlinesPacket(time, false, Lists.newArrayList(uuids)));
	}

	public static class Handler implements PlayPacketHandler<CRequestOutlinesPacket> {
		public static final StreamCodec<RegistryFriendlyByteBuf, CRequestOutlinesPacket> STREAM_CODEC = StreamCodec.composite(
				ByteBufCodecs.VAR_LONG,
				CRequestOutlinesPacket::time,
				ByteBufCodecs.BOOL,
				CRequestOutlinesPacket::all,
				UUIDUtil.STREAM_CODEC.apply(ByteBufCodecs.list()),
				CRequestOutlinesPacket::uuids,
				CRequestOutlinesPacket::new);

		@Override
		public StreamCodec<RegistryFriendlyByteBuf, CRequestOutlinesPacket> streamCodec() {
			return STREAM_CODEC;
		}

		@Override
		public void handle(CRequestOutlinesPacket packet, PayloadContext context) {
			ServerPlayer sender = context.serverPlayer();
			if (!sender.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
				return;
			}
			context.execute(() -> {
				ServerLevel level = sender.level();
				long expire = LongMath.saturatedAdd(packet.time(), level.getGameTime());
				AreaManager manager = AreaManager.of(level);
				List<Area> areas;
				if (packet.all()) {
					areas = manager.areas();
				} else {
					areas = Lists.newArrayListWithCapacity(packet.uuids().size());
					for (UUID uuid : packet.uuids()) {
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
	}
}
