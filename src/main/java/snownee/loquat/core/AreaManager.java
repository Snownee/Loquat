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
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.apache.commons.lang3.mutable.MutableInt;
import org.jetbrains.annotations.Nullable;

import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import com.mojang.serialization.Codec;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongCollection;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import lombok.Getter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.AABB;
import snownee.loquat.Loquat;
import snownee.loquat.LoquatRegistries;
import snownee.loquat.core.area.Area;
import snownee.loquat.core.area.Zone;
import snownee.loquat.duck.AreaManagerContainer;
import snownee.loquat.duck.LoquatServerPlayer;
import snownee.loquat.mixin.SavedDataStorageAccess;
import snownee.loquat.network.SOutlinesPacket;
import snownee.loquat.network.SSyncRestrictionPacket;

public class AreaManager extends SavedData {

	private static final Codec<AreaManager> CODEC = CompoundTag.CODEC.xmap(AreaManager::load, manager -> manager.save(new CompoundTag()));
	public static final SavedDataType<AreaManager> TYPE = new SavedDataType<AreaManager>(Loquat.id("manager"), AreaManager::new, CODEC);

	private final List<Entry> entries = ObjectArrayList.of();
	private final Map<UUID, Entry> byUuid = Maps.newHashMap();
	@Getter
	private final Set<UUID> showOutlinePlayers = Sets.newHashSet();
	private final List<AreaEvent> events = ObjectArrayList.of();
	private final List<AreaEvent> pendingEvents = ObjectArrayList.of();
	private final Set<Object> boundsCache = Sets.newHashSet();
	private final Long2ObjectOpenHashMap<Set<Entry>> chunkLookup = new Long2ObjectOpenHashMap<>();
	private final AreaSpatialIndex<Entry> spatialIndex = new AreaSpatialIndex<>(entry -> entry.roughAABB);
	private final List<Entry> candidateEntries = new ArrayList<>();
	private final Set<Entry> candidateEntrySet = Sets.newHashSet();
	@Getter
	private final RestrictInstance fallbackRestriction = new RestrictInstance();
	private final Map<String, RestrictInstance> restrictions = Maps.newHashMap();
	private ServerLevel level;
	private boolean ticking;
	private long revision;

	public AreaManager() {
		restrictions.put("*", fallbackRestriction);
	}

	public static AreaManager of(ServerLevel level) {
		AreaManagerContainer container = (AreaManagerContainer) level;
		AreaManager manager = container.loquat$getAreaManager();
		if (manager == null) {
			manager = level.getDataStorage().computeIfAbsent(TYPE);
			if (manager.entries.isEmpty()) {
				AreaManager legacy = loadLegacy(level);
				if (legacy != null) {
					level.getDataStorage().set(TYPE, legacy);
					manager = legacy;
				}
			}
			container.loquat$setAreaManager(manager);
		}
		manager.level = level;
		return manager;
	}

	@Nullable
	private static AreaManager loadLegacy(ServerLevel level) {
		Path legacyPath = ((SavedDataStorageAccess) level.getDataStorage()).loquat$getDataFolder().resolve("loquat.dat");
		if (!Files.isRegularFile(legacyPath)) {
			return null;
		}
		try {
			CompoundTag tag = NbtIo.readCompressed(legacyPath, NbtAccounter.unlimitedHeap());
			AreaManager manager = load(tag);
			Files.move(legacyPath, legacyPath.resolveSibling("loquat.dat.migrated"), StandardCopyOption.REPLACE_EXISTING);
			Loquat.LOGGER.info("Migrated legacy area data from {}", legacyPath);
			return manager;
		} catch (Exception e) {
			Loquat.LOGGER.error("Failed to migrate legacy area data from {}", legacyPath, e);
			return null;
		}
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
		ListTag areaList = tag.getListOrEmpty("Areas");
		for (int i = 0; i < areaList.size(); i++) {
			try {
				CompoundTag data = areaList.getCompoundOrEmpty(i);
				Area.Type<?> type = getAreaType(data);
				if (!data.contains("UUID")) {
					Loquat.LOGGER.error("Skipping area #{}: missing UUID", i);
					continue;
				}
				UUID uuid = data.read("UUID", UUIDUtil.CODEC).orElseThrow();
				Area.Type.Meta meta = type.meta(data);
				manager.addEntry(new Entry(uuid, meta.bounds(), meta.chunksIn(), meta.roughAABB(), data));
			} catch (AreaLoadException e) {
				Loquat.LOGGER.error("Skipping area #{}: {}", i, e.getMessage());
			} catch (Exception e) {
				Loquat.LOGGER.error("Skipping area #{}: failed to load", i, e);
			}
		}
		for (Tag t : tag.getListOrEmpty("Events")) {
			try {
				AreaEvent event = AreaEvent.deserialize(manager, (CompoundTag) t);
				if (event != null) {
					manager.events.add(event);
				}
			} catch (Exception e) {
				Loquat.LOGGER.error("Failed to load area event", e);
			}
		}
		if (tag.contains("Restrictions")) {
			CompoundTag restrictions = tag.getCompoundOrEmpty("Restrictions");
			if (restrictions.contains("*")) {
				manager.fallbackRestriction.deserializeNBT(manager, restrictions.getListOrEmpty("*"));
			}
			for (String key : restrictions.keySet()) {
				if (key.equals("*")) {
					continue;
				}
				RestrictInstance restrictInstance = manager.getOrCreateRestrictInstance(key);
				restrictInstance.deserializeNBT(manager, restrictions.getListOrEmpty(key));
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
			tag.add(saveArea(area, skipMetadata, consumer));
		}
		return tag;
	}

	@SuppressWarnings("rawtypes")
	private static CompoundTag saveArea(Area area, boolean skipMetadata, @Nullable BiConsumer<Area, CompoundTag> consumer) {
		CompoundTag data = new CompoundTag();
		if (!skipMetadata) {
			if (area.getUuid() != null) {
				data.store("UUID", UUIDUtil.CODEC, area.getUuid());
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
		return data;
	}

	public static List<Area> loadAreas(ListTag tag) {
		List<Area> areas = new ArrayList<>(tag.size());
		loadAreas(tag, (area, data) -> areas.add(area));
		return areas;
	}

	public static void loadAreas(ListTag tag, BiConsumer<Area, CompoundTag> consumer) {
		for (int i = 0; i < tag.size(); i++) {
			try {
				CompoundTag data = tag.getCompoundOrEmpty(i);
				Area area = loadArea(data);
				consumer.accept(area, data);
			} catch (AreaLoadException e) {
				Loquat.LOGGER.error("Skipping area #{}: {}", i, e.getMessage());
			} catch (Exception e) {
				Loquat.LOGGER.error("Skipping area #{}: failed to load", i, e);
			}
		}
	}

	private static Area.Type<?> getAreaType(CompoundTag data) {
		if (!(data.get("Type") instanceof StringTag)) {
			throw new AreaLoadException("missing Type");
		}
		String typeString = data.getStringOr("Type", "");
		Identifier typeId = Identifier.tryParse(typeString);
		Area.Type<?> type = typeId == null ? null : LoquatRegistries.AREA.getValue(typeId);
		if (type == null) {
			throw new AreaLoadException("unknown Type " + typeString);
		}
		return type;
	}

	private static Area loadArea(CompoundTag data) {
		Area area = getAreaType(data).deserialize(data);
		if (data.contains("UUID")) {
			area.setUuid(data.read("UUID", UUIDUtil.CODEC).orElseThrow());
		}
		if (data.contains("Tags")) {
			ListTag tags = data.getListOrEmpty("Tags");
			for (int j = 0; j < tags.size(); j++) {
				area.getTags().add(tags.getStringOr(j, ""));
			}
		}
		if (data.contains("Zones")) {
			CompoundTag zones = data.getCompoundOrEmpty("Zones");
			for (String name : zones.keySet()) {
				area.getZones().put(name, Zone.deserialize(zones.getCompoundOrEmpty(name)));
			}
		}
		if (data.contains("Data")) {
			area.setAttachedData(data.getCompoundOrEmpty("Data"));
		}
		return area;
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
		return addEntry(new Entry(area));
	}

	private boolean addEntry(Entry entry) {
		if (byUuid.containsKey(entry.uuid)) {
			Loquat.LOGGER.warn("Skipping area with duplicated UUID: {}", entry.uuid);
			return false;
		}
		if (boundsCache.contains(entry.bounds)) {
			Loquat.LOGGER.warn("Skipping area with duplicated bounds: {}", entry.uuid);
			return false;
		}
		entries.add(entry);
		byUuid.put(entry.uuid, entry);
		boundsCache.add(entry.bounds);
		entry.chunksIn.forEach(chunk -> {
			chunkLookup.computeIfAbsent(chunk, c -> Sets.newHashSet()).add(entry);
		});
		spatialIndex.add(entry);
		revision++;
		return true;
	}

	public boolean contains(Area area) {
		UUID uuid = area.getUuid();
		if (uuid == null) {
			return false;
		}
		Entry entry = byUuid.get(uuid);
		return entry != null && entry.area == area;
	}

	public Area get(UUID uuid) {
		Entry entry = byUuid.get(uuid);
		return entry == null ? null : ensureLoaded(entry);
	}

	public Stream<Area> byTag(String tag) {
		return new ArrayList<>(entries).stream()
				.filter(entry -> hasTag(entry, tag))
				.map(this::ensureLoaded)
				.filter(Objects::nonNull);
	}

	private static boolean hasTag(Entry entry, String tag) {
		if (entry.area != null) {
			return entry.area.getTags().contains(tag);
		}
		ListTag tags = entry.rawTag.getListOrEmpty("Tags");
		for (int i = 0; i < tags.size(); i++) {
			if (tags.getStringOr(i, "").equals(tag)) {
				return true;
			}
		}
		return false;
	}

	public Stream<Area> byChunk(long chunkPos) {
		return new ArrayList<>(chunkLookup.getOrDefault(chunkPos, Set.of())).stream()
				.map(this::ensureLoaded)
				.filter(Objects::nonNull);
	}

	public long getRevision() {
		return revision;
	}

	/**
	 * Collects each area whose rough bounds intersect {@code aabb} once. The caller's buffers are cleared and reused
	 * to avoid per-tick allocations in the player area tracker. Failed lazy loads are detached only after the chunk
	 * traversal, so the index is never modified while it is being iterated.
	 */
	public void collectCandidateAreas(AABB aabb, List<Area> out, Set<Area> seen) {
		out.clear();
		seen.clear();
		List<Entry> failed = null;
		spatialIndex.query(aabb, candidateEntries, candidateEntrySet);
		for (int i = 0; i < candidateEntries.size(); i++) {
			Entry entry = candidateEntries.get(i);
			Area area = loadEntry(entry);
			if (area == null) {
				if (entry.loadFailed && !entry.detachPending) {
					entry.detachPending = true;
					if (failed == null) {
						failed = new ArrayList<>();
					}
					failed.add(entry);
				}
				continue;
			}
			if (seen.add(area)) {
				out.add(area);
			}
		}
		candidateEntries.clear();
		candidateEntrySet.clear();
		if (failed != null) {
			for (Entry entry : failed) {
				detach(entry);
			}
		}
	}

	public Stream<Area> byPosition(BlockPos pos) {
		return byChunk(ChunkPos.pack(pos)).filter(area -> area.contains(pos));
	}

	/**
	 * Candidate query that also includes areas touching the query boundary; callers apply their own exact filter.
	 */
	public Stream<Area> byAABB(AABB aabb) {
		List<Area> areas = new ArrayList<>();
		collectCandidateAreas(aabb, areas, Sets.newHashSet());
		return areas.stream();
	}

	@Nullable
	private Area ensureLoaded(Entry entry) {
		Area area = loadEntry(entry);
		if (area == null && entry.loadFailed) {
			detach(entry);
		}
		return area;
	}

	@Nullable
	private Area loadEntry(Entry entry) {
		if (entry.area != null) {
			return entry.area;
		}
		if (entry.loadFailed) {
			return null;
		}
		try {
			Area area = loadArea(entry.rawTag);
			entry.area = area;
			entry.rawTag = null;
			return area;
		} catch (Exception e) {
			Loquat.LOGGER.error("Failed to load area with UUID {}", entry.uuid, e);
			entry.loadFailed = true;
			return null;
		}
	}

	private void detach(Entry entry) {
		entries.remove(entry);
		byUuid.remove(entry.uuid);
		boundsCache.remove(entry.bounds);
		entry.chunksIn.forEach(chunk -> {
			Set<Entry> entriesAtChunk = chunkLookup.get(chunk);
			if (entriesAtChunk != null) {
				entriesAtChunk.remove(entry);
			}
		});
		spatialIndex.remove(entry);
		revision++;
	}

	public boolean remove(UUID uuid) {
		Entry entry = removeInternal(uuid);
		if (entry == null) {
			return false;
		}
		if (entry.area != null) {
			showOutline(Long.MIN_VALUE, List.of(entry.area));
		}
		setDirty();
		return true;
	}

	@Nullable
	private Entry removeInternal(UUID uuid) {
		Entry entry = byUuid.remove(uuid);
		if (entry == null) {
			return null;
		}
		entries.remove(entry);
		Area area = entry.area;
		if (area != null) {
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
		}
		boundsCache.remove(entry.bounds);
		entry.chunksIn.forEach(chunk -> {
			Set<Entry> entriesAtChunk = chunkLookup.get(chunk);
			if (entriesAtChunk != null) {
				entriesAtChunk.remove(entry);
				//				if (entriesAtChunk.isEmpty()) {
				//					chunkLookup.remove(chunk);
				//				}
			}
		});
		spatialIndex.remove(entry);
		revision++;
		return entry;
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
		Set<Entry> candidates = Sets.newHashSet();
		int minX = SectionPos.blockToSectionCoord(aabb.minX);
		int minZ = SectionPos.blockToSectionCoord(aabb.minZ);
		int maxX = SectionPos.blockToSectionCoord(aabb.maxX);
		int maxZ = SectionPos.blockToSectionCoord(aabb.maxZ);
		for (int x = minX; x <= maxX; x++) {
			for (int z = minZ; z <= maxZ; z++) {
				candidates.addAll(chunkLookup.getOrDefault(ChunkPos.pack(x, z), Set.of()));
			}
		}
		List<Area> toRemove = new ArrayList<>();
		for (Entry entry : candidates) {
			Area area = ensureLoaded(entry);
			if (area != null && area.inside(aabb) && (filter == null || filter.test(area))) {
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

	public CompoundTag save(CompoundTag tag) {
		ListTag areaList = new ListTag();
		for (Entry entry : entries) {
			if (entry.area != null) {
				areaList.add(saveArea(entry.area, false, null));
			} else {
				areaList.add(entry.rawTag);
			}
		}
		tag.put("Areas", areaList);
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
		List<Area> loaded = new ArrayList<>(entries.size());
		for (Entry entry : new ArrayList<>(entries)) {
			Area area = ensureLoaded(entry);
			if (area != null) {
				loaded.add(area);
			}
		}
		return Collections.unmodifiableList(loaded);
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
		SOutlinesPacket.outlines(player, Long.MAX_VALUE, true, false, showOutline ? areas() : List.of());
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

	private static final class Entry {
		private final UUID uuid;
		private final Object bounds;
		private final LongCollection chunksIn;
		private final AABB roughAABB;
		@Nullable
		private CompoundTag rawTag;
		@Nullable
		private Area area;
		private boolean loadFailed;
		private boolean detachPending;

		private Entry(Area area) {
			this.uuid = area.getUuid();
			this.bounds = area.getBounds();
			this.chunksIn = area.getChunksIn();
			this.roughAABB = area.getRoughAABB();
			this.rawTag = null;
			this.area = area;
		}

		private Entry(UUID uuid, Object bounds, LongCollection chunksIn, AABB roughAABB, CompoundTag rawTag) {
			this.uuid = uuid;
			this.bounds = bounds;
			this.chunksIn = chunksIn;
			this.roughAABB = roughAABB;
			this.rawTag = rawTag;
			this.area = null;
		}
	}

	private static final class AreaLoadException extends RuntimeException {
		private AreaLoadException(String message) {
			super(message);
		}
	}
}
