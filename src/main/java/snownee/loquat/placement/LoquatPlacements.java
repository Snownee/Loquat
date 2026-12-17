package snownee.loquat.placement;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.jetbrains.annotations.Nullable;

import com.google.common.base.Preconditions;

import it.unimi.dsi.fastutil.Pair;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import snownee.loquat.Loquat;

public class LoquatPlacements {
	// Worldgen reads this list while KubeJS scripts may reload and register a new placer on another thread.
	public static final List<Pair<Identifier, LoquatPlacer>> PLACERS = new CopyOnWriteArrayList<>();
	public static final TicketType TICKET_TYPE = new TicketType(0L, TicketType.FLAG_LOADING);
	private static final ThreadLocal<@Nullable TicketRange> HELD_TICKETS = new ThreadLocal<>();

	@Nullable
	public static LoquatPlacer getPlacerFor(Identifier structureId) {
		return PLACERS.stream().map(Pair::right).filter($ -> $.accept(structureId)).findFirst().orElse(null);
	}

	public static void register(Identifier id, LoquatPlacer placer) {
		Preconditions.checkNotNull(id);
		Preconditions.checkNotNull(placer);
		PLACERS.removeIf($ -> $.left().equals(id));
		PLACERS.add(Pair.of(id, placer));
	}

	/**
	 * Holds a region ticket for every chunk of a structure that is about to be placed, so the caller can release
	 * exactly the same range in a finally block instead of leaking tickets when placement throws.
	 */
	public static void addTickets(ServerLevel level, ChunkPos min, ChunkPos max) {
		releaseTickets();
		ChunkPos.rangeClosed(min, max).forEach(chunkPos -> level.getChunkSource().addTicketWithRadius(TICKET_TYPE, chunkPos, 1));
		HELD_TICKETS.set(new TicketRange(level, min, max));
	}

	public static void releaseTickets() {
		TicketRange range = HELD_TICKETS.get();
		if (range == null) {
			return;
		}
		HELD_TICKETS.remove();
		ChunkPos.rangeClosed(range.min(), range.max())
				.forEach(chunkPos -> range.level().getChunkSource().removeTicketWithRadius(TICKET_TYPE, chunkPos, 1));
	}

	private record TicketRange(ServerLevel level, ChunkPos min, ChunkPos max) {
	}
}
