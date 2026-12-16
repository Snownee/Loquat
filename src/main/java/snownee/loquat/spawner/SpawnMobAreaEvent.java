package snownee.loquat.spawner;

import java.util.List;

import com.google.common.base.Preconditions;
import com.google.common.collect.Lists;
import com.google.common.math.LongMath;

import lombok.Getter;
import net.minecraft.nbt.CompoundTag;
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
	private final ResourceLocation difficultyId;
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
		@Override
		public SpawnMobAreaEvent deserialize(Area area, CompoundTag data) {
			ResourceLocation spawnerId = ResourceLocation.parse(data.getString("Spawner"));
			ResourceLocation difficultyId = ResourceLocation.parse(data.getString("Difficulty"));
			SpawnMobAreaEvent event = new SpawnMobAreaEvent(
					area,
					LycheeCompat.SPAWNERS.get(spawnerId),
					spawnerId,
					LycheeCompat.DIFFICULTIES.get(difficultyId),
					difficultyId);
			event.lastWave = data.getInt("LastWave");
			event.hasTimeout = data.getBoolean("HasTimeout");
			if (event.hasTimeout) {
				event.timeoutInTicks = data.getLong("TimeoutInTicks");
			}
			return event;
		}

		@Override
		public CompoundTag serialize(CompoundTag data, SpawnMobAreaEvent event) {
			data.putString("Spawner", event.spawnerId.toString());
			data.putString("Difficulty", event.difficultyId.toString());
			data.putInt("LastWave", event.lastWave);
			data.putBoolean("HasTimeout", event.hasTimeout);
			if (event.hasTimeout) {
				data.putLong("TimeoutInTicks", event.timeoutInTicks);
			}
			return data;
		}
	}
}
