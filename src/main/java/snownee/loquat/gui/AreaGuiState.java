package snownee.loquat.gui;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import snownee.loquat.core.area.AreaCommandConfig;

/**
 * Snapshot sent to the area workbench. It contains everything the panels need for display and
 * preview, but deliberately excludes bulky data such as a zone's block list or attached NBT.
 */
public record AreaGuiState(
		long revision,
		List<AreaEntry> areas,
		boolean outlineMode,
		List<ResourceLocation> programs,
		boolean spawnAvailable,
		List<ResourceLocation> spawners,
		List<ResourceLocation> difficulties,
	List<String> onlinePlayers,
	String playerName
) {
	public static final StreamCodec<RegistryFriendlyByteBuf, AreaGuiState> STREAM_CODEC = new StreamCodec<>() {
		@Override
		public AreaGuiState decode(RegistryFriendlyByteBuf buf) {
			long revision = ByteBufCodecs.VAR_LONG.decode(buf);
			List<AreaEntry> areas = List.copyOf(AreaGuiCodecs.decodeList(buf, AreaGuiCodecs.MAX_AREAS, AreaEntry.STREAM_CODEC));
			boolean outlineMode = ByteBufCodecs.BOOL.decode(buf);
			List<ResourceLocation> programs = List.copyOf(AreaGuiCodecs.decodeList(
					buf,
					AreaGuiCodecs.MAX_IDS,
					AreaGuiCodecs.IDENTIFIER_CODEC));
			boolean spawnAvailable = ByteBufCodecs.BOOL.decode(buf);
			List<ResourceLocation> spawners = List.copyOf(AreaGuiCodecs.decodeList(
					buf,
					AreaGuiCodecs.MAX_IDS,
					AreaGuiCodecs.IDENTIFIER_CODEC));
			List<ResourceLocation> difficulties = List.copyOf(AreaGuiCodecs.decodeList(
					buf,
					AreaGuiCodecs.MAX_IDS,
					AreaGuiCodecs.IDENTIFIER_CODEC));
			List<String> onlinePlayers = List.copyOf(AreaGuiCodecs.decodeList(
					buf,
					AreaGuiCodecs.MAX_PLAYERS,
					AreaGuiCodecs.PLAYER_NAME_CODEC));
			String playerName = AreaGuiCodecs.PLAYER_NAME_CODEC.decode(buf);
			return new AreaGuiState(
					revision,
					areas,
					outlineMode,
					programs,
					spawnAvailable,
					spawners,
					difficulties,
					onlinePlayers,
					playerName);
		}

		@Override
		public void encode(RegistryFriendlyByteBuf buf, AreaGuiState state) {
			ByteBufCodecs.VAR_LONG.encode(buf, state.revision());
			AreaGuiCodecs.encodeList(buf, state.areas(), AreaGuiCodecs.MAX_AREAS, AreaEntry.STREAM_CODEC);
			ByteBufCodecs.BOOL.encode(buf, state.outlineMode());
			AreaGuiCodecs.encodeList(buf, state.programs(), AreaGuiCodecs.MAX_IDS, AreaGuiCodecs.IDENTIFIER_CODEC);
			ByteBufCodecs.BOOL.encode(buf, state.spawnAvailable());
			AreaGuiCodecs.encodeList(buf, state.spawners(), AreaGuiCodecs.MAX_IDS, AreaGuiCodecs.IDENTIFIER_CODEC);
			AreaGuiCodecs.encodeList(buf, state.difficulties(), AreaGuiCodecs.MAX_IDS, AreaGuiCodecs.IDENTIFIER_CODEC);
			AreaGuiCodecs.encodeList(buf, state.onlinePlayers(), AreaGuiCodecs.MAX_PLAYERS, AreaGuiCodecs.PLAYER_NAME_CODEC);
			AreaGuiCodecs.PLAYER_NAME_CODEC.encode(buf, state.playerName());
		}
	};

	public static AreaGuiState empty(String playerName) {
		return new AreaGuiState(0, List.of(), false, List.of(), false, List.of(), List.of(), List.of(), playerName);
	}

	public record AreaEntry(
			UUID uuid,
			boolean selected,
			int outlineColor,
			List<AABB> boxes,
			List<String> tags,
			Set<String> zones,
			int globalRestrictions,
			Map<String, Integer> playerRestrictions,
			boolean hasAttachedData,
			AreaCommandConfig commands,
			List<EventEntry> events
	) {
		public static final StreamCodec<RegistryFriendlyByteBuf, AreaEntry> STREAM_CODEC = new StreamCodec<>() {
			@Override
			public AreaEntry decode(RegistryFriendlyByteBuf buf) {
				UUID uuid = AreaGuiCodecs.UUID_CODEC.decode(buf);
				boolean selected = ByteBufCodecs.BOOL.decode(buf);
				int outlineColor = ByteBufCodecs.VAR_INT.decode(buf);
				List<AABB> boxes = List.copyOf(AreaGuiCodecs.decodeList(
						buf,
						AreaGuiCodecs.MAX_BOXES,
						AreaGuiCodecs.BOX_CODEC));
				List<String> tags = List.copyOf(AreaGuiCodecs.decodeList(
						buf,
						AreaGuiCodecs.MAX_TAGS,
						AreaGuiCodecs.STRING_CODEC));
				Set<String> zones = AreaGuiCodecs.decodeStringSet(buf, AreaGuiCodecs.MAX_ZONES);
				int globalRestrictions = ByteBufCodecs.VAR_INT.decode(buf);
				Map<String, Integer> playerRestrictions = AreaGuiCodecs.decodePlayerRestrictions(buf);
				boolean hasAttachedData = ByteBufCodecs.BOOL.decode(buf);
				AreaCommandConfig commands = AreaCommandConfig.STREAM_CODEC.decode(buf);
				List<EventEntry> events = List.copyOf(AreaGuiCodecs.decodeList(
						buf,
						AreaGuiCodecs.MAX_EVENTS,
						EventEntry.STREAM_CODEC));
				return new AreaEntry(
						uuid,
						selected,
						outlineColor,
						boxes,
						tags,
						zones,
						globalRestrictions,
						playerRestrictions,
						hasAttachedData,
						commands,
						events);
			}

			@Override
			public void encode(RegistryFriendlyByteBuf buf, AreaEntry entry) {
				AreaGuiCodecs.UUID_CODEC.encode(buf, entry.uuid());
				ByteBufCodecs.BOOL.encode(buf, entry.selected());
				ByteBufCodecs.VAR_INT.encode(buf, entry.outlineColor());
				AreaGuiCodecs.encodeList(buf, entry.boxes(), AreaGuiCodecs.MAX_BOXES, AreaGuiCodecs.BOX_CODEC);
				AreaGuiCodecs.encodeList(buf, entry.tags(), AreaGuiCodecs.MAX_TAGS, AreaGuiCodecs.STRING_CODEC);
				AreaGuiCodecs.encodeStringSet(buf, entry.zones(), AreaGuiCodecs.MAX_ZONES);
				ByteBufCodecs.VAR_INT.encode(buf, entry.globalRestrictions());
				AreaGuiCodecs.encodePlayerRestrictions(buf, entry.playerRestrictions());
				ByteBufCodecs.BOOL.encode(buf, entry.hasAttachedData());
				AreaCommandConfig.STREAM_CODEC.encode(buf, entry.commands());
				AreaGuiCodecs.encodeList(buf, entry.events(), AreaGuiCodecs.MAX_EVENTS, EventEntry.STREAM_CODEC);
			}
		};

		public AABB bounds() {
			AABB first = boxes.get(0);
			double minX = first.minX;
			double minY = first.minY;
			double minZ = first.minZ;
			double maxX = first.maxX;
			double maxY = first.maxY;
			double maxZ = first.maxZ;
			for (int i = 1; i < boxes.size(); i++) {
				AABB box = boxes.get(i);
				minX = Math.min(minX, box.minX);
				minY = Math.min(minY, box.minY);
				minZ = Math.min(minZ, box.minZ);
				maxX = Math.max(maxX, box.maxX);
				maxY = Math.max(maxY, box.maxY);
				maxZ = Math.max(maxZ, box.maxZ);
			}
			return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
		}

		public Vec3 center() {
			return bounds().getCenter();
		}

		public String shortId() {
			return uuid.toString().substring(0, 8);
		}
	}

	public record EventEntry(
			UUID id,
			ResourceLocation type,
			int ticksExisted,
			int expireTicks,
			int ticksWithoutPlayers,
			@Nullable ResourceLocation spawner,
			@Nullable ResourceLocation difficulty,
			int wave,
			int totalWaves
	) {
		public static final StreamCodec<RegistryFriendlyByteBuf, EventEntry> STREAM_CODEC = new StreamCodec<>() {
			@Override
			public EventEntry decode(RegistryFriendlyByteBuf buf) {
				UUID id = AreaGuiCodecs.UUID_CODEC.decode(buf);
				ResourceLocation type = AreaGuiCodecs.IDENTIFIER_CODEC.decode(buf);
				int ticksExisted = ByteBufCodecs.VAR_INT.decode(buf);
				int expireTicks = ByteBufCodecs.VAR_INT.decode(buf);
				int ticksWithoutPlayers = ByteBufCodecs.VAR_INT.decode(buf);
				ResourceLocation spawner = null;
				ResourceLocation difficulty = null;
				int wave = 0;
				int totalWaves = 0;
				if (ByteBufCodecs.BOOL.decode(buf)) {
					spawner = AreaGuiCodecs.IDENTIFIER_CODEC.decode(buf);
					difficulty = AreaGuiCodecs.IDENTIFIER_CODEC.decode(buf);
					wave = ByteBufCodecs.VAR_INT.decode(buf);
					totalWaves = ByteBufCodecs.VAR_INT.decode(buf);
				}
				return new EventEntry(
						id,
						type,
						ticksExisted,
						expireTicks,
						ticksWithoutPlayers,
						spawner,
						difficulty,
						wave,
						totalWaves);
			}

			@Override
			public void encode(RegistryFriendlyByteBuf buf, EventEntry entry) {
				AreaGuiCodecs.UUID_CODEC.encode(buf, entry.id());
				AreaGuiCodecs.IDENTIFIER_CODEC.encode(buf, entry.type());
				ByteBufCodecs.VAR_INT.encode(buf, entry.ticksExisted());
				ByteBufCodecs.VAR_INT.encode(buf, entry.expireTicks());
				ByteBufCodecs.VAR_INT.encode(buf, entry.ticksWithoutPlayers());
				boolean spawn = entry.spawner() != null;
				ByteBufCodecs.BOOL.encode(buf, spawn);
				if (spawn) {
					AreaGuiCodecs.IDENTIFIER_CODEC.encode(buf, entry.spawner());
					AreaGuiCodecs.IDENTIFIER_CODEC.encode(buf, entry.difficulty());
					ByteBufCodecs.VAR_INT.encode(buf, entry.wave());
					ByteBufCodecs.VAR_INT.encode(buf, entry.totalWaves());
				}
			}
		};
	}
}
