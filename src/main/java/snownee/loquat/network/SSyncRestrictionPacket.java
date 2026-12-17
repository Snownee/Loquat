package snownee.loquat.network;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import snownee.kiwi.network.KPacketSender;
import snownee.kiwi.network.KiwiPacket;
import snownee.kiwi.network.PayloadContext;
import snownee.kiwi.network.PlayPacketHandler;
import snownee.loquat.Loquat;
import snownee.loquat.client.ClientHooks;
import snownee.loquat.client.LoquatClient;
import snownee.loquat.core.RestrictInstance;
import snownee.loquat.core.area.Area;

@KiwiPacket
public record SSyncRestrictionPacket(List<Rule> rules) implements CustomPacketPayload {
	public static final Type<SSyncRestrictionPacket> TYPE = new Type<>(Loquat.id("sync_restriction"));

	@Override
	public Type<SSyncRestrictionPacket> type() {
		return TYPE;
	}

	public static void sync(ServerPlayer player) {
		var manager = RestrictInstance.of(player);
		List<Rule> rules = new ArrayList<>();
		manager.forEachRules((area, flags) -> rules.add(new Rule(area, flags)));
		KPacketSender.send(new SSyncRestrictionPacket(rules), player);
	}

	public record Rule(Area area, int flags) {
		public static final StreamCodec<RegistryFriendlyByteBuf, Rule> STREAM_CODEC = StreamCodec.composite(
				Area.STREAM_CODEC,
				Rule::area,
				ByteBufCodecs.VAR_INT,
				Rule::flags,
				Rule::new);
	}

	public static class Handler implements PlayPacketHandler<SSyncRestrictionPacket> {
		public static final StreamCodec<RegistryFriendlyByteBuf, SSyncRestrictionPacket> STREAM_CODEC = StreamCodec.composite(
				Rule.STREAM_CODEC.apply(ByteBufCodecs.list()),
				SSyncRestrictionPacket::rules,
				SSyncRestrictionPacket::new);

		@Override
		public StreamCodec<RegistryFriendlyByteBuf, SSyncRestrictionPacket> streamCodec() {
			return STREAM_CODEC;
		}

		@Override
		public void handle(SSyncRestrictionPacket packet, PayloadContext context) {
			Player player = ClientHooks.getPlayer();
			if (player == null) {
				return;
			}
			context.execute(() -> {
				var manager = LoquatClient.get().restrictionOf(player);
				manager.resetForClient();
				Object2IntMap<Area> rules = Objects.requireNonNull(manager.getRules());
				for (Rule rule : packet.rules()) {
					rules.put(rule.area(), rule.flags());
				}
			});
		}
	}
}
