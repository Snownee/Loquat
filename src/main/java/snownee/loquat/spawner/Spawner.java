package snownee.loquat.spawner;

import java.util.List;
import java.util.Objects;

import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import snownee.loquat.core.AreaManager;
import snownee.loquat.core.area.Area;
import snownee.lychee.util.action.PostAction;
import snownee.lychee.util.contextual.ContextualHolder;

public class Spawner {
	public static final Codec<Spawner> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Wave.CODEC.listOf().fieldOf("waves").forGetter($ -> List.of($.waves)),
			Identifier.CODEC.optionalFieldOf("difficulty", Difficulty.DEFAULT_ID).forGetter($ -> $.difficulty)
	).apply(instance, Spawner::new));

	public Wave[] waves = new Wave[0];
	public Identifier difficulty = Difficulty.DEFAULT_ID;

	public Spawner() {
	}

	public Spawner(List<Wave> waves, Identifier difficulty) {
		this.waves = waves.toArray(new Wave[0]);
		this.difficulty = difficulty;
	}

	public static void spawn(Identifier spawnerId, @Nullable Identifier difficultyId, ServerLevel world, Area area) {
		Spawner spawner = Objects.requireNonNull(LycheeCompat.SPAWNERS.get(spawnerId), "Spawner not found: " + spawnerId);
		Identifier resolvedDifficultyId = difficultyId == null ? spawner.difficulty : difficultyId;
		Difficulty difficulty = Objects.requireNonNull(
				LycheeCompat.DIFFICULTIES.get(resolvedDifficultyId),
				"Difficulty not found: " + resolvedDifficultyId);
		AreaManager.of(world).addEvent(new SpawnMobAreaEvent(area, spawner, spawnerId, difficulty, resolvedDifficultyId));
	}

	public static class Wave {
		public static final Codec<Wave> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				Codec.FLOAT.optionalFieldOf("wait", 0F).forGetter($ -> $.wait),
				Codec.INT.optionalFieldOf("timeout", 0).forGetter($ -> $.timeout),
				ContextualHolder.CODEC.optionalFieldOf("contextual", ContextualHolder.EMPTY).forGetter($ -> $.contextual),
				PostAction.LIST_CODEC.optionalFieldOf("post", List.of()).forGetter($ -> $.post)
		).apply(instance, Wave::new));

		public float wait;
		public int timeout;
		public ContextualHolder contextual = ContextualHolder.EMPTY;
		public List<PostAction> post = List.of();

		public Wave() {
		}

		public Wave(float wait, int timeout, ContextualHolder contextual, List<PostAction> post) {
			this.wait = wait;
			this.timeout = timeout;
			this.contextual = contextual;
			this.post = post;
		}
	}
}
