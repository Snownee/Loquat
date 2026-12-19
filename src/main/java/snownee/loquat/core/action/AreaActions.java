package snownee.loquat.core.action;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import snownee.loquat.Loquat;
import snownee.loquat.LoquatRegistries;
import snownee.loquat.core.AreaEvent;
import snownee.loquat.core.AreaManager;
import snownee.loquat.core.RestrictInstance;
import snownee.loquat.core.area.AABBArea;
import snownee.loquat.core.area.Area;
import snownee.loquat.core.area.AreaCommandConfig;
import snownee.loquat.core.area.AreaCommandGroup;
import snownee.loquat.core.command.AreaCommandRunner;
import snownee.loquat.core.select.SelectionManager;
import snownee.loquat.gui.AreaGuiAction;
import snownee.loquat.gui.AreaGuiResult;
import snownee.loquat.gui.AreaGuiState;
import snownee.loquat.network.SOutlineModePacket;
import snownee.loquat.network.SOutlinesPacket;
import snownee.loquat.network.SSyncRestrictionPacket;
import snownee.loquat.network.SSyncSelectionPacket;
import snownee.loquat.program.PlaceProgram;
import snownee.loquat.spawner.LycheeCompat;
import snownee.loquat.spawner.SpawnMobAreaEvent;
import snownee.loquat.spawner.Spawner;
import snownee.loquat.util.LoquatUtil;

public final class AreaActions {
	private static final int MAX_RESTRICTION_FLAGS = 15;

	private AreaActions() {
	}

	public static AreaGuiState snapshot(ServerPlayer player) {
		ServerLevel level = player.serverLevel();
		AreaManager manager = AreaManager.of(level);
		List<Area> selected = SelectionManager.of(player).getSelectedAreas(level).toList();
		Map<UUID, Map<String, Integer>> explicitRestrictions = collectExplicitRestrictions(manager);
		Map<UUID, List<AreaGuiState.EventEntry>> eventsByArea = new HashMap<>();
		for (AreaEvent event : manager.activeEvents()) {
			eventsByArea.computeIfAbsent(event.getArea().getUuid(), $ -> new ArrayList<>()).add(eventEntry(event));
		}
		List<AreaGuiState.AreaEntry> entries = new ArrayList<>();
		Set<UUID> selectedIds = new HashSet<>();
		for (Area area : selected) {
			selectedIds.add(area.getUuid());
			entries.add(entry(
					manager,
					area,
					explicitRestrictions.get(area.getUuid()),
					true,
					eventsByArea.getOrDefault(area.getUuid(), List.of())));
		}
		for (Area area : manager.areas()) {
			if (selectedIds.add(area.getUuid())) {
				entries.add(entry(
						manager,
						area,
						explicitRestrictions.get(area.getUuid()),
						false,
						eventsByArea.getOrDefault(area.getUuid(), List.of())));
			}
		}
		boolean spawnAvailable = Loquat.hasLychee;
		List<ResourceLocation> spawners = spawnAvailable ? List.copyOf(LycheeCompat.SPAWNERS.ids()) : List.of();
		List<ResourceLocation> difficulties = spawnAvailable ? List.copyOf(LycheeCompat.DIFFICULTIES.ids()) : List.of();
		List<String> onlinePlayers = List.copyOf(level.getServer()
				.getPlayerList()
				.getPlayers()
				.stream()
				.map(ServerPlayer::getScoreboardName)
				.toList());
		return new AreaGuiState(
				manager.getRevision(),
				List.copyOf(entries),
				manager.getShowOutlinePlayers().contains(player.getUUID()),
				List.copyOf(PlaceProgram.LOADER.ids()),
				spawnAvailable,
				spawners,
				difficulties,
				onlinePlayers,
				player.getScoreboardName());
	}

	private static Map<UUID, Map<String, Integer>> collectExplicitRestrictions(AreaManager manager) {
		Map<UUID, Map<String, Integer>> result = new HashMap<>();
		for (Map.Entry<String, RestrictInstance> entry : manager.getRestrictionInstances().entrySet()) {
			String name = entry.getKey();
			if ("*".equals(name)) {
				continue;
			}
			for (RestrictInstance.Rule rule : entry.getValue().rulesToSerialize()) {
				if (rule.flags() != 0) {
					result.computeIfAbsent(rule.uuid(), $ -> new LinkedHashMap<>()).put(name, rule.flags());
				}
			}
		}
		return result;
	}

	private static AreaGuiState.AreaEntry entry(
			AreaManager manager,
			Area area,
			@Nullable Map<String, Integer> playerRestrictions,
			boolean selected,
			List<AreaGuiState.EventEntry> events) {
		List<AABB> boxes = area instanceof AABBArea boxArea ? List.copyOf(boxArea.getAabbs()) : List.of(area.getRoughAABB());
		List<String> tags = List.copyOf(area.getTags());
		Set<String> zones = Set.copyOf(area.getZones().keySet());
		int globalRestrictions = restrictionMask(manager.getFallbackRestriction(), area);
		Map<String, Integer> playerRestrictionsCopy = playerRestrictions == null ? Map.of() : Map.copyOf(playerRestrictions);
		return new AreaGuiState.AreaEntry(
				area.getUuid(),
				selected,
				area.getOutlineColor() == null ? -1 : area.getOutlineColor(),
				boxes,
				tags,
				zones,
				globalRestrictions,
				playerRestrictionsCopy,
				area.getAttachedData() != null,
				area.getCommandConfig(),
				List.copyOf(events));
	}

	private static AreaGuiState.EventEntry eventEntry(AreaEvent event) {
		ResourceLocation type = Objects.requireNonNull(
				LoquatRegistries.AREA_EVENT.getKey(event.getType()),
				"Unregistered area event type");
		ResourceLocation spawner = null;
		ResourceLocation difficulty = null;
		int wave = 0;
		int totalWaves = 0;
		if (event instanceof SpawnMobAreaEvent spawn) {
			spawner = spawn.getSpawnerId();
			difficulty = spawn.getDifficultyId();
			wave = spawn.getLastWave();
			totalWaves = spawn.getSpawner().waves.length;
		}
		return new AreaGuiState.EventEntry(
				event.getId(),
				type,
				event.ticksExisted,
				event.getExpireTicks(),
				event.getTicksWithoutPlayers(),
				spawner,
				difficulty,
				wave,
				totalWaves);
	}

	private static int restrictionMask(RestrictInstance instance, Area area) {
		int mask = 0;
		for (RestrictInstance.RestrictBehavior behavior : RestrictInstance.RestrictBehavior.VALUES) {
			if (instance.isRestricted(area, behavior)) {
				mask |= 1 << behavior.ordinal();
			}
		}
		return mask;
	}

	public static AreaGuiResult perform(ServerPlayer player, AreaGuiAction action) {
		ServerLevel level = player.serverLevel();
		AreaManager manager = AreaManager.of(level);
		if (action instanceof AreaGuiAction.SetOutlineMode setOutlineMode) {
			return setOutlineMode(player, manager, setOutlineMode.enabled());
		}
		if (action instanceof AreaGuiAction.Spawn spawn) {
			return spawn(player, level, manager, spawn);
		}
		if (action instanceof AreaGuiAction.StopEvent stopEvent) {
			return stopEvent(manager, stopEvent);
		}
		List<Area> areas = resolveTargets(manager, targetsOf(action));
		if (areas == null) {
			return AreaGuiResult.failure("loquat.gui.error.staleSelection");
		}
		if (action instanceof AreaGuiAction.SetColor setColor) {
			return setColor(manager, areas, setColor.color());
		}
		if (action instanceof AreaGuiAction.AddTag addTag) {
			return editTag(manager, areas, addTag.tag(), true);
		}
		if (action instanceof AreaGuiAction.RemoveTag removeTag) {
			return editTag(manager, areas, removeTag.tag(), false);
		}
		if (action instanceof AreaGuiAction.Unselect) {
			return unselect(player, areas);
		}
		if (action instanceof AreaGuiAction.Select) {
			return select(player, areas);
		}
		if (action instanceof AreaGuiAction.Delete) {
			return delete(player, manager, areas);
		}
		if (action instanceof AreaGuiAction.Empty) {
			return empty(level, areas);
		}
		if (action instanceof AreaGuiAction.Place place) {
			return place(level, areas, place.program());
		}
		if (action instanceof AreaGuiAction.ClearRestrictions) {
			return clearRestrictions(level, manager, areas);
		}
		if (action instanceof AreaGuiAction.SetRestrictions restrictions) {
			return setRestrictions(
					level,
					manager,
					areas,
					restrictions.player(),
					restrictions.flags());
		}
		if (action instanceof AreaGuiAction.SetOutlineMode) {
			throw new IllegalStateException("Handled above");
		}
		if (action instanceof AreaGuiAction.Spawn) {
			throw new IllegalStateException("Handled above");
		}
		if (action instanceof AreaGuiAction.StopEvent) {
			throw new IllegalStateException("Handled above");
		}
		if (action instanceof AreaGuiAction.AddCommandGroup a) {
			return addCommandGroup(
					player,
					manager,
					areas.get(0),
					a.enter(),
					a.pos(),
					a.command());
		}
		if (action instanceof AreaGuiAction.RemoveCommandGroup a) {
			return removeCommandGroup(manager, areas.get(0), a.group());
		}
		if (action instanceof AreaGuiAction.MoveCommandGroup a) {
			return moveCommandGroup(
					manager,
					areas.get(0),
					a.from(),
					a.to());
		}
		if (action instanceof AreaGuiAction.SetCommandGroupPos a) {
			return setCommandGroupPos(
					manager,
					areas.get(0),
					a.group(),
					a.pos());
		}
		if (action instanceof AreaGuiAction.SetCommandGroupTrigger a) {
			return setCommandGroupTrigger(
					manager,
					areas.get(0),
					a.group(),
					a.enter());
		}
		if (action instanceof AreaGuiAction.AddCommand a) {
			return addCommand(
					player,
					manager,
					areas.get(0),
					a.group(),
					a.command());
		}
		if (action instanceof AreaGuiAction.SetCommand a) {
			return setCommand(
					player,
					manager,
					areas.get(0),
					a.group(),
					a.commandIndex(),
					a.command());
		}
		if (action instanceof AreaGuiAction.RemoveCommand a) {
			return removeCommand(
					manager,
					areas.get(0),
					a.group(),
					a.commandIndex());
		}
		if (action instanceof AreaGuiAction.MoveCommand a) {
			return moveCommand(
					manager,
					areas.get(0),
					a.group(),
					a.from(),
					a.to());
		}
		throw new IllegalStateException("Unknown area action: " + action);
	}

	private static List<UUID> targetsOf(AreaGuiAction action) {
		if (action instanceof AreaGuiAction.SetColor a) {
			return a.targets();
		}
		if (action instanceof AreaGuiAction.AddTag a) {
			return a.targets();
		}
		if (action instanceof AreaGuiAction.RemoveTag a) {
			return a.targets();
		}
		if (action instanceof AreaGuiAction.Unselect a) {
			return a.targets();
		}
		if (action instanceof AreaGuiAction.Select a) {
			return a.targets();
		}
		if (action instanceof AreaGuiAction.Delete a) {
			return a.targets();
		}
		if (action instanceof AreaGuiAction.Empty a) {
			return a.targets();
		}
		if (action instanceof AreaGuiAction.Place a) {
			return a.targets();
		}
		if (action instanceof AreaGuiAction.ClearRestrictions a) {
			return a.targets();
		}
		if (action instanceof AreaGuiAction.SetRestrictions a) {
			return a.targets();
		}
		if (action instanceof AreaGuiAction.AddCommandGroup a) {
			return List.of(a.target());
		}
		if (action instanceof AreaGuiAction.RemoveCommandGroup a) {
			return List.of(a.target());
		}
		if (action instanceof AreaGuiAction.MoveCommandGroup a) {
			return List.of(a.target());
		}
		if (action instanceof AreaGuiAction.SetCommandGroupPos a) {
			return List.of(a.target());
		}
		if (action instanceof AreaGuiAction.SetCommandGroupTrigger a) {
			return List.of(a.target());
		}
		if (action instanceof AreaGuiAction.AddCommand a) {
			return List.of(a.target());
		}
		if (action instanceof AreaGuiAction.SetCommand a) {
			return List.of(a.target());
		}
		if (action instanceof AreaGuiAction.RemoveCommand a) {
			return List.of(a.target());
		}
		if (action instanceof AreaGuiAction.MoveCommand a) {
			return List.of(a.target());
		}
		if (action instanceof AreaGuiAction.SetOutlineMode) {
			throw new IllegalArgumentException("Action has no targets");
		}
		if (action instanceof AreaGuiAction.Spawn) {
			throw new IllegalArgumentException("Action has no target list");
		}
		if (action instanceof AreaGuiAction.StopEvent) {
			throw new IllegalArgumentException("Action has no target list");
		}
		throw new IllegalArgumentException("Unknown action: " + action);
	}

	@Nullable
	private static List<Area> resolveTargets(AreaManager manager, List<UUID> targetIds) {
		if (targetIds.isEmpty()) {
			return null;
		}
		Set<UUID> seen = new HashSet<>();
		List<Area> areas = new ArrayList<>(targetIds.size());
		for (UUID uuid : targetIds) {
			if (!seen.add(uuid)) {
				continue;
			}
			Area area = manager.get(uuid);
			if (area == null) {
				return null;
			}
			areas.add(area);
		}
		return areas;
	}

	private static AreaGuiResult setColor(AreaManager manager, List<Area> areas, int color) {
		Integer value;
		if (color == -1) {
			value = null;
		} else if (color >= 0 && color <= 0xFFFFFF) {
			value = color;
		} else {
			return AreaGuiResult.failure("loquat.command.invalidColor");
		}
		List<Area> changed = new ArrayList<>();
		for (Area area : areas) {
			if (!Objects.equals(area.getOutlineColor(), value)) {
				area.setOutlineColor(value);
				changed.add(area);
			}
		}
		if (!changed.isEmpty()) {
			manager.setChanged(changed);
		}
		if (changed.isEmpty()) {
			return AreaGuiResult.failure("loquat.command.nothingChanged");
		}
		return AreaGuiResult.success(changed.size(), "loquat.command.color.success", changed.size());
	}

	private static AreaGuiResult editTag(AreaManager manager, List<Area> areas, String rawTag, boolean add) {
		String tag = rawTag.trim();
		if (tag.isEmpty() || tag.length() > 64) {
			return AreaGuiResult.failure("loquat.gui.error.invalidTag");
		}
		List<Area> changed = new ArrayList<>();
		for (Area area : areas) {
			boolean modified = add ? area.getTags().add(tag) : area.getTags().remove(tag);
			if (modified) {
				changed.add(area);
			}
		}
		if (!changed.isEmpty()) {
			manager.setChanged(changed);
		}
		if (changed.isEmpty()) {
			return AreaGuiResult.failure("loquat.command.nothingChanged");
		}
		return AreaGuiResult.success(changed.size(), "loquat.command.tag.success", changed.size());
	}

	private static AreaGuiResult unselect(ServerPlayer player, List<Area> areas) {
		Set<UUID> selectedAreas = SelectionManager.of(player).getSelectedAreas();
		int count = 0;
		for (Area area : areas) {
			if (selectedAreas.remove(area.getUuid())) {
				count++;
			}
		}
		if (count > 0) {
			SSyncSelectionPacket.sync(player);
		}
		if (count == 0) {
			return AreaGuiResult.failure("loquat.command.nothingChanged");
		}
		return AreaGuiResult.success(count, "loquat.command.unselect.success", count);
	}

	private static AreaGuiResult select(ServerPlayer player, List<Area> areas) {
		Set<UUID> selectedAreas = SelectionManager.of(player).getSelectedAreas();
		int count = 0;
		for (Area area : areas) {
			if (selectedAreas.add(area.getUuid())) {
				count++;
			}
		}
		if (count > 0) {
			SSyncSelectionPacket.sync(player);
		}
		if (count == 0) {
			return AreaGuiResult.failure("loquat.command.nothingChanged");
		}
		return AreaGuiResult.success(count, "loquat.command.select.success", count);
	}

	public static AreaGuiResult setOutlineMode(ServerPlayer player, AreaManager manager, boolean enabled) {
		Set<UUID> showOutlinePlayers = manager.getShowOutlinePlayers();
		if (enabled) {
			SOutlineModePacket.sync(player, true);
			SOutlinesPacket.outlines(player, Long.MAX_VALUE, false, false, manager.areas());
			showOutlinePlayers.add(player.getUUID());
		} else {
			SOutlineModePacket.sync(player, false);
			SOutlinesPacket.outlines(player, Long.MIN_VALUE, false, false, manager.areas());
			showOutlinePlayers.remove(player.getUUID());
		}
		return AreaGuiResult.success(
				1,
				enabled ? "loquat.gui.outline.enabled" : "loquat.gui.outline.disabled");
	}

	private static AreaGuiResult delete(ServerPlayer player, AreaManager manager, List<Area> areas) {
		Set<UUID> selectedAreas = SelectionManager.of(player).getSelectedAreas();
		int count = 0;
		boolean selectionChanged = false;
		for (Area area : areas) {
			UUID uuid = area.getUuid();
			if (manager.remove(uuid)) {
				count++;
			}
			if (selectedAreas.remove(uuid)) {
				selectionChanged = true;
			}
		}
		if (selectionChanged) {
			SSyncSelectionPacket.sync(player);
		}
		if (count == 0) {
			return AreaGuiResult.failure("loquat.command.nothingChanged");
		}
		return AreaGuiResult.success(count, "loquat.command.delete.success", count);
	}

	private static AreaGuiResult empty(ServerLevel level, List<Area> areas) {
		int count = 0;
		for (Area area : areas) {
			LoquatUtil.emptyBlocks(level, area::allBlockPosIn);
			count++;
		}
		if (count == 0) {
			return AreaGuiResult.failure("loquat.command.nothingChanged");
		}
		return AreaGuiResult.success(count, "loquat.command.empty.success", count);
	}

	private static AreaGuiResult place(ServerLevel level, List<Area> areas, ResourceLocation programId) {
		PlaceProgram program = PlaceProgram.LOADER.get(programId);
		if (program == null) {
			return AreaGuiResult.failure("loquat.command.programNotFound");
		}
		int count = 0;
		for (Area area : areas) {
			if (program.place(level, area)) {
				count++;
			}
		}
		if (count == 0) {
			return AreaGuiResult.failure("loquat.command.nothingChanged");
		}
		return AreaGuiResult.success(count, "loquat.command.place.success", count);
	}

	private static AreaGuiResult clearRestrictions(ServerLevel level, AreaManager manager, List<Area> areas) {
		int count = manager.clearRestrictions(areas);
		if (count == 0) {
			return AreaGuiResult.failure("loquat.command.nothingChanged");
		}
		syncRestrictions(level);
		return AreaGuiResult.success(count, "loquat.command.clear.restrictions.success", count);
	}

	private static AreaGuiResult setRestrictions(
			ServerLevel level,
			AreaManager manager,
			List<Area> areas,
			String playerName,
			int flags) {
		if (playerName.isBlank() || playerName.length() > 40) {
			return AreaGuiResult.failure("loquat.gui.error.invalidTarget");
		}
		if (flags < 0 || flags > MAX_RESTRICTION_FLAGS) {
			return AreaGuiResult.failure("loquat.gui.error.invalidRestriction");
		}
		RestrictInstance restriction = RestrictInstance.of(level, playerName);
		int changedFlags = 0;
		for (Area area : areas) {
			int before = storedMask(restriction, area);
			for (RestrictInstance.RestrictBehavior behavior : RestrictInstance.RestrictBehavior.VALUES) {
				restriction.restrict(area, behavior, (flags & (1 << behavior.ordinal())) != 0);
			}
			changedFlags += Integer.bitCount(before ^ flags);
		}
		if (changedFlags == 0) {
			return AreaGuiResult.failure("loquat.command.nothingChanged");
		}
		manager.setDirty();
		syncRestrictions(level);
		return AreaGuiResult.success(changedFlags, "loquat.command.restrict.success", changedFlags);
	}

	private static int storedMask(RestrictInstance instance, Area area) {
		Object2IntMap<Area> rules = instance.getRules();
		return rules == null ? 0 : rules.getInt(area);
	}

	private static void syncRestrictions(ServerLevel level) {
		for (ServerPlayer onlinePlayer : level.getServer().getPlayerList().getPlayers()) {
			SSyncRestrictionPacket.sync(onlinePlayer);
		}
	}

	private static AreaGuiResult spawn(ServerPlayer player, ServerLevel level, AreaManager manager, AreaGuiAction.Spawn spawn) {
		if (!Loquat.hasLychee) {
			return AreaGuiResult.failure("loquat.command.lycheeNotInstalled");
		}
		UUID target = spawn.target();
		Area area = manager.get(target);
		if (area == null) {
			return AreaGuiResult.failure("loquat.gui.error.staleSelection");
		}
		ResourceLocation spawnerId = spawn.spawner();
		Spawner spawner = LycheeCompat.SPAWNERS.get(spawnerId);
		if (spawner == null) {
			return AreaGuiResult.failure("loquat.command.spawnerNotExists");
		}
		ResourceLocation difficultyId = spawn.difficulty() == null ? spawner.difficulty : spawn.difficulty();
		if (LycheeCompat.DIFFICULTIES.get(difficultyId) == null) {
			return AreaGuiResult.failure("loquat.command.difficultyNotExists");
		}
		Spawner.spawn(spawnerId, difficultyId, level, area);
		return AreaGuiResult.success(1, "loquat.command.spawn.success", spawnerId.toString());
	}

	private static AreaGuiResult stopEvent(AreaManager manager, AreaGuiAction.StopEvent stop) {
		if (!manager.stopEvent(stop.event())) {
			return AreaGuiResult.failure("loquat.gui.error.eventGone");
		}
		return AreaGuiResult.success(1, "loquat.gui.events.stopped");
	}

	private static AreaGuiResult commandSaved() {
		return AreaGuiResult.success(1, "loquat.gui.commands.saved");
	}

	private static AreaGuiResult staleCommands() {
		return AreaGuiResult.failure("loquat.gui.error.staleCommands");
	}

	private static boolean validGroupIndex(List<AreaCommandGroup> groups, int index) {
		return index >= 0 && index < groups.size();
	}

	private static boolean validCommandIndex(AreaCommandGroup group, int index) {
		return index >= 0 && index < group.commands().size();
	}

	private static AreaGuiResult addCommandGroup(
			ServerPlayer player,
			AreaManager manager,
			Area area,
			boolean enter,
			Vec3 pos,
			String rawCommand) {
		if (!Double.isFinite(pos.x) || !Double.isFinite(pos.y) || !Double.isFinite(pos.z)) {
			return AreaGuiResult.failure("loquat.gui.error.invalidPosition");
		}
		List<AreaCommandGroup> groups = area.getCommandGroups();
		long count = groups.stream().filter(group -> group.enter() == enter).count();
		if (count >= AreaCommandConfig.MAX_GROUPS_PER_TRIGGER) {
			return AreaGuiResult.failure("loquat.gui.error.groupLimit", AreaCommandConfig.MAX_GROUPS_PER_TRIGGER);
		}
		String command = AreaCommandRunner.normalize(rawCommand);
		AreaGuiResult error = validateCommand(player.serverLevel(), player, pos, command);
		if (error != null) {
			return error;
		}
		groups.add(new AreaCommandGroup(pos, List.of(command), enter));
		manager.setChanged(List.of(area));
		return commandSaved();
	}

	private static AreaGuiResult removeCommandGroup(AreaManager manager, Area area, int groupIndex) {
		List<AreaCommandGroup> groups = area.getCommandGroups();
		if (!validGroupIndex(groups, groupIndex)) {
			return staleCommands();
		}
		groups.remove(groupIndex);
		manager.setChanged(List.of(area));
		return commandSaved();
	}

	private static AreaGuiResult moveCommandGroup(
			AreaManager manager,
			Area area,
			int from,
			int to) {
		List<AreaCommandGroup> groups = area.getCommandGroups();
		if (!validGroupIndex(groups, from) || !validGroupIndex(groups, to)) {
			return staleCommands();
		}
		if (from != to) {
			groups.add(to, groups.remove(from));
			manager.setChanged(List.of(area));
		}
		return commandSaved();
	}

	private static AreaGuiResult setCommandGroupPos(
			AreaManager manager,
			Area area,
			int groupIndex,
			Vec3 pos) {
		if (!Double.isFinite(pos.x) || !Double.isFinite(pos.y) || !Double.isFinite(pos.z)) {
			return AreaGuiResult.failure("loquat.gui.error.invalidPosition");
		}
		List<AreaCommandGroup> groups = area.getCommandGroups();
		if (!validGroupIndex(groups, groupIndex)) {
			return staleCommands();
		}
		AreaCommandGroup group = groups.get(groupIndex);
		if (!group.pos().equals(pos)) {
			groups.set(groupIndex, group.withPos(pos));
			manager.setChanged(List.of(area));
		}
		return commandSaved();
	}

	private static AreaGuiResult setCommandGroupTrigger(
			AreaManager manager,
			Area area,
			int groupIndex,
			boolean enter) {
		List<AreaCommandGroup> groups = area.getCommandGroups();
		if (!validGroupIndex(groups, groupIndex)) {
			return staleCommands();
		}
		AreaCommandGroup group = groups.get(groupIndex);
		if (group.enter() == enter) {
			return commandSaved();
		}
		long count = groups.stream().filter(other -> other.enter() == enter).count();
		if (count >= AreaCommandConfig.MAX_GROUPS_PER_TRIGGER) {
			return AreaGuiResult.failure("loquat.gui.error.groupLimit", AreaCommandConfig.MAX_GROUPS_PER_TRIGGER);
		}
		groups.set(groupIndex, group.withEnter(enter));
		manager.setChanged(List.of(area));
		return commandSaved();
	}

	@Nullable
	private static AreaGuiResult validateCommand(
			ServerLevel level,
			ServerPlayer player,
			Vec3 pos,
			String command) {
		if (command.isEmpty()) {
			return AreaGuiResult.failure("loquat.gui.error.commandEmpty");
		}
		if (command.length() > AreaCommandConfig.MAX_COMMAND_LENGTH) {
			return AreaGuiResult.failure("loquat.gui.error.commandTooLong", AreaCommandConfig.MAX_COMMAND_LENGTH);
		}
		if (!AreaCommandRunner.isValidCommand(level, player, pos, command)) {
			return AreaGuiResult.failure("loquat.gui.error.commandInvalid");
		}
		return null;
	}

	private static AreaGuiResult addCommand(
			ServerPlayer player,
			AreaManager manager,
			Area area,
			int groupIndex,
			String rawCommand) {
		List<AreaCommandGroup> groups = area.getCommandGroups();
		if (!validGroupIndex(groups, groupIndex)) {
			return staleCommands();
		}
		AreaCommandGroup group = groups.get(groupIndex);
		if (group.commands().size() >= AreaCommandConfig.MAX_COMMANDS) {
			return AreaGuiResult.failure("loquat.gui.error.commandLimit", AreaCommandConfig.MAX_COMMANDS);
		}
		String command = AreaCommandRunner.normalize(rawCommand);
		AreaGuiResult error = validateCommand(player.serverLevel(), player, group.pos(), command);
		if (error != null) {
			return error;
		}
		List<String> commands = new ArrayList<>(group.commands());
		commands.add(command);
		groups.set(groupIndex, group.withCommands(commands));
		manager.setChanged(List.of(area));
		return commandSaved();
	}

	private static AreaGuiResult setCommand(
			ServerPlayer player,
			AreaManager manager,
			Area area,
			int groupIndex,
			int commandIndex,
			String rawCommand) {
		List<AreaCommandGroup> groups = area.getCommandGroups();
		if (!validGroupIndex(groups, groupIndex)) {
			return staleCommands();
		}
		AreaCommandGroup group = groups.get(groupIndex);
		if (!validCommandIndex(group, commandIndex)) {
			return staleCommands();
		}
		String command = AreaCommandRunner.normalize(rawCommand);
		AreaGuiResult error = validateCommand(player.serverLevel(), player, group.pos(), command);
		if (error != null) {
			return error;
		}
		if (!group.commands().get(commandIndex).equals(command)) {
			List<String> commands = new ArrayList<>(group.commands());
			commands.set(commandIndex, command);
			groups.set(groupIndex, group.withCommands(commands));
			manager.setChanged(List.of(area));
		}
		return commandSaved();
	}

	private static AreaGuiResult removeCommand(
			AreaManager manager,
			Area area,
			int groupIndex,
			int commandIndex) {
		List<AreaCommandGroup> groups = area.getCommandGroups();
		if (!validGroupIndex(groups, groupIndex)) {
			return staleCommands();
		}
		AreaCommandGroup group = groups.get(groupIndex);
		if (!validCommandIndex(group, commandIndex)) {
			return staleCommands();
		}
		List<String> commands = new ArrayList<>(group.commands());
		commands.remove(commandIndex);
		groups.set(groupIndex, group.withCommands(commands));
		manager.setChanged(List.of(area));
		return commandSaved();
	}

	private static AreaGuiResult moveCommand(
			AreaManager manager,
			Area area,
			int groupIndex,
			int from,
			int to) {
		List<AreaCommandGroup> groups = area.getCommandGroups();
		if (!validGroupIndex(groups, groupIndex)) {
			return staleCommands();
		}
		AreaCommandGroup group = groups.get(groupIndex);
		if (!validCommandIndex(group, from) || !validCommandIndex(group, to)) {
			return staleCommands();
		}
		if (from != to) {
			List<String> commands = new ArrayList<>(group.commands());
			commands.add(to, commands.remove(from));
			groups.set(groupIndex, group.withCommands(commands));
			manager.setChanged(List.of(area));
		}
		return commandSaved();
	}
}
