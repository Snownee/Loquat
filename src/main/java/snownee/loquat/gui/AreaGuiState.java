package snownee.loquat.gui;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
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
	public static AreaGuiState read(FriendlyByteBuf buf) {
		long revision = buf.readVarLong();
		List<AreaEntry> areas = List.copyOf(AreaGuiCodecs.decodeList(buf, AreaGuiCodecs.MAX_AREAS, AreaEntry.CODEC));
		boolean outlineMode = buf.readBoolean();
		List<ResourceLocation> programs = List.copyOf(AreaGuiCodecs.decodeList(
				buf,
				AreaGuiCodecs.MAX_IDS,
				AreaGuiCodecs.IDENTIFIER_CODEC));
		boolean spawnAvailable = buf.readBoolean();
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

	public static void write(FriendlyByteBuf buf, AreaGuiState state) {
		buf.writeVarLong(state.revision());
		AreaGuiCodecs.encodeList(buf, state.areas(), AreaGuiCodecs.MAX_AREAS, AreaEntry.CODEC);
		buf.writeBoolean(state.outlineMode());
		AreaGuiCodecs.encodeList(buf, state.programs(), AreaGuiCodecs.MAX_IDS, AreaGuiCodecs.IDENTIFIER_CODEC);
		buf.writeBoolean(state.spawnAvailable());
		AreaGuiCodecs.encodeList(buf, state.spawners(), AreaGuiCodecs.MAX_IDS, AreaGuiCodecs.IDENTIFIER_CODEC);
		AreaGuiCodecs.encodeList(buf, state.difficulties(), AreaGuiCodecs.MAX_IDS, AreaGuiCodecs.IDENTIFIER_CODEC);
		AreaGuiCodecs.encodeList(buf, state.onlinePlayers(), AreaGuiCodecs.MAX_PLAYERS, AreaGuiCodecs.PLAYER_NAME_CODEC);
		AreaGuiCodecs.PLAYER_NAME_CODEC.encode(buf, state.playerName());
	}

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
		static final AreaGuiCodecs.Codec<AreaEntry> CODEC = AreaGuiCodecs.of(AreaEntry::read, AreaEntry::write);

		public static AreaEntry read(FriendlyByteBuf buf) {
			UUID uuid = AreaGuiCodecs.UUID_CODEC.decode(buf);
			boolean selected = buf.readBoolean();
			int outlineColor = buf.readVarInt();
			List<AABB> boxes = List.copyOf(AreaGuiCodecs.decodeList(
					buf,
					AreaGuiCodecs.MAX_BOXES,
					AreaGuiCodecs.BOX_CODEC));
			List<String> tags = List.copyOf(AreaGuiCodecs.decodeList(
					buf,
					AreaGuiCodecs.MAX_TAGS,
					AreaGuiCodecs.STRING_CODEC));
			Set<String> zones = AreaGuiCodecs.decodeStringSet(buf, AreaGuiCodecs.MAX_ZONES);
			int globalRestrictions = buf.readVarInt();
			Map<String, Integer> playerRestrictions = AreaGuiCodecs.decodePlayerRestrictions(buf);
			boolean hasAttachedData = buf.readBoolean();
			AreaCommandConfig commands = AreaCommandConfig.read(buf);
			List<EventEntry> events = List.copyOf(AreaGuiCodecs.decodeList(
					buf,
					AreaGuiCodecs.MAX_EVENTS,
					EventEntry.CODEC));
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

		public static void write(FriendlyByteBuf buf, AreaEntry entry) {
			AreaGuiCodecs.UUID_CODEC.encode(buf, entry.uuid());
			buf.writeBoolean(entry.selected());
			buf.writeVarInt(entry.outlineColor());
			AreaGuiCodecs.encodeList(buf, entry.boxes(), AreaGuiCodecs.MAX_BOXES, AreaGuiCodecs.BOX_CODEC);
			AreaGuiCodecs.encodeList(buf, entry.tags(), AreaGuiCodecs.MAX_TAGS, AreaGuiCodecs.STRING_CODEC);
			AreaGuiCodecs.encodeStringSet(buf, entry.zones(), AreaGuiCodecs.MAX_ZONES);
			buf.writeVarInt(entry.globalRestrictions());
			AreaGuiCodecs.encodePlayerRestrictions(buf, entry.playerRestrictions());
			buf.writeBoolean(entry.hasAttachedData());
			AreaCommandConfig.write(buf, entry.commands());
			AreaGuiCodecs.encodeList(buf, entry.events(), AreaGuiCodecs.MAX_EVENTS, EventEntry.CODEC);
		}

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
		static final AreaGuiCodecs.Codec<EventEntry> CODEC = AreaGuiCodecs.of(EventEntry::read, EventEntry::write);

		public static EventEntry read(FriendlyByteBuf buf) {
			UUID id = AreaGuiCodecs.UUID_CODEC.decode(buf);
			ResourceLocation type = AreaGuiCodecs.IDENTIFIER_CODEC.decode(buf);
			int ticksExisted = buf.readVarInt();
			int expireTicks = buf.readVarInt();
			int ticksWithoutPlayers = buf.readVarInt();
			ResourceLocation spawner = null;
			ResourceLocation difficulty = null;
			int wave = 0;
			int totalWaves = 0;
			if (buf.readBoolean()) {
				spawner = AreaGuiCodecs.IDENTIFIER_CODEC.decode(buf);
				difficulty = AreaGuiCodecs.IDENTIFIER_CODEC.decode(buf);
				wave = buf.readVarInt();
				totalWaves = buf.readVarInt();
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

		public static void write(FriendlyByteBuf buf, EventEntry entry) {
			AreaGuiCodecs.UUID_CODEC.encode(buf, entry.id());
			AreaGuiCodecs.IDENTIFIER_CODEC.encode(buf, entry.type());
			buf.writeVarInt(entry.ticksExisted());
			buf.writeVarInt(entry.expireTicks());
			buf.writeVarInt(entry.ticksWithoutPlayers());
			boolean spawn = entry.spawner() != null;
			buf.writeBoolean(spawn);
			if (spawn) {
				AreaGuiCodecs.IDENTIFIER_CODEC.encode(buf, entry.spawner());
				AreaGuiCodecs.IDENTIFIER_CODEC.encode(buf, entry.difficulty());
				buf.writeVarInt(entry.wave());
				buf.writeVarInt(entry.totalWaves());
			}
		}
	}
}
