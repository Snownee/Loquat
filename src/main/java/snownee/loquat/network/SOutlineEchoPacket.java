package snownee.loquat.network;

import java.util.Collection;
import java.util.List;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import snownee.kiwi.network.KPacketSender;
import snownee.kiwi.network.KiwiPacket;
import snownee.kiwi.network.PayloadContext;
import snownee.kiwi.network.PlayPacketHandler;
import snownee.loquat.Loquat;
import snownee.loquat.client.ClientHooks;
import snownee.loquat.client.LoquatClient;
import snownee.loquat.core.area.Area;

@KiwiPacket
public record SOutlineEchoPacket(List<Area> areas, float duration) implements CustomPacketPayload {
	public static final Type<SOutlineEchoPacket> TYPE = new Type<>(Loquat.id("outline_echo"));
	public static final float DEFAULT_DURATION = 1F;

	@Override
	public Type<SOutlineEchoPacket> type() {
		return TYPE;
	}

	public static void play(ServerLevel level, Collection<? extends Area> areas, float duration) {
		play(level.players(), areas, duration);
	}

	public static void play(Collection<? extends ServerPlayer> players, Collection<? extends Area> areas, float duration) {
		if (players.isEmpty() || areas.isEmpty()) {
			return;
		}
		SOutlineEchoPacket packet = new SOutlineEchoPacket(List.copyOf(areas), duration);
		for (ServerPlayer player : players) {
			KPacketSender.send(packet, player);
		}
	}

	public static class Handler implements PlayPacketHandler<SOutlineEchoPacket> {
		public static final StreamCodec<RegistryFriendlyByteBuf, SOutlineEchoPacket> STREAM_CODEC = StreamCodec.composite(
				Area.STREAM_CODEC.apply(ByteBufCodecs.list()),
				SOutlineEchoPacket::areas,
				ByteBufCodecs.FLOAT,
				SOutlineEchoPacket::duration,
				SOutlineEchoPacket::new);

		@Override
		public StreamCodec<RegistryFriendlyByteBuf, SOutlineEchoPacket> streamCodec() {
			return STREAM_CODEC;
		}

		@Override
		public void handle(SOutlineEchoPacket packet, PayloadContext context) {
			if (ClientHooks.getLevel() == null) {
				return;
			}
			context.execute(() -> LoquatClient.get().playOutlineEcho(packet.areas(), packet.duration()));
		}
	}
}
