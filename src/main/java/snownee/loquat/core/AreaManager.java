package snownee.loquat.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.apache.commons.lang3.mutable.MutableInt;
import org.jetbrains.annotations.Nullable;

import com.google.common.collect.Maps;
import com.google.common.collect.Sets;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import lombok.Getter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import snownee.loquat.Loquat;
import snownee.loquat.LoquatRegistries;
import snownee.loquat.core.area.Area;
import snownee.loquat.core.area.Zone;
import snownee.loquat.duck.AreaManagerContainer;
import snownee.loquat.duck.LoquatServerPlayer;
import snownee.loquat.network.SOutlinesPacket;
import snownee.loquat.network.SSyncRestrictionPacket;

public class AreaManager extends SavedData {

	private final List<Area> areas = ObjectArrayList.of();
	private final Map<UUID, Area> map = Maps.newHashMap();
	@Getter
	private final Set<UUID> showOutlinePlayers = Sets.newHashSet();
	private final List<AreaEvent> events = ObjectArrayList.of();
	private final List<AreaEvent> pendingEvents = ObjectArrayList.of();
	private final Set<Object> boundsCache = Sets.newHashSet();
	private final Long2ObjectOpenHashMap<Set<Area>> chunkLookup = new Long2ObjectOpenHashMap<>();
	@Getter
	private final RestrictInstance fallbackRestriction = new RestrictInstance();
	private final Map<String, RestrictInstance> restrictions = Maps.newHashMap();
	private ServerLevel level;
	private boolean ticking;

	public AreaManager() {
		restrictions.put("*", fallbackRestriction);
	}

	public static AreaManager of(ServerLevel level) {
		AreaManagerContainer container = (AreaManagerContainer) level;
		AreaManager manager = container.loquat$getAreaManager();
		if (manager == null) {
			manager = level.getDataStorage().computeIfAbsent(AreaManager::load, AreaManager::new, Loquat.ID);
			manager.level = level;
			container.loquat$setAreaManager(manager);
		}
		return manager;
	}

	/**
	 * Applies a mutation on the server thread. Worldgen places structures on worker threads, where AreaManager (a
	 * SavedData built on plain collections, which also talks to players) must not be touched, so those writes are
	 * queued and applied by {@link #tick()} on the next level tick.
	 */
	public static void submit(ServerLevel level, Consumer<AreaManager> action) {
		if (level.getServer().isSameThread()) {
			action.accept(of(level));
		} else {
			((AreaManagerContainer) level).loquat$getPendingAreaWrites().add(action);
		}
	}

	public static AreaManager load(CompoundTag tag) {
		AreaManager manager = new AreaManager();
		loadAreas(tag.getList("Areas", Tag.TAG_COMPOUND), (area, data) -> manager.add(area));
		for (Tag t : tag.getList("Events", Tag.TAG_COMPOUND)) {
			try {
				AreaEvent event = AreaEvent.deserialize(manager, (CompoundTag) t);
				if (event != null) {
					manager.events.add(event);
				}
			} catch (Exception e) {
				Loquat.LOGGER.error("Failed to load area event", e);
			}
		}
		if (tag.contains("Restrictions", Tag.TAG_COMPOUND)) {
			CompoundTag restrictions = tag.getCompound("Restrictions");
			if (restrictions.contains("*")) {
				manager.fallbackRestriction.deserializeNBT(manager, restrictions.getList("*", Tag.TAG_COMPOUND));
			}
			for (String key : restrictions.getAllKeys()) {
				if (key.equals("*")) {
					continue;
				}
				RestrictInstance restrictInstance = manager.getOrCreateRestrictInstance(key);
				restrictInstance.deserializeNBT(manager, restrictions.getList(key, Tag.TAG_COMPOUND));
				manager.restrictions.put(key, restrictInstance);
			}
		}
		manager.setDirty(false);
		return manager;
	}

	public static ListTag saveAreas(Collection<Area> areas) {
		return saveAreas(areas, false, null);
	}

	@SuppressWarnings("rawtypes")
	public static ListTag saveAreas(Collection<Area> areas, boolean skipMetadata, @Nullable BiConsumer<Area, CompoundTag> consumer) {
		ListTag tag = new ListTag();
		for (Area area : areas) {
			CompoundTag data = new CompoundTag();
			if (!skipMetadata) {
				if (area.getUuid() != null) {
					data.putUUID("UUID", area.getUuid());
				}
				if (!area.getTags().isEmpty()) {
					data.put("Tags", area.getTags().stream().map(StringTag::valueOf).collect(ListTag::new, ListTag::add, ListTag::add));
				}
				if (!area.getZones().isEmpty()) {
					CompoundTag zones = new CompoundTag();
					area.getZones().forEach((name, zone) -> zones.put(name, zone.serialize(new CompoundTag())));
					data.put("Zones", zones);
				}
				if (area.getAttachedData() != null && !area.getAttachedData().isEmpty()) {
					data.put("Data", area.getAttachedData());
				}
			}
			data.putString("Type", LoquatRegistries.AREA.getKey(area.getType()).toString());
			((Area.Type) area.getType()).serialize(data, area);
			if (consumer != null) {
				consumer.accept(area, data);
			}
			tag.add(data);
		}
		return tag;
	}

	public static List<Area> loadAreas(ListTag tag) {
		List<Area> areas = new ArrayList<>(tag.size());
		loadAreas(tag, (area, data) -> areas.add(area));
		return areas;
	}

	public static void loadAreas(ListTag tag, BiConsumer<Area, CompoundTag> consumer) {
		for (int i = 0; i < tag.size(); i++) {
			try {
				CompoundTag data = tag.getCompound(i);
				if (!data.contains("Type", Tag.TAG_STRING)) {
					Loquat.LOGGER.error("Skipping area #{}: missing Type", i);
					continue;
				}
				ResourceLocation typeId = ResourceLocation.tryParse(data.getString("Type"));
				Area.Type<?> type = typeId == null ? null : LoquatRegistries.AREA.get(typeId);
				if (type == null) {
					Loquat.LOGGER.error("Skipping area #{}: unknown Type {}", i, data.getString("Type"));
					continue;
				}
				Area area = type.deserialize(data);
				if (data.contains("UUID")) {
					area.setUuid(data.getUUID("UUID"));
				}
				if (data.contains("Tags")) {
					ListTag tags = data.getList("Tags", Tag.TAG_STRING);
					for (int j = 0; j < tags.size(); j++) {
						area.getTags().add(tags.getString(j));
					}
				}
				if (data.contains("Zones")) {
					CompoundTag zones = data.getCompound("Zones");
					for (String name : zones.getAllKeys()) {
						area.getZones().put(name, Zone.deserialize(zones.getCompound(name)));
					}
				}
				if (data.contains("Data")) {
					area.setAttachedData(data.getCompound("Data"));
				}
				consumer.accept(area, data);
			} catch (Exception e) {
				Loquat.LOGGER.error("Skipping area #{}: failed to load", i, e);
			}
		}
	}

	public boolean add(Area area) {
		if (!addInternal(area)) {
			return false;
		}
		setChanged(List.of(area));
		return true;
	}

	/**
	 * Adds a whole structure at once so outline packets and the dirty flag are only handled once per piece batch.
	 */
	public void addAll(Collection<Area> areas) {
		List<Area> added = new ArrayList<>(areas.size());
		for (Area area : areas) {
			if (addInternal(area)) {
				added.add(area);
			}
		}
		if (!added.isEmpty()) {
			setChanged(added);
		}
	}

	private boolean addInternal(Area area) {
		Objects.requireNonNull(area.getUuid(), "Area UUID cannot be null");
		if (map.containsKey(area.getUuid())) {
			Loquat.LOGGER.warn("Skipping area with duplicated UUID: {}", area.getUuid());
			return false;
		}
		Object bounds = area.getBounds();
		if (boundsCache.contains(bounds)) {
			Loquat.LOGGER.warn("Skipping area with duplicated bounds: {}", area.getUuid());
			return false;
		}
		areas.add(area);
		map.put(area.getUuid(), area);
		boundsCache.add(bounds);
		area.getChunksIn().forEach(chunk -> {
			chunkLookup.computeIfAbsent(chunk, c -> Sets.newHashSet()).add(area);
		});
		return true;
	}

	public boolean contains(Area area) {
		return areas.contains(area);
	}

	public Area get(UUID uuid) {
		return map.get(uuid);
	}

	public Stream<Area> byTag(String tag) {
		return areas.stream().filter(a -> a.getTags().contains(tag));
	}

	public Stream<Area> byChunk(long chunkPos) {
		return chunkLookup.getOrDefault(chunkPos, Set.of()).stream();
	}

	public Stream<Area> byPosition(BlockPos pos) {
		return byChunk(ChunkPos.asLong(pos)).filter(a -> a.contains(pos));
	}

	public boolean remove(UUID uuid) {
		Area area = removeInternal(uuid);
		if (area == null) {
			return false;
		}
		showOutline(Long.MIN_VALUE, List.of(area));
		setDirty();
		return true;
	}

	@Nullable
	private Area removeInternal(UUID uuid) {
		Area area = map.remove(uuid);
		if (area == null) {
			return null;
		}
		areas.remove(area);
		events.removeIf(e -> {
			if (e.getArea() == area) {
				e.onRemoved();
				return true;
			}
			return false;
		});
		pendingEvents.removeIf(e -> {
			if (e.getArea() == area) {
				e.onRemoved();
				return true;
			}
			return false;
		});
		boolean notifyAll = fallbackRestriction.removeArea(area);
		Set<String> names = notifyAll ? null : Sets.newHashSet();
		restrictions.forEach((key, restriction) -> {
			if (restriction == fallbackRestriction) {
				return;
			}
			if (restriction.removeArea(area) && !notifyAll) {
				names.add(key);
			}
		});
		if (notifyAll) {
			level.getServer().getPlayerList().getPlayers().forEach(SSyncRestrictionPacket::sync);
		} else {
			for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
				if (names.contains(player.getScoreboardName())) {
					SSyncRestrictionPacket.sync(player);
				}
			}
		}
		boundsCache.remove(area.getBounds());
		area.getChunksIn().forEach(chunk -> {
			Set<Area> areas = chunkLookup.get(chunk);
			if (areas != null) {
				areas.remove(area);
				//				if (areas.isEmpty()) {
				//					chunkLookup.remove(chunk);
				//				}
			}
		});
		return area;
	}

	public boolean removeAllInside(AABB aabb) {
		return removeAllInside(aabb, null);
	}

	/**
	 * Removes areas fully inside {@code aabb}, optionally restricted to areas matching {@code filter}. Jigsaw pieces are
	 * placed once per chunk, so the caller scopes the stale-area cleanup to the chunk being placed; otherwise a later
	 * chunk would remove the areas an earlier chunk of the same piece just added.
	 */
	public boolean removeAllInside(AABB aabb, @Nullable Predicate<Area> filter) {
		// Only areas registered in the box's chunks can be fully inside it, so the scan stays proportional to the
		// number of nearby areas instead of the whole world.
		Set<Area> candidates = Sets.newHashSet();
		int minX = SectionPos.blockToSectionCoord(aabb.minX);
		int minZ = SectionPos.blockToSectionCoord(aabb.minZ);
		int maxX = SectionPos.blockToSectionCoord(aabb.maxX);
		int maxZ = SectionPos.blockToSectionCoord(aabb.maxZ);
		for (int x = minX; x <= maxX; x++) {
			for (int z = minZ; z <= maxZ; z++) {
				candidates.addAll(chunkLookup.getOrDefault(ChunkPos.asLong(x, z), Set.of()));
			}
		}
		List<Area> toRemove = new ArrayList<>();
		for (Area area : candidates) {
			if (area.inside(aabb) && (filter == null || filter.test(area))) {
				toRemove.add(area);
			}
		}
		if (toRemove.isEmpty()) {
			return false;
		}
		toRemove.forEach(area -> removeInternal(area.getUuid()));
		showOutline(Long.MIN_VALUE, toRemove);
		setDirty();
		return true;
	}

	public void showOutline(long duration, Collection<Area> areas) {
		if (level == null) {
			return;
		}
		showOutlinePlayers.stream().map(level::getEntity).filter(Objects::nonNull).forEach(player -> {
			SOutlinesPacket.outlines((ServerPlayer) player, duration, false, false, areas);
		});
	}

	public void setChanged(Collection<Area> areas) {
		setDirty();
		showOutline(Long.MAX_VALUE, areas);
	}

	@Override
	public CompoundTag save(CompoundTag tag) {
		tag.put("Areas", saveAreas(areas));
		ListTag eventList = new ListTag();
		for (AreaEvent event : events) {
			if (event.isFinished()) {
				continue;
			}
			eventList.add(event.serialize(new CompoundTag()));
		}
		tag.put("Events", eventList);
		CompoundTag restrictionsData = new CompoundTag();
		for (Map.Entry<String, RestrictInstance> entry : restrictions.entrySet()) {
			entry.getValue().serializeNBT(this).ifPresent($ -> restrictionsData.put(entry.getKey(), $));
		}
		tag.put("Restrictions", restrictionsData);
		return tag;
	}

	public List<Area> areas() {
		return Collections.unmodifiableList(areas);
	}

	public List<AreaEvent> events() {
		return Collections.unmodifiableList(events);
	}

	public void addEvent(AreaEvent event) {
		if (!contains(event.getArea())) {
			Loquat.LOGGER.warn("Attempted to add event for non-existent area: {}", event.getArea());
			return;
		}
		if (ticking) {
			pendingEvents.add(event);
			return;
		}
		events.add(event);
		setDirty();
	}

	public void tick() {
		Queue<Consumer<AreaManager>> pendingWrites = ((AreaManagerContainer) level).loquat$getPendingAreaWrites();
		Consumer<AreaManager> write;
		while ((write = pendingWrites.poll()) != null) {
			try {
				write.accept(this);
			} catch (Exception e) {
				Loquat.LOGGER.error("Failed to apply a queued area write", e);
			}
		}
		ticking = true;
		events.removeIf(event -> {
			boolean remove;
			try {
				event.tick(level);
				++event.ticksExisted;
				remove = event.isFinished();
			} catch (Exception e) {
				Loquat.LOGGER.error("Failed to tick area event", e);
				remove = true;
			}
			if (remove) {
				event.onRemoved();
			}
			return remove;
		});
		ticking = false;
		if (!pendingEvents.isEmpty()) {
			events.addAll(pendingEvents);
			pendingEvents.clear();
			setDirty();
		}
	}

	public void onPlayerAdded(ServerPlayer player) {
		((LoquatServerPlayer) player).loquat$reset();
		boolean showOutline = showOutlinePlayers.contains(player.getUUID());
		SOutlinesPacket.outlines(player, Long.MAX_VALUE, true, false, showOutline ? areas : List.of());
		SSyncRestrictionPacket.sync(player);
	}

	@Nullable
	public RestrictInstance getRestrictInstance(String playerName) {
		return restrictions.get(playerName);
	}

	public RestrictInstance getOrCreateRestrictInstance(String playerName) {
		return restrictions.computeIfAbsent(playerName, $ -> {
			RestrictInstance restrictInstance = new RestrictInstance();
			restrictInstance.setFallback(fallbackRestriction);
			return restrictInstance;
		});
	}

	public int clearEvents(Collection<? extends Area> areas) {
		MutableInt count = new MutableInt();
		Set<Area> set = Set.copyOf(areas);
		events.removeIf(event -> {
			if (set.contains(event.getArea())) {
				event.onRemoved();
				count.increment();
				return true;
			}
			return false;
		});
		pendingEvents.removeIf(event -> {
			if (set.contains(event.getArea())) {
				event.onRemoved();
				count.increment();
				return true;
			}
			return false;
		});
		if (count.intValue() > 0) {
			setDirty();
		}
		return count.intValue();
	}

	public int clearRestrictions(Collection<? extends Area> areas) {
		int count = 0;
		for (Area area : areas) {
			for (RestrictInstance restrictInstance : restrictions.values()) {
				if (restrictInstance.removeArea(area)) {
					count++;
				}
			}
			if (fallbackRestriction.removeArea(area)) {
				count++;
			}
		}
		if (count > 0) {
			setDirty();
		}
		return count;
	}
}
