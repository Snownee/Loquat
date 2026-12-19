package snownee.loquat.spawner;

import java.util.Objects;

import org.jetbrains.annotations.Nullable;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import snownee.loquat.core.AreaManager;
import snownee.loquat.core.area.Area;
import snownee.lychee.core.contextual.ContextualHolder;
import snownee.lychee.core.post.PostAction;

public class Spawner {
	public Wave[] waves = new Wave[0];
	public ResourceLocation difficulty = Difficulty.DEFAULT_ID;

	public static class Wave {
		private static final ContextualHolder EMPTY_CONDITIONS = new ContextualHolder();

		public float wait;
		public int timeout;
		public ContextualHolder contextual = EMPTY_CONDITIONS;
		public PostAction[] post = new PostAction[0];
	}

	public static void spawn(ResourceLocation spawnerId, @Nullable ResourceLocation difficultyId, ServerLevel world, Area area) {
		Spawner spawner = Objects.requireNonNull(LycheeCompat.SPAWNERS.get(spawnerId), "Spawner not found: " + spawnerId);
		ResourceLocation resolvedDifficultyId = difficultyId == null ? spawner.difficulty : difficultyId;
		Difficulty difficulty = Objects.requireNonNull(
				LycheeCompat.DIFFICULTIES.get(resolvedDifficultyId),
				"Difficulty not found: " + resolvedDifficultyId);
		AreaManager.of(world).addEvent(new SpawnMobAreaEvent(area, spawner, spawnerId, difficulty, resolvedDifficultyId));
	}
}
