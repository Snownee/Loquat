package snownee.loquat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;

import org.apache.commons.lang3.mutable.MutableObject;
import org.jetbrains.annotations.Nullable;

import com.google.common.collect.Sets;
import com.google.common.collect.Streams;

import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureProcessorList;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import snownee.loquat.core.AreaManager;
import snownee.loquat.core.RestrictInstance;
import snownee.loquat.core.area.Area;
import snownee.loquat.duck.LoquatServerPlayer;
import snownee.loquat.duck.LoquatStructurePiece;
import snownee.loquat.placement.LoquatPlacements;
import snownee.loquat.util.CommonProxy;
import snownee.loquat.util.TransformUtil;

public interface Hooks {
	static void fillFromWorld(AreaManager manager, BlockPos pos, Vec3i size, List<Area> areas) {
		AABB aabb = new AABB(pos, pos.offset(size));
		var settings = new StructurePlaceSettings();
		for (Area area : manager.areas()) {
			if (area.inside(aabb)) {
				area = TransformUtil.transform(settings, pos.multiply(-1), area);
				area.setUuid(null);
				areas.add(area);
			}
		}
	}

	static void placeInWorld(
			ServerLevel level,
			BlockPos pos,
			List<Area> areas,
			StructurePlaceSettings settings,
			Vec3i size) {
		// The cleanup box has to be local (origin at zero) so that transform() translates it exactly once, and its
		// corners are rotated just like the blocks, which takes care of the swapped size after a 90 degree rotation.
		AABB localBox = new AABB(BlockPos.ZERO, BlockPos.ZERO.offset(size));
		AABB removeBox = TransformUtil.transform(settings, pos, localBox);
		List<Area> added = new ArrayList<>(areas.size());
		LoquatStructurePiece piece = LoquatStructurePiece.current();
		CompoundTag attachedData = piece == null ? null : piece.loquat$getAttachedData();
		// Worldgen places a piece once per chunk it touches, with the bounding box set to that chunk. Both the stale
		// area cleanup and the new area registration are scoped to the chunk holding the area's origin, so every
		// chunk handles the same set of areas and a later chunk cannot remove what an earlier chunk added.
		BoundingBox boundingBox = settings.getBoundingBox();
		Predicate<Area> originFilter = boundingBox == null ? $ -> true : area -> boundingBox.isInside(BlockPos.containing(area.getOrigin()));
		for (Area area : areas) {
			area = TransformUtil.transform(settings, pos, area);
			if (!originFilter.test(area)) {
				continue;
			}
			if (attachedData != null) {
				if (attachedData.contains("Tags")) {
					for (Tag tag : attachedData.getList("Tags", Tag.TAG_STRING)) {
						area.getTags().add(tag.getAsString());
					}
				}
				if (attachedData.contains("Data")) {
					area.getOrCreateAttachedData().merge(attachedData.getCompound("Data"));
				}
			}
			added.add(area);
		}
		// Structure templates are placed while a worldgen worker thread fills a chunk, so the actual AreaManager
		// mutation is deferred to the server thread.
		AreaManager.submit(level, manager -> {
			manager.removeAllInside(removeBox, originFilter);
			manager.addAll(added);
		});
	}

	static void tickServerPlayer(ServerPlayer player, LoquatServerPlayer loquatPlayer) {
		AreaManager manager = AreaManager.of(player.serverLevel());
		long chunkPos = ChunkPos.asLong(player.blockPosition());
		Set<Area> areasIn = loquatPlayer.loquat$getAreasIn();
		Streams.concat(manager.byChunk(chunkPos), areasIn.stream()).distinct().toList().forEach(area -> {
			boolean inside = area.contains(player.getBoundingBox());
			if (inside && areasIn.add(area)) {
				CommonProxy.postPlayerEnterArea(player, area);
			} else if (!inside && areasIn.remove(area)) {
				CommonProxy.postPlayerLeaveArea(player, area);
			}
		});
	}

	static void prePlaceStructure(ServerLevel serverLevel, ChunkPos chunkPos, ChunkPos chunkPos2) {
		ChunkPos.rangeClosed(chunkPos, chunkPos2).forEach(chunkPos3 -> {
			serverLevel.getChunkSource().addRegionTicket(LoquatPlacements.TICKET_TYPE, chunkPos3, 1, chunkPos3);
		});
		serverLevel.getChunkSource().tick(() -> true, false);
	}

	static void postPlaceStructure(ServerLevel serverLevel, ChunkPos chunkPos, ChunkPos chunkPos2) {
		ChunkPos.rangeClosed(chunkPos, chunkPos2).forEach(chunkPos3 -> {
			serverLevel.getChunkSource().removeRegionTicket(LoquatPlacements.TICKET_TYPE, chunkPos3, 1, chunkPos3);
		});
	}

	static void collideWithLoquatAreas(@Nullable Entity entity, AABB expanded, Consumer<VoxelShape> consumer) {		if (entity == null || entity.getType() != EntityType.PLAYER) {
			return;
		}
		RestrictInstance instance = RestrictInstance.of((Player) entity);
		if (instance.isEmpty()) {
			return;
		}
		AABB box = entity.getBoundingBox();
		MutableObject<RestrictInstance.RestrictBehavior> behavior = new MutableObject<>();
		Set<Area> enclosing = Sets.newHashSet();
		instance.areaStream().filter(area -> {
			return instance.isRestricted(area, RestrictInstance.RestrictBehavior.EXIT) && area.contains(box);
		}).forEach(area -> {
			enclosing.add(area);
			if (!area.contains(box.inflate(0.1))) {
				behavior.setValue(RestrictInstance.RestrictBehavior.EXIT);
			}
			area.getVoxelShape().ifPresent(shape -> consumer.accept(AreaShapes.inside(area, shape)));
		});
		instance.areaStream().filter(area -> {
			return !enclosing.contains(area) && instance.isRestricted(area, RestrictInstance.RestrictBehavior.ENTER) &&
					area.intersects(expanded);
		}).forEach(area -> {
			area.getVoxelShape().ifPresent(consumer);
			behavior.setValue(RestrictInstance.RestrictBehavior.ENTER);
		});
		if (behavior.getValue() != null) {
			CommonProxy.notifyRestriction((Player) entity, behavior.getValue());
		}
	}

	static boolean teleportServerPlayer(ServerPlayer player, LoquatServerPlayer loquatServerPlayer, double x, double y, double z) {
		RestrictInstance restrictInstance = RestrictInstance.of(player);
		if (restrictInstance.isEmpty()) {
			return false;
		}
		Vec3 pos = player.position();
		AABB expected = player.getBoundingBox().move(x - pos.x, y - pos.y, z - pos.z);
		if (restrictInstance.areaStream().filter(area -> {
			return restrictInstance.isRestricted(area, RestrictInstance.RestrictBehavior.EXIT) && area.contains(player.getBoundingBox());
		}).findFirst().map(area -> !area.contains(expected)).orElse(false)) {
			return true;
		}
		return restrictInstance.areaStream().anyMatch(area -> {
			return restrictInstance.isRestricted(area, RestrictInstance.RestrictBehavior.ENTER) &&
					!loquatServerPlayer.loquat$getAreasIn().contains(area) && area.intersects(expected);
		});
	}

	static void addDynamicProcessors(StructurePlaceSettings settings, RegistryAccess registryAccess, CompoundTag data, String key) {
		if (!data.contains(key)) {
			return;
		}
		ListTag list = data.getList(key, Tag.TAG_STRING);
		for (int i = 0; i < list.size(); i++) {
			String s = list.getString(i);
			ResourceLocation id = ResourceLocation.tryParse(s);
			StructureProcessorList processorList = id == null ? null : registryAccess.registryOrThrow(Registries.PROCESSOR_LIST).get(id);
			if (processorList == null) {
				// A typo in a script tree must not abort chunk generation.
				Loquat.LOGGER.warn("Unknown processor list {} in piece data {}, skipping", s, key);
				continue;
			}
			processorList.list().forEach(settings::addProcessor);
		}
	}

	static boolean checkServerPlayerRestriction(ServerPlayer player, LoquatServerPlayer loquatServerPlayer) {
		if (player.isSpectator()) {
			return false;
		}
		RestrictInstance restrictInstance = RestrictInstance.of(player);
		if (restrictInstance.isEmpty()) {
			return false;
		}
		Vec3 pos = player.position();
		Vec3 lastPos = Objects.requireNonNull(loquatServerPlayer.loquat$getLastGoodPos());
		AABB lastBox = player.getBoundingBox().move(lastPos.x - pos.x, lastPos.y - pos.y, lastPos.z - pos.z);
		if (restrictInstance.areaStream().filter(area -> {
			return restrictInstance.isRestricted(area, RestrictInstance.RestrictBehavior.EXIT) && area.contains(lastBox);
		}).findFirst().map(area -> !area.contains(player.getBoundingBox())).orElse(false)) {
			return true;
		}
		return restrictInstance.areaStream().anyMatch(area -> {
			return restrictInstance.isRestricted(area, RestrictInstance.RestrictBehavior.ENTER) &&
					!loquatServerPlayer.loquat$getAreasIn().contains(area) && area.intersects(player.getBoundingBox());
		});
	}
}

final class AreaShapes {
	// areas are immutable once they are registered, so the inverted shape is computed once per area
	private static final Map<Area, VoxelShape> INSIDE = new WeakHashMap<>();

	private AreaShapes() {
	}

	static VoxelShape inside(Area area, VoxelShape shape) {
		synchronized (INSIDE) {
			VoxelShape inverted = INSIDE.get(area);
			if (inverted == null) {
				inverted = Shapes.join(shape, Shapes.INFINITY, BooleanOp.ONLY_SECOND);
				INSIDE.put(area, inverted);
			}
			return inverted;
		}
	}
}
