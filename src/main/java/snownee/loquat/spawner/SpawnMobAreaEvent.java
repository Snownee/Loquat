package snownee.loquat.spawner;

import java.util.List;
import java.util.Optional;

import com.google.common.base.Preconditions;
import com.google.common.collect.Lists;
import com.google.common.math.LongMath;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import lombok.Getter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import snownee.loquat.AreaEventTypes;
import snownee.loquat.LoquatConfig;
import snownee.loquat.core.AreaEvent;
import snownee.loquat.core.area.Area;
import snownee.loquat.util.LoquatUtil;
import snownee.lychee.action.Delay;
import snownee.lychee.context.ActionContext;
import snownee.lychee.util.context.LycheeContext;
import snownee.lychee.util.context.LycheeContextKey;

public class SpawnMobAreaEvent extends AreaEvent {
	@Getter
	private final ResourceLocation spawnerId;
	@Getter
	private final Spawner spawner;
	private final Difficulty difficulty;
	@Getter
	private final ResourceLocation difficultyId;
	@Getter
	private int lastWave;
	private final List<ActiveWave> waves = Lists.newArrayList();

	private boolean hasTimeout;
	private long timeoutInTicks;

	public SpawnMobAreaEvent(Area area, Spawner spawner, ResourceLocation spawnerId, Difficulty difficulty, ResourceLocation difficultyId) {
		super(area);
		Preconditions.checkNotNull(spawner, "Spawner %s not found", spawnerId);
		Preconditions.checkNotNull(difficulty, "Difficulty %s not found", difficultyId);
		this.spawnerId = spawnerId;
		this.spawner = spawner;
		this.difficultyId = difficultyId;
		this.difficulty = difficulty;
	}

	@Override
	public void tick(ServerLevel world) {
		if (lastWave >= spawner.waves.length && waves.isEmpty()) {
			isFinished = true;
			if (LoquatConfig.debug) {
				LoquatUtil.runCommandSilently(world, "scoreboard objectives remove LoquatSpawner");
			}
			return;
		}
		if (waves.isEmpty() || (hasTimeout && world.getGameTime() >= timeoutInTicks)) {
			newWave(world);
		}
		waves.removeIf(wave -> wave.tick(world));
		if (LoquatConfig.debug) {
			LoquatUtil.runCommandSilently(world, "scoreboard players reset * LoquatSpawner");
			int mobs = waves.stream().mapToInt(ActiveWave::getRemainMobs).sum();
			LoquatUtil.runCommandSilently(world, "scoreboard players set mobs:%d LoquatSpawner 1".formatted(mobs));
			int timeout = hasTimeout ? (int) (timeoutInTicks - world.getGameTime()) / 20 : -1;
			LoquatUtil.runCommandSilently(world, "scoreboard players set timeout:%ds LoquatSpawner 2".formatted(timeout));
		}
	}

	public void newWave(ServerLevel world) {
		Preconditions.checkArgument(lastWave < spawner.waves.length, "No more wave");
		LycheeContext ctx = new LycheeContext();
		ctx.put(LycheeContextKey.LEVEL, world);
		var lootParams = ctx.initLootParams(LycheeCompat.LOOT_CONTEXT_PARAM_SET);
		lootParams.set(LootContextParams.ORIGIN, area.getOrigin());
		lootParams.validate();
		ActiveWave activeWave = new ActiveWave(this, lastWave++, ctx, difficulty.getLevel(world));
		ctx.put(LycheeContextKey.RECIPE, activeWave);
		//		if (LoquatConfig.debug) {
		//			world.getServer().getCommands().performPrefixedCommand(world.getServer().createCommandSourceStack(), "tellraw @a \"Wave %d is coming!\"".formatted(lastWave));
		//		}
		Spawner.Wave wave = activeWave.getWave();
		if (wave.contextual.test(activeWave, ctx, 1) > 0) {
			if (LoquatConfig.debug) {
				if (lastWave == 1) {
					LoquatUtil.runCommandSilently(world, "scoreboard objectives add LoquatSpawner dummy");
					LoquatUtil.runCommandSilently(world, "scoreboard objectives setdisplay sidebar LoquatSpawner");
				}
				LoquatUtil.runCommandSilently(
						world,
						"scoreboard objectives modify LoquatSpawner displayname \"Wave: %d/%d\"".formatted(lastWave, spawner.waves.length));
			}
			waves.add(activeWave);
			hasTimeout = wave.timeout > 0;
			if (hasTimeout) {
				timeoutInTicks = LongMath.checkedAdd(world.getGameTime(), wave.timeout * 20L);
			}
			activeWave.onStart();
			ActionContext actionContext = ctx.get(LycheeContextKey.ACTION);
			if (wave.wait > 0) {
				actionContext.appendAction(ctx, new Delay(wave.wait), 1);
			}
			actionContext.appendActions(ctx, wave.post.stream(), 1);
			actionContext.run(ctx);
		}
	}

	@Override
	public void onRemoved() {
		waves.forEach(ActiveWave::onRemoved);
		waves.clear();
	}

	@Override
	public AreaEvent.Type<?> getType() {
		return AreaEventTypes.SPAWN_MOBS;
	}

	public static class Type extends AreaEvent.Type<SpawnMobAreaEvent> {
		private record Data(
				ResourceLocation spawnerId,
				ResourceLocation difficultyId,
				int lastWave,
				boolean hasTimeout,
				Optional<Long> timeoutInTicks) {
			private static final MapCodec<Data> MAP_CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
					ResourceLocation.CODEC.fieldOf("Spawner").forGetter(Data::spawnerId),
					ResourceLocation.CODEC.fieldOf("Difficulty").forGetter(Data::difficultyId),
					Codec.INT.fieldOf("LastWave").orElse(0).forGetter(Data::lastWave),
					Codec.BOOL.fieldOf("HasTimeout").orElse(false).forGetter(Data::hasTimeout),
					Codec.LONG.optionalFieldOf("TimeoutInTicks").forGetter(Data::timeoutInTicks)
			).apply(instance, Data::new));
		}

		@Override
		public MapCodec<SpawnMobAreaEvent> codec(Area area) {
			return Data.MAP_CODEC.flatXmap(data -> {
				Spawner spawner = LycheeCompat.SPAWNERS.get(data.spawnerId());
				if (spawner == null) {
					return DataResult.error(() -> "Spawner not found: " + data.spawnerId());
				}
				Difficulty difficulty = LycheeCompat.DIFFICULTIES.get(data.difficultyId());
				if (difficulty == null) {
					return DataResult.error(() -> "Difficulty not found: " + data.difficultyId());
				}
				SpawnMobAreaEvent event = new SpawnMobAreaEvent(area, spawner, data.spawnerId(), difficulty, data.difficultyId());
				event.lastWave = data.lastWave();
				event.hasTimeout = data.hasTimeout();
				event.timeoutInTicks = data.hasTimeout() ? data.timeoutInTicks().orElse(0L) : 0L;
				return DataResult.success(event);
			}, event -> {
				Optional<Long> timeout = event.hasTimeout ? Optional.of(event.timeoutInTicks) : Optional.empty();
				return DataResult.success(new Data(event.spawnerId, event.difficultyId, event.lastWave, event.hasTimeout, timeout));
			});
		}
	}
}
