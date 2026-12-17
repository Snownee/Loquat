package snownee.loquat.spawner;

import org.jetbrains.annotations.Nullable;

import com.google.common.base.Preconditions;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import lombok.Getter;
import snownee.lychee.context.ActionContext;
import snownee.lychee.util.action.PostAction;
import snownee.lychee.util.action.PostActionCommonProperties;
import snownee.lychee.util.action.PostActionType;
import snownee.lychee.util.context.LycheeContext;
import snownee.lychee.util.context.LycheeContextKey;
import snownee.lychee.util.recipe.ILycheeRecipe;

public class SpawnMobAction implements PostAction {
	public static final Type TYPE = new Type();

	private final PostActionCommonProperties commonProperties;
	@Getter
	private final MobEntry mob;
	@Getter
	private final int count;
	@Getter
	private final String zone;

	public SpawnMobAction(PostActionCommonProperties commonProperties, MobEntry mob, int count, String zone) {
		this.commonProperties = commonProperties;
		this.mob = mob;
		this.count = count;
		this.zone = zone;
	}

	@Override
	public void apply(LycheeContext ctx, ActionContext actionContext, int times) {
		ILycheeRecipe<?> recipe = ctx.get(LycheeContextKey.RECIPE);
		Preconditions.checkArgument(recipe instanceof ActiveWave);
		ActiveWave wave = (ActiveWave) recipe;
		int count = (int) (this.count * wave.getMobAmountMultiplier());
		for (int i = 0; i < count; i++) {
			wave.addPendingMob(this);
		}
	}

	@Override
	public PostActionType<?> type() {
		return TYPE;
	}

	@Override
	public PostActionCommonProperties commonProperties() {
		return commonProperties;
	}

	public static class Type implements PostActionType<SpawnMobAction> {
		public static final MapCodec<SpawnMobAction> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
				PostActionCommonProperties.MAP_CODEC.forGetter(SpawnMobAction::commonProperties),
				MobEntry.CODEC.fieldOf("mob").forGetter(SpawnMobAction::getMob),
				Codec.INT.optionalFieldOf("count", 1).forGetter(SpawnMobAction::getCount),
				Codec.STRING.optionalFieldOf("zone", "0").forGetter(SpawnMobAction::getZone)
		).apply(instance, SpawnMobAction::new));

		@Override
		public MapCodec<SpawnMobAction> codec() {
			return CODEC;
		}
	}
}
