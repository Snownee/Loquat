package snownee.loquat.network;

import java.util.Collection;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import snownee.kiwi.network.KiwiPacket;
import snownee.kiwi.network.PayloadContext;
import snownee.kiwi.network.PlayPacketHandler;
import snownee.loquat.Loquat;
import snownee.loquat.client.ClientHooks;
import snownee.loquat.client.LoquatClient;
import snownee.loquat.core.AreaManager;
import snownee.loquat.core.area.Area;

@KiwiPacket
public record SOutlinesPacket(long expire, boolean clear, boolean highlight, CompoundTag areas) implements CustomPacketPayload {
	public static final Type<SOutlinesPacket> TYPE = new Type<>(Loquat.id("outlines"));

	@Override
	public Type<SOutlinesPacket> type() {
		return TYPE;
	}

	// expire == Long.MIN_VALUE means clear
	public static void outlines(ServerPlayer player, long expire, boolean clear, boolean highlight, Collection<Area> areas) {
		CompoundTag tag = new CompoundTag();
		tag.put("0", AreaManager.saveAreas(areas));
		ServerPlayNetworking.send(player, new SOutlinesPacket(expire, clear, highlight, tag));
	}

	public static class Handler implements PlayPacketHandler<SOutlinesPacket> {
		public static final StreamCodec<RegistryFriendlyByteBuf, SOutlinesPacket> STREAM_CODEC = StreamCodec.composite(
				ByteBufCodecs.VAR_LONG,
				SOutlinesPacket::expire,
				ByteBufCodecs.BOOL,
				SOutlinesPacket::clear,
				ByteBufCodecs.BOOL,
				SOutlinesPacket::highlight,
				ByteBufCodecs.COMPOUND_TAG,
				SOutlinesPacket::areas,
				SOutlinesPacket::new);

		@Override
		public StreamCodec<RegistryFriendlyByteBuf, SOutlinesPacket> streamCodec() {
			return STREAM_CODEC;
		}

		@Override
		public void handle(SOutlinesPacket packet, PayloadContext context) {
			Level level = ClientHooks.getLevel();
			if (level == null) {
				return;
			}
			context.execute(() -> {
				long expire = packet.expire();
				if (expire == Long.MIN_VALUE) {
					expire = level.getGameTime() + 10;
				}
				LoquatClient client = LoquatClient.get();
				if (packet.clear()) {
					client.clearDebugAreas();
				}
				var outlines = packet.highlight() ? client.highlightOutlines : client.normalOutlines;
				for (Area area : AreaManager.loadAreas(packet.areas().getList("0", Tag.TAG_COMPOUND))) {
					var debugData = new LoquatClient.RenderDebugData(
							area,
							packet.highlight() ? LoquatClient.DebugAreaType.HIGHLIGHT : LoquatClient.DebugAreaType.NORMAL,
							expire);
					outlines.put(area.getUuid(), debugData);
				}
			});
		}
	}
}
