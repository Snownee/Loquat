package snownee.loquat.spawner;

import com.mojang.serialization.JsonOps;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSet;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.RegisterEvent;
import snownee.loquat.Loquat;
import snownee.loquat.util.CommonProxy;
import snownee.loquat.util.LoquatDataLoader;
import snownee.lychee.LycheeRegistries;
import snownee.lychee.mixin.LootContextParamSetsAccess;
import snownee.lychee.util.action.PostActionTypes;

public class LycheeCompat {
	public static final ResourceLocation DIFFICULTY_ID = Loquat.id("difficulty");
	public static final ResourceLocation SPAWNER_ID = Loquat.id("spawner");
	public static final LootContextParamSet LOOT_CONTEXT_PARAM_SET = LootContextParamSetsAccess.callRegister(
			SPAWNER_ID.toString(), $ -> $.required(LootContextParams.ORIGIN));
	public static final LoquatDataLoader<Spawner> SPAWNERS = new LoquatDataLoader<>(
			SPAWNER_ID,
			"loquat_spawners",
			$ -> Spawner.CODEC.parse(JsonOps.INSTANCE, $).getOrThrow());
	public static final LoquatDataLoader<Difficulty> DIFFICULTIES = new LoquatDataLoader<>(
			DIFFICULTY_ID, "loquat_difficulties", $ -> {
				Difficulty difficulty = LoquatDataLoader.GSON.fromJson($, Difficulty.class);
				difficulty.validate();
				return difficulty;
			});

	public static void init(IEventBus modEventBus) {
		SPAWNERS.supportsFragment = true;
		DIFFICULTIES.supportsFragment = true;
		CommonProxy.registerReloadListener(SPAWNERS);
		CommonProxy.registerReloadListener(DIFFICULTIES);
		modEventBus.addListener(LycheeCompat::register);
	}

	private static void register(RegisterEvent event) {
		event.register(LycheeRegistries.POST_ACTION.key(), $ -> PostActionTypes.register("loquat:spawn", SpawnMobAction.TYPE));
	}

}
