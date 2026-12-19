package snownee.loquat.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.apache.commons.lang3.mutable.MutableInt;
import org.jetbrains.annotations.Nullable;

import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;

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
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.AABB;
import snownee.loquat.Loquat;
import snownee.loquat.LoquatConfig;
import snownee.loquat.core.area.Area;
import snownee.loquat.duck.AreaManagerContainer;
import snownee.loquat.duck.LoquatServerPlayer;
import snownee.loquat.mixin.SavedDataStorageAccess;
import snownee.loquat.network.SOutlineEchoPacket;
import snownee.loquat.network.SOutlinesPacket;
import snownee.loquat.network.SOutlineModePacket;
import snownee.loquat.network.SSyncRestrictionPacket;
import snownee.loquat.util.CommonProxy;

public class AreaManager extends SavedData {

	public static final Codec<AreaManager> CODEC = CompoundTag.CODEC.comapFlatMap(
			tag -> DataResult.success(load(tag)),
			manager -> manager.save(new CompoundTag()));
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
	@Nullable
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
				UUID uuid = UUIDUtil.CODEC.fieldOf("UUID").codec().parse(NbtOps.INSTANCE, data)
						.getOrThrow(AreaLoadException::new);
				Area.Type.Meta meta = type.metaCodec().codec().parse(NbtOps.INSTANCE, data)
						.getOrThrow(AreaLoadException::new);
				manager.addEntry(new Entry(uuid, meta.bounds(), meta.chunksIn(), meta.roughAABB(), data));
			} catch (AreaLoadException e) {
				Loquat.LOGGER.error("Skipping area #{}: {}", i, e.getMessage());
			} catch (Exception e) {
				Loquat.LOGGER.error("Skipping area #{}: failed to load", i, e);
			}
		}
		ListTag eventList = tag.getListOrEmpty("Events");
		MapCodec<AreaEvent> eventCodec = AreaEvent.mapCodec(manager);
		for (int i = 0; i < eventList.size(); i++) {
			try {
				CompoundTag data = eventList.getCompoundOrEmpty(i);
				AreaEvent event = eventCodec.codec().parse(NbtOps.INSTANCE, data).getOrThrow(AreaLoadException::new);
				manager.events.add(event);
			} catch (Exception e) {
				Loquat.LOGGER.error("Failed to load area event", e);
			}
		}
		if (tag.contains("Restrictions")) {
			CompoundTag restrictions = tag.getCompoundOrEmpty("Restrictions");
			for (String key : restrictions.keySet()) {
				ListTag list = restrictions.getListOrEmpty(key);
				List<RestrictInstance.Rule> rules = new ArrayList<>();
				for (Tag raw : list) {
					if (!(raw instanceof CompoundTag ruleTag)) {
						Loquat.LOGGER.error("Skipping invalid restriction rule in {}", key);
						continue;
					}
					RestrictInstance.Rule.CODEC.parse(NbtOps.INSTANCE, ruleTag)
							.resultOrPartial(msg -> Loquat.LOGGER.error("Skipping invalid restriction rule in {}: {}", key, msg))
							.ifPresent(rules::add);
				}
				if (key.equals("*")) {
					manager.fallbackRestriction.applyRules(rules, manager);
				} else {
					manager.getOrCreateRestrictInstance(key).applyRules(rules, manager);
				}
			}
		}
		manager.setDirty(false);
		return manager;
	}

	public static ListTag saveAreas(Collection<Area> areas) {
		ListTag tag = new ListTag();
		for (Area area : areas) {
			tag.add(Area.CODEC.encodeStart(NbtOps.INSTANCE, area).getOrThrow(IllegalStateException::new));
		}
		return tag;
	}

	public static List<Area> loadAreas(ListTag tag) {
		List<Area> areas = new ArrayList<>(tag.size());
		for (int i = 0; i < tag.size(); i++) {
			try {
				CompoundTag data = tag.getCompoundOrEmpty(i);
				areas.add(Area.CODEC.parse(NbtOps.INSTANCE, data).getOrThrow(AreaLoadException::new));
			} catch (AreaLoadException e) {
				Loquat.LOGGER.error("Skipping area #{}: {}", i, e.getMessage());
			} catch (Exception e) {
				Loquat.LOGGER.error("Skipping area #{}: failed to load", i, e);
			}
		}
		return areas;
	}

	private static Area.Type<?> getAreaType(CompoundTag data) {
		return Area.TYPE_CODEC.fieldOf("Type").codec().parse(NbtOps.INSTANCE, data)
				.getOrThrow(AreaLoadException::new);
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
		Entry entry = byUuid.get(area.getUuid());
		return entry != null && entry.area == area;
	}

	@Nullable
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
		ListTag tags = Objects.requireNonNull(entry.rawTag, "Unloaded area is missing raw data").getListOrEmpty("Tags");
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
			Area area = Area.CODEC.parse(NbtOps.INSTANCE, entry.rawTag).getOrThrow(IllegalArgumentException::new);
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
			entriesAtChunk.remove(entry);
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
		ServerLevel level = Objects.requireNonNull(this.level, "AreaManager is not bound to a level");
		entries.remove(entry);
		Area area = entry.area;
		if (area != null) {
			events.removeIf(e -> {
				if (e.getArea() == area) {
					removeEvent(e, AreaEvent.RemoveReason.AREA_REMOVED);
					return true;
				}
				return false;
			});
			pendingEvents.removeIf(e -> {
				if (e.getArea() == area) {
					removeEvent(e, AreaEvent.RemoveReason.AREA_REMOVED);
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
			entriesAtChunk.remove(entry);
			//				if (entriesAtChunk.isEmpty()) {
			//					chunkLookup.remove(chunk);
			//				}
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

	public void showOutlineEcho(Collection<? extends Area> areas) {
		if (level == null) {
			return;
		}
		List<ServerPlayer> players = new ArrayList<>(showOutlinePlayers.size());
		for (UUID uuid : showOutlinePlayers) {
			if (level.getEntity(uuid) instanceof ServerPlayer player) {
				players.add(player);
			}
		}
		SOutlineEchoPacket.play(players, areas, SOutlineEchoPacket.DEFAULT_DURATION);
	}

	public void setChanged(Collection<Area> areas) {
		setDirty();
		showOutline(Long.MAX_VALUE, areas);
	}

	public CompoundTag save(CompoundTag tag) {
		ListTag areaList = new ListTag();
		for (Entry entry : entries) {
			if (entry.area != null) {
				areaList.add(Area.CODEC.encodeStart(NbtOps.INSTANCE, entry.area).getOrThrow(IllegalStateException::new));
			} else {
				areaList.add(Objects.requireNonNull(entry.rawTag, "Unloaded area is missing raw data"));
			}
		}
		tag.put("Areas", areaList);
		ListTag eventList = new ListTag();
		MapCodec<AreaEvent> eventCodec = AreaEvent.mapCodec(this);
		for (AreaEvent event : events) {
			if (event.isFinished()) {
				continue;
			}
			eventList.add(eventCodec.codec().encodeStart(NbtOps.INSTANCE, event).getOrThrow(IllegalStateException::new));
		}
		tag.put("Events", eventList);
		CompoundTag restrictionsData = new CompoundTag();
		for (Map.Entry<String, RestrictInstance> entry : restrictions.entrySet()) {
			List<RestrictInstance.Rule> rules = entry.getValue().rulesToSerialize();
			if (!rules.isEmpty()) {
				restrictionsData.put(entry.getKey(), RestrictInstance.Rule.LIST_CODEC.encodeStart(NbtOps.INSTANCE, rules)
						.getOrThrow(IllegalStateException::new));
			}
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

	public List<AreaEvent> activeEvents() {
		if (pendingEvents.isEmpty()) {
			return events();
		}
		List<AreaEvent> all = new ArrayList<>(events.size() + pendingEvents.size());
		all.addAll(events);
		all.addAll(pendingEvents);
		return all;
	}

	public boolean stopEvent(UUID eventId) {
		for (Iterator<AreaEvent> it = events.iterator(); it.hasNext(); ) {
			AreaEvent event = it.next();
			if (event.getId().equals(eventId)) {
				it.remove();
				removeEvent(event, AreaEvent.RemoveReason.STOPPED);
				setDirty();
				return true;
			}
		}
		for (Iterator<AreaEvent> it = pendingEvents.iterator(); it.hasNext(); ) {
			AreaEvent event = it.next();
			if (event.getId().equals(eventId)) {
				it.remove();
				removeEvent(event, AreaEvent.RemoveReason.STOPPED);
				return true;
			}
		}
		return false;
	}

	public void addEvent(AreaEvent event) {
		if (!contains(event.getArea())) {
			Loquat.LOGGER.warn("Attempted to add event for non-existent area: {}", event.getArea());
			return;
		}
		showOutlineEcho(List.of(event.getArea()));
		if (ticking) {
			pendingEvents.add(event);
			return;
		}
		events.add(event);
		setDirty();
	}

	public void tick() {
		ServerLevel level = Objects.requireNonNull(this.level, "AreaManager is not bound to a level");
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
		List<AreaEvent> expired = new ArrayList<>();
		try {
			events.removeIf(event -> {
				AreaEvent.RemoveReason reason = null;
				try {
					boolean hasNearbyPlayer = event.getExpireTicks() > 0 && hasNearbyPlayer(level, event.getArea());
					if (event.tickExpiration(hasNearbyPlayer)) {
						reason = AreaEvent.RemoveReason.EXPIRED;
					} else {
						event.tick(level);
						++event.ticksExisted;
						if (event.isFinished()) {
							reason = AreaEvent.RemoveReason.FINISHED;
						}
					}
				} catch (Exception e) {
					Loquat.LOGGER.error("Failed to tick area event", e);
					reason = AreaEvent.RemoveReason.ERROR;
				}
				if (reason == null) {
					return false;
				}
				removeEvent(event, reason);
				if (reason == AreaEvent.RemoveReason.EXPIRED) {
					expired.add(event);
				}
				return true;
			});
			for (AreaEvent event : expired) {
				try {
					CommonProxy.postAreaEventExpired(level, event);
				} catch (Exception e) {
					Loquat.LOGGER.error("Failed to notify area event expiration listeners", e);
				}
			}
		} finally {
			ticking = false;
		}
		if (!pendingEvents.isEmpty()) {
			events.addAll(pendingEvents);
			pendingEvents.clear();
			setDirty();
		}
	}

	private static boolean hasNearbyPlayer(ServerLevel level, Area area) {
		int range = LoquatConfig.nearbyRange;
		double rangeSq = (double) range * range;
		AABB searchBox = area.getRoughAABB().inflate(range);
		for (ServerPlayer player : level.players()) {
			if (searchBox.intersects(player.getBoundingBox()) && area.distanceToSqr(player.position()) <= rangeSq) {
				return true;
			}
		}
		return false;
	}

	private static void removeEvent(AreaEvent event, AreaEvent.RemoveReason reason) {
		event.markRemoved(reason);
		try {
			event.onRemoved();
		} catch (Exception e) {
			Loquat.LOGGER.error("Failed to run onRemoved for area event of area {}", event.getArea().getUuid(), e);
		}
	}

	public void onPlayerAdded(ServerPlayer player) {
		((LoquatServerPlayer) player).loquat$reset();
		boolean showOutline = showOutlinePlayers.contains(player.getUUID());
		SOutlineModePacket.sync(player, showOutline);
		SOutlinesPacket.outlines(player, Long.MAX_VALUE, true, false, showOutline ? areas() : List.of());
		SSyncRestrictionPacket.sync(player);
	}

	@Nullable
	public RestrictInstance getRestrictInstance(String playerName) {
		return restrictions.get(playerName);
	}

	public Map<String, RestrictInstance> getRestrictionInstances() {
		return Collections.unmodifiableMap(restrictions);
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
				removeEvent(event, AreaEvent.RemoveReason.CLEARED);
				count.increment();
				return true;
			}
			return false;
		});
		pendingEvents.removeIf(event -> {
			if (set.contains(event.getArea())) {
				removeEvent(event, AreaEvent.RemoveReason.CLEARED);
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
