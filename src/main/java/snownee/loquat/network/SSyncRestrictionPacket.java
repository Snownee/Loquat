package snownee.loquat.network;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import snownee.kiwi.network.KiwiPacket;
import snownee.kiwi.network.PayloadContext;
import snownee.kiwi.network.PlayPacketHandler;
import snownee.loquat.Loquat;
import snownee.loquat.LoquatRegistries;
import snownee.loquat.client.ClientHooks;
import snownee.loquat.client.LoquatClient;
import snownee.loquat.core.AreaManager;
import snownee.loquat.core.RestrictInstance;
import snownee.loquat.core.area.Area;

@KiwiPacket
public record SSyncRestrictionPacket(CompoundTag data) implements CustomPacketPayload {
	public static final Type<SSyncRestrictionPacket> TYPE = new Type<>(Loquat.id("sync_restriction"));

	@Override
	public Type<SSyncRestrictionPacket> type() {
		return TYPE;
	}

	public static void sync(ServerPlayer player) {
		var manager = RestrictInstance.of(player);
		ListTag listTag = new ListTag();
		manager.forEachRules((area, flags) -> {
			CompoundTag areaTag = new CompoundTag();
			areaTag.putString("Type", LoquatRegistries.AREA.getKey(area.getType()).toString());
			((Area.Type) area.getType()).serialize(areaTag, area);
			areaTag.putInt("Flags", flags);
			listTag.add(areaTag);
		});
		var tag = new CompoundTag();
		tag.put("0", listTag);
		ServerPlayNetworking.send(player, new SSyncRestrictionPacket(tag));
	}

	public static class Handler implements PlayPacketHandler<SSyncRestrictionPacket> {
		public static final StreamCodec<RegistryFriendlyByteBuf, SSyncRestrictionPacket> STREAM_CODEC = StreamCodec.composite(
				ByteBufCodecs.COMPOUND_TAG,
				SSyncRestrictionPacket::data,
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
			CompoundTag tag = packet.data();
			context.execute(() -> {
				var manager = LoquatClient.get().restrictionOf(player);
				manager.resetForClient();
				Object2IntMap<Area> rules = manager.getRules();
				AreaManager.loadAreas(tag.getList("0", Tag.TAG_COMPOUND), (area, areaTag) -> {
					rules.put(area, areaTag.getInt("Flags"));
				});
			});
		}
	}
}
