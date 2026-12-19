package snownee.loquat.core.area;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import org.jetbrains.annotations.Nullable;

import com.google.common.base.Preconditions;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import io.netty.buffer.ByteBuf;
import it.unimi.dsi.fastutil.longs.LongCollection;
import lombok.Getter;
import lombok.Setter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import snownee.loquat.LoquatRegistries;

public abstract class Area {
	public static final Codec<Area.Type<?>> TYPE_CODEC = Codec.lazyInitialized(() -> LoquatRegistries.AREA.byNameCodec());
	private static final MapCodec<Area> TYPE_MAP_CODEC = TYPE_CODEC.dispatchMap("Type", Area::getType, Area.Type::codec);
	public static final MapCodec<Area> MAP_CODEC = Codec.mapPair(Metadata.MAP_CODEC, TYPE_MAP_CODEC).xmap(
			pair -> attachMetadata(pair.getFirst(), pair.getSecond()),
			area -> Pair.of(metadataOf(area), area));
	public static final Codec<Area> CODEC = MAP_CODEC.codec();

	private static final StreamCodec<ByteBuf, Area.Type<?>> TYPE_STREAM_CODEC = ResourceLocation.STREAM_CODEC.map(
			id -> {
				Area.Type<?> type = LoquatRegistries.AREA.get(id);
				if (type == null) {
					throw new IllegalArgumentException("Unknown area type: " + id);
				}
				return type;
			},
			type -> Objects.requireNonNull(LoquatRegistries.AREA.getKey(type)));
	private static final StreamCodec<ByteBuf, Optional<UUID>> UUID_STREAM_CODEC = ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC);
	private static final StreamCodec<ByteBuf, Optional<Integer>> OUTLINE_COLOR_STREAM_CODEC = ByteBufCodecs.optional(ByteBufCodecs.INT);
	private static final StreamCodec<ByteBuf, List<String>> TAGS_STREAM_CODEC = ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list());
	private static final StreamCodec<ByteBuf, Optional<CompoundTag>> DATA_STREAM_CODEC = ByteBufCodecs.OPTIONAL_COMPOUND_TAG;
	private static final StreamCodec<ByteBuf, Map<String, Zone>> ZONES_STREAM_CODEC = new StreamCodec<>() {
		@Override
		public Map<String, Zone> decode(ByteBuf buf) {
			int size = ByteBufCodecs.VAR_INT.decode(buf);
			Map<String, Zone> zones = new HashMap<>(size);
			for (int i = 0; i < size; i++) {
				String name = ByteBufCodecs.STRING_UTF8.decode(buf);
				zones.put(name, Zone.STREAM_CODEC.decode(buf));
			}
			return zones;
		}

		@Override
		public void encode(ByteBuf buf, Map<String, Zone> zones) {
			ByteBufCodecs.VAR_INT.encode(buf, zones.size());
			zones.forEach((name, zone) -> {
				ByteBufCodecs.STRING_UTF8.encode(buf, name);
				Zone.STREAM_CODEC.encode(buf, zone);
			});
		}
	};
	private static final StreamCodec<ByteBuf, AreaCommandConfig> COMMANDS_STREAM_CODEC = AreaCommandConfig.STREAM_CODEC;
	public static final StreamCodec<RegistryFriendlyByteBuf, Area> STREAM_CODEC = new StreamCodec<>() {
		@Override
		public Area decode(RegistryFriendlyByteBuf buf) {
			Area.Type<?> type = TYPE_STREAM_CODEC.decode(buf);
			Area area = decodeTyped(type, buf);
			UUID_STREAM_CODEC.decode(buf).ifPresent(area::setUuid);
			OUTLINE_COLOR_STREAM_CODEC.decode(buf).ifPresent(area::setOutlineColor);
			area.getTags().addAll(TAGS_STREAM_CODEC.decode(buf));
			area.getZones().putAll(ZONES_STREAM_CODEC.decode(buf));
			DATA_STREAM_CODEC.decode(buf).ifPresent(area::setAttachedData);
			AreaCommandConfig commands = COMMANDS_STREAM_CODEC.decode(buf);
			area.getCommandGroups().addAll(commands.groups());
			return area;
		}

		@Override
		public void encode(RegistryFriendlyByteBuf buf, Area area) {
			TYPE_STREAM_CODEC.encode(buf, area.getType());
			encodeTyped(area, buf);
			UUID_STREAM_CODEC.encode(buf, Optional.ofNullable(area.getUuidOrNull()));
			OUTLINE_COLOR_STREAM_CODEC.encode(buf, Optional.ofNullable(area.getOutlineColor()));
			TAGS_STREAM_CODEC.encode(buf, List.copyOf(area.getTags()));
			ZONES_STREAM_CODEC.encode(buf, area.getZones());
			DATA_STREAM_CODEC.encode(buf, Optional.ofNullable(area.getAttachedData()).filter($ -> !$.isEmpty()));
			COMMANDS_STREAM_CODEC.encode(buf, new AreaCommandConfig(area.getCommandGroups()));
		}
	};

	@Getter
	private final Set<String> tags = new LinkedHashSet<>(4);
	@Getter
	private final Map<String, Zone> zones = new HashMap<>(2);
	@Setter
	@Nullable
	private UUID uuid;
	@Getter
	@Setter
	@Nullable
	private CompoundTag attachedData;
	@Getter
	@Setter
	@Nullable
	private Integer outlineColor;
	@Getter
	private final List<AreaCommandGroup> commandGroups = new ArrayList<>(2);

	public UUID getUuid() {
		return Objects.requireNonNull(uuid, "Area UUID cannot be null");
	}

	@Nullable
	public UUID getUuidOrNull() {
		return uuid;
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	private static void encodeTyped(Area area, RegistryFriendlyByteBuf buf) {
		((StreamCodec) area.getType().streamCodec()).encode(buf, area);
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	private static Area decodeTyped(Area.Type<?> type, RegistryFriendlyByteBuf buf) {
		return (Area) ((StreamCodec) type.streamCodec()).decode(buf);
	}

	private static Area attachMetadata(Metadata metadata, Area area) {
		metadata.uuid().ifPresent(area::setUuid);
		metadata.outlineColor().ifPresent(area::setOutlineColor);
		metadata.tags().ifPresent(tags -> area.getTags().addAll(tags));
		metadata.zones().ifPresent(zones -> area.getZones().putAll(zones));
		metadata.data().ifPresent(area::setAttachedData);
		metadata.commands().ifPresent(commands -> {
			area.getCommandGroups().addAll(commands.groups());
		});
		return area;
	}

	private static Metadata metadataOf(Area area) {
		return new Metadata(
				Optional.ofNullable(area.getUuidOrNull()),
				Optional.ofNullable(area.getOutlineColor()),
				area.getTags().isEmpty() ? Optional.empty() : Optional.of(List.copyOf(area.getTags())),
				area.getZones().isEmpty() ? Optional.empty() : Optional.of(Map.copyOf(area.getZones())),
				area.getAttachedData() == null || area.getAttachedData().isEmpty() ? Optional.empty() : Optional.of(area.getAttachedData()),
				area.getCommandGroups().isEmpty() ?
						Optional.empty() :
						Optional.of(area.getCommandConfig()));
	}

	private record Metadata(
			Optional<UUID> uuid,
			Optional<Integer> outlineColor,
			Optional<List<String>> tags,
			Optional<Map<String, Zone>> zones,
			Optional<CompoundTag> data,
			Optional<AreaCommandConfig> commands) {
		private static final MapCodec<Metadata> MAP_CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
				UUIDUtil.CODEC.optionalFieldOf("UUID").forGetter(Metadata::uuid),
				Codec.INT.optionalFieldOf("OutlineColor").forGetter(Metadata::outlineColor),
				Codec.STRING.listOf().optionalFieldOf("Tags").forGetter(Metadata::tags),
				Codec.unboundedMap(Codec.STRING, Zone.CODEC).optionalFieldOf("Zones").forGetter(Metadata::zones),
				CompoundTag.CODEC.optionalFieldOf("Data").forGetter(Metadata::data),
				AreaCommandConfig.CODEC.optionalFieldOf("Commands").forGetter(Metadata::commands)
		).apply(instance, Metadata::new));
	}

	public abstract boolean contains(int x, int y, int z);

	public abstract boolean contains(double x, double y, double z);

	public final boolean contains(Vec3 pos) {
		return contains(pos.x, pos.y, pos.z);
	}

	public final boolean contains(Vec3i pos) {
		return contains(pos.getX(), pos.getY(), pos.getZ());
	}

	public abstract boolean intersects(AABB aabb);

	public abstract boolean inside(AABB aabb);

	public abstract boolean contains(AABB aabb);

	public abstract Vec3 getCenter();

	public abstract Vec3 getOrigin();

	public abstract Stream<BlockPos> allBlockPosIn();

	public abstract Type<?> getType();

	public void getRandomPos(RandomSource random, String zoneId, BlockPos.MutableBlockPos pos) {
		Zone zone = zones.get(zoneId);
		Preconditions.checkNotNull(zone, "Zone %s not found", zoneId);
		double sum = zone.aabbs().stream().mapToDouble(AABB::getSize).sum();
		double r = random.nextDouble() * sum;
		for (AABB aabb : zone.aabbs()) {
			if (r < aabb.getSize()) {
				double x = aabb.minX + random.nextDouble() * (aabb.maxX - aabb.minX);
				double y = aabb.minY + random.nextDouble() * (aabb.maxY - aabb.minY);
				double z = aabb.minZ + random.nextDouble() * (aabb.maxZ - aabb.minZ);
				pos.set(x, y, z);
				return;
			}
			r -= aabb.getSize();
		}
		throw new IllegalStateException();
	}

	public abstract Area transform(StructurePlaceSettings settings, BlockPos offset);

	public abstract Object getBounds();

	public abstract LongCollection getChunksIn();

	public abstract AABB getRoughAABB();

	public abstract double distanceToSqr(Vec3 vec);

	/**
	 * Intersects the segment from {@code from} to {@code to} with this area and returns the closest hit point.
	 */
	public abstract Optional<Vec3> clip(Vec3 from, Vec3 to);

	public Optional<BlockPos.MutableBlockPos> findSpawnPos(ServerLevel world, String zoneId, Entity entity) {
		int attempts = 10;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		List<LivingEntity> nearbyEntities = world.getEntitiesOfClass(LivingEntity.class, getRoughAABB(), EntitySelector.NO_SPECTATORS);
		int bestAttemptX = 0;
		int bestAttemptY = 0;
		int bestAttemptZ = 0;
		double bestAttemptScore = Double.NEGATIVE_INFINITY;
		for (int i = 0; i < attempts; i++) {
			getRandomPos(world.random, zoneId, pos);
			if (SpawnPlacements.isSpawnPositionOk(entity.getType(), world, pos)) {
				entity.moveTo(pos, entity.getYRot(), entity.getXRot());
				//				AABBArea aabbArea = new AABBArea(entity.getBoundingBox());
				//				aabbArea.setUuid(UUID.randomUUID());
				//				if (LoquatConfig.debug) {
				//					for (ServerPlayer player : world.players()) {
				//						SOutlinesPacket.outlines(player, world.getGameTime() + 40, true, List.of(aabbArea));
				//					}
				//				}
				if (world.noCollision(entity)) {
					double score = 0;
					for (LivingEntity nearbyEntity : nearbyEntities) {
						double distance = entity.distanceToSqr(nearbyEntity);
						if (nearbyEntity instanceof Player) {
							if (distance < 100) {
								score -= 100 - distance;
							}
						} else {
							if (distance < 9) {
								score -= 9 - distance;
							}
						}
					}
					if (score > bestAttemptScore) {
						bestAttemptScore = score;
						bestAttemptX = pos.getX();
						bestAttemptY = pos.getY();
						bestAttemptZ = pos.getZ();
						if (score == 0) {
							break;
						}
					}
				}
			}
		}
		if (bestAttemptScore == Double.NEGATIVE_INFINITY) {
			return Optional.empty();
		}
		return Optional.of(pos.set(bestAttemptX, bestAttemptY, bestAttemptZ));
	}

	public CompoundTag getOrCreateAttachedData() {
		if (attachedData == null) {
			attachedData = new CompoundTag();
		}
		return attachedData;
	}

	public AreaCommandConfig getCommandConfig() {
		return new AreaCommandConfig(commandGroups);
	}

	public abstract Optional<VoxelShape> getVoxelShape();

	public static abstract class Type<T extends Area> {
		public abstract MapCodec<T> codec();

		public abstract MapCodec<Meta> metaCodec();

		public abstract StreamCodec<RegistryFriendlyByteBuf, T> streamCodec();

		public record Meta(Object bounds, LongCollection chunksIn, AABB roughAABB) {
		}
	}
}
