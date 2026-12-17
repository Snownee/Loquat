package snownee.loquat.spawner;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;

import com.google.common.base.Preconditions;
import com.google.common.collect.Maps;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import it.unimi.dsi.fastutil.objects.Object2DoubleArrayMap;
import it.unimi.dsi.fastutil.objects.Object2DoubleMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import snownee.loquat.core.area.Area;

public record MobEntry(EntityType<? extends Entity> type, CompoundTag nbt, boolean randomize, @Nullable Object2DoubleMap<String> attrs) {

	// Registry entries are never null; the vanilla registry type only uses an unbounded wildcard.
	@SuppressWarnings("NullableProblems")
	private static final Codec<EntityType<? extends Entity>> ENTITY_TYPE_CODEC =
			BuiltInRegistries.ENTITY_TYPE.byNameCodec();
	private static final Codec<MobEntry> OBJECT_CODEC = RecordCodecBuilder.create(instance -> instance.group(
			ENTITY_TYPE_CODEC.fieldOf("type").forGetter(MobEntry::type),
			CompoundTag.CODEC.optionalFieldOf("nbt", new CompoundTag()).forGetter(MobEntry::nbt),
			Codec.BOOL.optionalFieldOf("randomize", true).forGetter(MobEntry::randomize),
			Codec.unboundedMap(Codec.STRING, Codec.DOUBLE)
					.optionalFieldOf("attrs", Map.of())
					.forGetter($ -> $.attrs() == null ? Map.of() : toMap($.attrs()))
	).apply(instance, MobEntry::create));

	// The spawner format also allows writing a mob as just its entity type id, e.g. "minecraft:zombie".
	public static final Codec<MobEntry> CODEC = Codec.withAlternative(
			OBJECT_CODEC,
			ENTITY_TYPE_CODEC.xmap(
					type -> new MobEntry(type, idTag(type), true, null),
					MobEntry::type));

	private static CompoundTag idTag(EntityType<? extends Entity> type) {
		CompoundTag tag = new CompoundTag();
		tag.putString("id", EntityType.getKey(type).toString());
		return tag;
	}

	public static final Map<String, Holder<Attribute>> SIMPLE_ATTRIBUTES = Maps.newHashMap();

	static {
		SIMPLE_ATTRIBUTES.put("hp", Attributes.MAX_HEALTH);
		SIMPLE_ATTRIBUTES.put("movement_speed", Attributes.MOVEMENT_SPEED);
		SIMPLE_ATTRIBUTES.put("damage", Attributes.ATTACK_DAMAGE);
		SIMPLE_ATTRIBUTES.put("attack_speed", Attributes.ATTACK_SPEED);
		SIMPLE_ATTRIBUTES.put("armor", Attributes.ARMOR);
		SIMPLE_ATTRIBUTES.put("armor_toughness", Attributes.ARMOR_TOUGHNESS);
		SIMPLE_ATTRIBUTES.put("knockback_resistance", Attributes.KNOCKBACK_RESISTANCE);
		SIMPLE_ATTRIBUTES.put("knockback", Attributes.ATTACK_KNOCKBACK);
	}

	private static MobEntry create(EntityType<? extends Entity> type, CompoundTag nbt, boolean randomize, Map<String, Double> attrs) {
		nbt.putString("id", EntityType.getKey(type).toString());
		// the id is required for EntityType.loadEntityRecursive, regardless of what the data file contained
		Object2DoubleMap<String> attributes = null;
		if (!attrs.isEmpty()) {
			attributes = new Object2DoubleArrayMap<>();
			for (var entry : attrs.entrySet()) {
				Holder<Attribute> attr = SIMPLE_ATTRIBUTES.computeIfAbsent(
						entry.getKey(),
						s -> BuiltInRegistries.ATTRIBUTE.get(Identifier.parse(s)).orElse(null));
				Preconditions.checkNotNull(attr, "Invalid attribute: " + entry.getKey());
				attributes.put(entry.getKey(), entry.getValue());
			}
		}
		return new MobEntry(type, nbt, randomize, attributes);
	}

	private static Map<String, Double> toMap(Object2DoubleMap<String> attrs) {
		Map<String, Double> map = Maps.newHashMap();
		attrs.forEach(map::put);
		return map;
	}

	@Nullable
	public Entity createMob(ServerLevel world, Area area, String zoneId, Consumer<Entity> consumer) {
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		area.getRandomPos(world.getRandom(), zoneId, pos);
		Entity entity = EntityType.loadEntityRecursive(nbt.copy(), world, EntitySpawnReason.MOB_SUMMONED, e -> {
			e.snapTo(pos, e.getYRot(), e.getXRot());
			if (randomize && e instanceof Mob mob) {
				mob.finalizeSpawn(world, world.getCurrentDifficultyAt(pos), EntitySpawnReason.TRIGGERED, null);
			}
			return e;
		});
		if (entity == null) {
			return null;
		}
		Preconditions.checkState(entity instanceof LivingEntity, "Entity %s is not a LivingEntity", entity);
		Optional<BlockPos.MutableBlockPos> result = area.findSpawnPos(world, zoneId, entity);
		if (result.isEmpty()) {
			return null;
		}
		pos.set(result.get());
		if (attrs != null) {
			for (Object2DoubleMap.Entry<String> entry : attrs.object2DoubleEntrySet()) {
				Holder<Attribute> attr = SIMPLE_ATTRIBUTES.get(entry.getKey());
				Preconditions.checkNotNull(attr, "Invalid attribute: " + entry.getKey());
				Objects.requireNonNull(((LivingEntity) entity).getAttribute(attr)).setBaseValue(entry.getDoubleValue());
				if ("hp".equals(entry.getKey())) {
					((LivingEntity) entity).setHealth((float) entry.getDoubleValue());
				}
			}
		}
		entity.snapTo(pos, entity.getYRot(), entity.getXRot());
		consumer.accept(entity);
		entity.getIndirectPassengers().forEach(e -> {
			e.snapTo(pos, e.getYRot(), e.getXRot());
			consumer.accept(e);
		});
		world.addFreshEntityWithPassengers(entity);
		return entity;
	}
}
