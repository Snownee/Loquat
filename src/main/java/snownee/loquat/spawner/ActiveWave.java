package snownee.loquat.spawner;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import org.apache.commons.lang3.mutable.MutableObject;
import org.jetbrains.annotations.Nullable;

import com.google.common.collect.Sets;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import lombok.Getter;
import net.minecraft.util.Util;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import snownee.loquat.Loquat;
import snownee.loquat.duck.LoquatMob;
import snownee.loquat.util.CommonProxy;
import snownee.lychee.context.ActionContext;
import snownee.lychee.util.context.LycheeContext;
import snownee.lychee.util.context.LycheeContextKey;
import snownee.lychee.util.recipe.ILycheeRecipe;
import snownee.lychee.util.recipe.LycheeRecipeCommonProperties;

public class ActiveWave implements ILycheeRecipe<LycheeContext> {

	private static final RecipeType<ActiveWave> TYPE = new RecipeType<>() {
	};

	private final SpawnMobAreaEvent event;
	private final int waveIndex;
	@Getter
	private final Spawner.Wave wave;
	@Getter
	private final LycheeContext context;
	private final LycheeRecipeCommonProperties commonProperties;

	private final ObjectArrayList<SpawnMobAction> pendingMobs = ObjectArrayList.of();
	private final Set<UUID> mobs = Sets.newHashSet();
	private final Set<UUID> successiveSpawnableMobs = Sets.newHashSet();
	private final Difficulty.DifficultyLevel difficulty;
	private boolean pendingMobsNeedShuffle;
	private int spawnCooldown;
	// one pass happens per spawnCooldown (20 ticks), so this is roughly 15 seconds
	private static final int MAX_STALLED_SPAWN_PASSES = 15;
	private int stalledSpawnPasses;
	@Nullable
	private Consumer<Entity> deathListener;
	@Nullable
	private BiConsumer<Entity, Entity> successiveSpawnListener;
	private boolean isFinished;
	private int successiveSpawnCooldown;
	private int proactiveCheckCooldown;

	public ActiveWave(SpawnMobAreaEvent event, int waveIndex, LycheeContext context, Difficulty.DifficultyLevel difficulty) {
		this.event = event;
		this.waveIndex = waveIndex;
		this.wave = event.getSpawner().waves[waveIndex];
		this.context = context;
		this.difficulty = difficulty;
		this.commonProperties = new LycheeRecipeCommonProperties(
				true,
				false,
				Optional.empty(),
				ILycheeRecipe.DEFAULT_GROUP,
				wave.contextual,
				wave.post,
				net.minecraft.advancements.criterion.MinMaxBounds.Ints.ANY);
	}

	public static boolean canSuccessiveSpawn(LivingEntity entity) {
		return entity instanceof Slime;
	}

	public boolean tick(ServerLevel world) {
		if (successiveSpawnCooldown > 0 && --successiveSpawnCooldown == 0) {
			checkIfFinished();
			if (isFinished) {
				onRemoved();
				return true;
			}
		}
		if (context.get(LycheeContextKey.ACTION).singletonContext().state == ActionContext.State.STOPPED && --proactiveCheckCooldown <= 0) {
			mobs.removeIf(uuid -> world.getEntity(uuid) == null);
			checkIfFinished();
			proactiveCheckCooldown = 60;
		}
		if (spawnCooldown > 0) {
			spawnCooldown--;
			return false;
		}
		List<ServerPlayer> players = world.players();
		if (players.isEmpty()) {
			if (!pendingMobs.isEmpty()) {
				spawnCooldown = 20;
			}
		} else {
			if (pendingMobsNeedShuffle) {
				pendingMobsNeedShuffle = false;
				Util.shuffle(pendingMobs, world.getRandom());
			}
			pendingMobs.removeIf(action -> {
				int offset = world.getRandom().nextInt(players.size());
				MutableObject<@Nullable ServerPlayer> target = new MutableObject<>();
				for (int i = 0; i < players.size(); i++) {
					ServerPlayer player = players.get((i + offset) % players.size());
					if (!player.isSpectator() && event.getArea().contains(player.getBoundingBox())) {
						target.setValue(player);
						break;
					}
				}
				Entity entity = action.getMob().createMob(world, event.getArea(), action.getZone(), e -> {
					ServerPlayer targetPlayer = target.getValue();
					if (targetPlayer == null) {
						return;
					}
					e.lookAt(EntityAnchorArgument.Anchor.EYES, targetPlayer.position());
					if (e instanceof Monster monster) {
						monster.setTarget(targetPlayer);
					}
				});
				if (entity != null) {
					addMob(entity);
					if (entity.isVehicle()) {
						entity.getIndirectPassengers().forEach(this::addMob);
					}
				}
				return entity != null;
			});
			if (pendingMobs.isEmpty()) {
				stalledSpawnPasses = 0;
			} else if (!mobs.isEmpty()) {
				// waiting for room while the wave is still alive is expected, keep retrying
				stalledSpawnPasses = 0;
				spawnCooldown = 20;
			} else if (++stalledSpawnPasses >= MAX_STALLED_SPAWN_PASSES) {
				// nothing of this wave is alive, so the failures cannot be caused by a crowded area
				Loquat.LOGGER.warn(
						"Dropping {} remaining mob(s) of {} that could not find a spawn position after {} attempts",
						pendingMobs.size(),
						lychee$getId(),
						MAX_STALLED_SPAWN_PASSES);
				pendingMobs.clear();
				stalledSpawnPasses = 0;
				checkIfFinished();
			} else {
				spawnCooldown = 20;
			}
		}
		if (isFinished) {
			onRemoved();
		}
		return isFinished;
	}

	public void onRemoved() {
		if (deathListener != null) {
			CommonProxy.unregisterDeathListener(deathListener);
			deathListener = null;
		}
		if (successiveSpawnListener != null) {
			CommonProxy.unregisterSuccessiveSpawnListener(successiveSpawnListener);
			successiveSpawnListener = null;
		}
		pendingMobs.clear();
		mobs.clear();
		successiveSpawnableMobs.clear();
	}

	public float getMobAmountMultiplier() {
		return difficulty.amount;
	}

	public void addPendingMob(SpawnMobAction action) {
		pendingMobsNeedShuffle = true;
		pendingMobs.add(action);
	}

	public void addMob(Entity entity) {
		if (!(entity instanceof LivingEntity living)) {
			return;
		}
		if (entity instanceof Mob mob) {
			mob.setPersistenceRequired();
			((LoquatMob) mob).loquat$setRestriction(event);
		}
		living = difficulty.apply(living);
		mobs.add(living.getUUID());
		if (canSuccessiveSpawn(living)) {
			successiveSpawnableMobs.add(living.getUUID());
			if (successiveSpawnListener == null) {
				successiveSpawnListener = (e, newEntity) -> {
					if (successiveSpawnableMobs.contains(e.getUUID())) {
						addMob(newEntity);
					}
				};
				CommonProxy.registerSuccessiveSpawnListener(successiveSpawnListener);
			}
		}
	}

	public void onStart() {
		deathListener = entity -> {
			if (mobs.remove(entity.getUUID())) {
				if (successiveSpawnableMobs.contains(entity.getUUID())) {
					successiveSpawnCooldown = 30;
				}
				onKilled(entity);
			}
		};
		CommonProxy.registerDeathListener(deathListener);
	}

	public void onKilled(Entity entity) {
		checkIfFinished();
	}

	public void checkIfFinished() {
		if (isFinished) {
			return;
		}
		isFinished = mobs.isEmpty() && pendingMobs.isEmpty() &&
				context.get(LycheeContextKey.ACTION).singletonContext().state == ActionContext.State.STOPPED &&
				successiveSpawnCooldown <= 0;
	}

	public int getRemainMobs() {
		return mobs.size() + pendingMobs.size();
	}

	public Identifier lychee$getId() {
		return Loquat.id("spawner/%s/%s/%d".formatted(event.getSpawnerId().getNamespace(), event.getSpawnerId().getPath(), waveIndex));
	}

	@Override
	public boolean matches(LycheeContext context, Level level) {
		return true;
	}

	@Override
	public RecipeSerializer<? extends net.minecraft.world.item.crafting.Recipe<LycheeContext>> getSerializer() {
		throw new UnsupportedOperationException();
	}

	@Override
	public RecipeType<ActiveWave> getType() {
		return TYPE;
	}

	@Override
	public int ingredientCount() {
		return 0;
	}

	@Override
	public LycheeRecipeCommonProperties commonProperties() {
		return commonProperties;
	}

}
