package snownee.loquat.client.gui;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import com.mojang.brigadier.suggestion.Suggestion;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.PreeditEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Util;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import snownee.loquat.client.AreaOutlineColors;
import snownee.loquat.client.LoquatKeyMappings;
import snownee.loquat.client.LoquatClient;
import snownee.loquat.client.LoquatClientConfig;
import snownee.loquat.core.RestrictInstance;
import snownee.loquat.core.area.AreaCommandConfig;
import snownee.loquat.core.area.AreaCommandGroup;
import snownee.loquat.core.select.SelectionManager;
import snownee.loquat.gui.AreaGuiAction;
import snownee.loquat.gui.AreaGuiResult;
import snownee.loquat.gui.AreaGuiState;

/**
 * Client-side Area Workbench. Purely immediate-mode drawing over a fixed layout: the right panel lists the selected
 * areas, while the left panel hosts details, the action palette and their forms. The world stays visible and
 * running; only the two translucent panels touch the screen.
 */
public final class AreaGuiScreen extends Screen {
	private enum LeftMode {
		NONE,
		DETAILS,
		PALETTE,
		FORM,
		CONFIRM,
		EVENTS
	}

	private enum Group {
		APPEARANCE("loquat.gui.group.appearance"),
		CONTENT("loquat.gui.group.content"),
		ACCESS("loquat.gui.group.access"),
		AUTOMATION("loquat.gui.group.automation"),
		MANAGE("loquat.gui.group.manage");

		final String key;

		Group(String key) {
			this.key = key;
		}
	}

	private enum OpKind {
		COLOR("loquat.gui.action.color", "loquat.gui.action.color.desc", UiIcon.PALETTE, Group.APPEARANCE),
		TAGS("loquat.gui.action.tags", "loquat.gui.action.tags.desc", UiIcon.TAG, Group.APPEARANCE),
		PLACE("loquat.gui.action.place", "loquat.gui.action.place.desc", UiIcon.LAYERS, Group.CONTENT),
		EMPTY("loquat.gui.action.empty", "loquat.gui.action.empty.desc", UiIcon.ERASE, Group.CONTENT),
		CLEAR_RESTRICTIONS(
				"loquat.gui.action.clearRestrictions",
				"loquat.gui.action.clearRestrictions.desc",
				UiIcon.SHIELD,
				Group.MANAGE),
		RESTRICTIONS("loquat.gui.action.restrictions", "loquat.gui.action.restrictions.desc", UiIcon.SHIELD, Group.ACCESS),
		EVENTS("loquat.gui.action.events", "loquat.gui.action.events.desc", UiIcon.COMMAND, Group.AUTOMATION),
		DELETE("loquat.gui.action.delete", "loquat.gui.action.delete.desc", UiIcon.TRASH, Group.MANAGE);

		final String titleKey;
		final String descKey;
		final UiIcon icon;
		final Group group;

		OpKind(String titleKey, String descKey, UiIcon icon, Group group) {
			this.titleKey = titleKey;
			this.descKey = descKey;
			this.icon = icon;
			this.group = group;
		}
	}

	private static final int STYLE_SECONDARY = 0;
	private static final int STYLE_PRIMARY = 1;
	private static final int STYLE_DANGER = 2;
	private static final float CAMERA_CLICK_SLOP = 4F;
	private static final int[] COLOR_PRESETS = {0xFFFFFF, 0x55FF7A, 0x4FE8F0, 0x5AA8FF, 0xB98CFF, 0xFFA84F, 0xFF6B6B};

	private static final class Hot {
		final String id;
		final float x;
		final float y;
		final float w;
		final float h;
		final boolean enabled;
		final boolean focusable;
		@Nullable
		final TextInput input;
		@Nullable
		final List<Component> tooltip;
		@Nullable
		final Runnable action;

		Hot(
				String id,
				float x,
				float y,
				float w,
				float h,
				boolean enabled,
				boolean focusable,
				@Nullable TextInput input,
				@Nullable List<Component> tooltip,
				@Nullable Runnable action
		) {
			this.id = id;
			this.x = x;
			this.y = y;
			this.w = w;
			this.h = h;
			this.enabled = enabled;
			this.focusable = focusable;
			this.input = input;
			this.tooltip = tooltip;
			this.action = action;
		}

		boolean contains(double px, double py) {
			return px >= x && px < x + w && py >= y && py < y + h;
		}
	}

	private static final class ScrollState {
		float offset;
		float target;
		float max;
		float trackX;
		float trackY;
		float trackH;
		float thumbY;
		float thumbH;
		boolean scrollable;
		float fadeTop;
		float fadeBottom;

		boolean containsScrollbar(double px, double py) {
			if (!scrollable) {
				return false;
			}
			float hitW = AreaGuiTheme.SCROLLBAR_WIDTH + 8F;
			float centerX = trackX + AreaGuiTheme.SCROLLBAR_WIDTH / 2F;
			return px >= centerX - hitW / 2F && px < centerX + hitW / 2F && py >= trackY && py < trackY + trackH;
		}
	}

	// ---- Persistent view state -------------------------------------------------------------------
	private final ResourceKey<Level> dimensionKey;
	@Nullable
	private AreaGuiState state;
	private boolean closed;
	@Nullable
	private AreaGuiState lastPreviewState;
	@Nullable
	private UUID lastPreviewFocus;
	@Nullable
	private UUID hoveredCard;
	@Nullable
	private UUID hoveredWorldArea;
	@Nullable
	private UUID focusedArea;

	private LeftMode leftMode = LeftMode.NONE;
	private LeftMode leftDrawMode = LeftMode.NONE;
	private float leftProgress;
	private float leftAnimFrom;
	private float leftAnimTo;
	private long leftAnimStart;
	private float leftTarget;
	private float leftPageProgress = 1F;
	private float leftPageDir = 1F;
	private long leftPageStart;
	private float introProgress;
	private boolean closing;
	private boolean closeFinishScheduled;
	private float closeProgress;
	private float exitAmount;

	@Nullable
	private OpKind formKind;
	@Nullable
	private OpKind confirmKind;
	@Nullable
	private OpKind confirmFormKind;
	private boolean scopeAll;
	private List<UUID> explicitScope = List.of();
	private boolean paletteScopeAll;
	private List<UUID> paletteExplicitScope = List.of();

	private final AreaGuiUiState uiState;
	private boolean uiStateRestored;
	private boolean tipDismissed;
	private float pendingRightScroll = Float.NaN;
	private float pendingLeftScroll = Float.NaN;
	private double animClock;
	private double lastMouseX = -1.0;
	private double lastMouseY = -1.0;

	private final TextInput searchInput = new TextInput(64, TextInput::plainChar);
	private final TextInput paletteSearch = new TextInput(48, TextInput::plainChar);
	private final TextInput tagInput = new TextInput(64, TextInput::noWhitespace);
	private final TextInput hexInput = new TextInput(7, TextInput::hexColorChar);
	private final TextInput restrictInput = new TextInput(48, TextInput::noWhitespace);
	private boolean colorUseDefault;
	@Nullable
	private Identifier selectedProgram;
	@Nullable
	private Identifier selectedSpawner;
	@Nullable
	private Identifier selectedDifficulty;
	private int restrictionFlags;
	@Nullable
	private String lastRestrictionTarget;

	@Nullable
	private Component errorBanner;
	private final AreaGuiToasts toasts = new AreaGuiToasts();

	// ---- Commands editor state -------------------------------------------------------------------
	private static final int MAX_GROUPS_PER_TRIGGER = AreaCommandConfig.MAX_GROUPS_PER_TRIGGER;
	private static final int MAX_COMMANDS_PER_GROUP = AreaCommandConfig.MAX_COMMANDS;
	private static final int MAX_COMMAND_LENGTH = AreaCommandConfig.MAX_COMMAND_LENGTH;

	private static final class CommandRow {
		final TextInput input;
		@Nullable
		final String saved;
		@Nullable
		String error;

		CommandRow(@Nullable String saved) {
			this.saved = saved;
			input = new TextInput(MAX_COMMAND_LENGTH + 1, TextInput::plainChar);
			if (saved != null) {
				input.setValue(saved);
			}
		}

		boolean isNew() {
			return saved == null;
		}

		boolean isDirty() {
			return saved == null || !input.value().equals(saved);
		}
	}

	private enum DragKind {
		NONE,
		GROUP,
		COMMAND
	}

	private enum EventsFilter {
		ALL("loquat.gui.events.tab.all"),
		COMMANDS("loquat.gui.events.tab.commands"),
		EVENTS("loquat.gui.events.tab.events");

		final String key;

		EventsFilter(String key) {
			this.key = key;
		}
	}

	private record DragRow(boolean command, int index, float y, float h) {
	}

	@Nullable
	private UUID commandsArea;
	private static EventsFilter lastEventsFilter = EventsFilter.ALL;
	private EventsFilter eventsFilter = EventsFilter.ALL;
	private boolean eventsSpawnForm;
	private boolean eventsMenuOpen;
	private float eventsMenuAmount;
	private float eventsAddX;
	private float eventsAddY;
	private float eventsAddW;
	private float eventsAddH;
	private int commandsGroup = -1;
	private boolean commandsDraft;
	private boolean commandsDraftEnter = true;
	private Vec3 commandsDraftPos = Vec3.ZERO;
	private final List<CommandRow> commandRows = new ArrayList<>();
	private final TextInput commandPosX = new TextInput(32, TextInput::plainChar);
	private final TextInput commandPosY = new TextInput(32, TextInput::plainChar);
	private final TextInput commandPosZ = new TextInput(32, TextInput::plainChar);
	@Nullable
	private String commandPosError;
	@Nullable
	private Consumer<String> commandFailureRestore;
	@Nullable
	private String modalMessageKey;
	private Object[] modalMessageArgs = new Object[0];
	private boolean modalDanger = true;
	private String modalConfirmLabelKey = "loquat.gui.button.confirm";
	@Nullable
	private Runnable modalConfirmAction;
	@Nullable
	private Runnable modalCancelAction;
	private DragKind dragKind = DragKind.NONE;
	private int dragFrom = -1;
	private int dragTo = -1;
	private int dragOver = -1;
	private boolean dragAfter;
	private final List<DragRow> dragRows = new ArrayList<>();
	private static final int COMMAND_SUGGESTION_MAX_ROWS = CommandInputSuggestions.MAX_ROWS;
	private static final float COMMAND_SUGGESTION_ROW_HEIGHT = 13F;
	private static final float COMMAND_SUGGESTION_PADDING = 4F;
	private final CommandInputSuggestions commandInputSuggestions = new CommandInputSuggestions();
	private boolean commandSuggestionAnchorValid;
	private float commandSuggestionAnchorX;
	private float commandSuggestionAnchorY;
	private float commandSuggestionAnchorW;
	private float commandSuggestionAnchorH;

	// ---- Per-frame render context ----------------------------------------------------------------
	@Nullable
	private GuiGraphicsExtractor g;
	private int mx;
	private int my;
	private long now;
	private float dt;
	private long lastFrameAt;
	private float layerAlpha = 1F;
	private float clipX0;
	private float clipY0;
	private float clipX1;
	private float clipY1;
	private boolean suppressHits;
	private final List<Hot> hits = new ArrayList<>();
	private final List<Hot> focusables = new ArrayList<>();
	private final AreaGuiTooltip tooltip = new AreaGuiTooltip();
	private final Map<String, Float> hoverAmounts = new HashMap<>();
	private final Map<String, Integer> areaTagCounts = new HashMap<>();
	private final Map<String, Float> toggleAmounts = new HashMap<>();
	private final Map<String, Long> pressStarts = new HashMap<>();
	private final Map<String, ScrollState> scrolls = new HashMap<>();
	@Nullable
	private String focusedId;
	@Nullable
	private TextInput activeInput;
	@Nullable
	private ScrollState scrollDrag;
	private float scrollDragGrab;
	private boolean keyboardFocusVisible;
	private long caretResetAt;
	@Nullable
	private Runnable enterAction;
	@Nullable
	private Runnable defaultEnterAction;
	private boolean preeditActive;
	private boolean selecting;
	private double cameraClickX;
	private double cameraClickY;
	private float cameraDragDistance;

	// Layout rectangles (logical pixels) of the most recent frame.
	private int rightX;
	private int rightY;
	private int rightW;
	private int rightH;
	private float rightPanelHeight = -1F;
	private int leftX;
	private int leftY;
	private int leftW;
	private int leftH;
	private float listX;
	private float listY;
	private float listW;
	private float listH;

	public AreaGuiScreen() {
		super(Component.translatable("loquat.gui.title"));
		LocalPlayer player = Objects.requireNonNull(Minecraft.getInstance().player, "player");
		dimensionKey = player.level().dimension();
		uiState = AreaGuiUiState.load();
		tipDismissed = uiState.tipDismissed;
		if (!uiState.search.isEmpty()) {
			searchInput.setValue(uiState.search);
		}
	}

	// ---- Screen lifecycle ------------------------------------------------------------------------

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void added() {
		super.added();
		AreaGuiCamera.start(Minecraft.getInstance());
	}

	@Override
	public boolean shouldCloseOnEsc() {
		return false;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
		// Intentionally empty: the workbench never dims, blurs or replaces the world behind it.
	}

	@Override
	public void tick() {
		super.tick();
		if (closed || closing) {
			return;
		}
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;
		if (player == null) {
			closeImmediately();
			return;
		}
		if (!player.level().dimension().equals(dimensionKey)) {
			closeImmediately();
			return;
		}
		if (!SelectionManager.isHoldingTool(player)) {
			closeGui();
			return;
		}
		Set<UUID> selected = SelectionManager.of(player).getSelectedAreas();
		double mouseX = minecraft.mouseHandler.getScaledXPos(minecraft.getWindow());
		double mouseY = minecraft.mouseHandler.getScaledYPos(minecraft.getWindow());
		if (selecting && !minecraft.isWindowActive()) {
			endSelectionDrag();
		}
		boolean canWalk = activeInput == null && (AreaGuiCamera.isCapturing() || !isOverUi(mouseX, mouseY));
		AreaGuiCamera.tick(minecraft, canWalk);
		if (state != null) {
			Set<UUID> snapshotIds = new HashSet<>();
			for (AreaGuiState.AreaEntry entry : state.areas()) {
				if (entry.selected()) {
					snapshotIds.add(entry.uuid());
				}
			}
			Set<UUID> requested = AreaGuiStore.lastRequestedSelection();
			if (!selected.equals(snapshotIds) && !selected.equals(requested) && AreaGuiStore.pendingAction() == null) {
				AreaGuiStore.requestState(true);
			}
		} else if (AreaGuiStore.stateInFlight() && Util.getMillis() - AreaGuiStore.stateRequestSentAt() > 4000L) {
			// A lost initial request: retry, bounded by the retry interval above.
			AreaGuiStore.requestState(true);
		}
	}

	@Override
	public void removed() {
		super.removed();
		cleanup();
	}

	@Override
	public void onClose() {
		super.onClose();
		cleanup();
	}

	void closeFromDisconnect() {
		// The disconnect flow replaces the screen itself; only the client state and preview must be dropped here.
		cleanup();
	}

	private void closeGui() {
		if (closed || closing) {
			return;
		}
		if (LoquatClientConfig.reducedMotion) {
			onClose();
			return;
		}
		closing = true;
		closeFinishScheduled = false;
		closeProgress = 0F;
		exitAmount = 0F;
		endSelectionDrag();
		AreaGuiCamera.cancelDrags();
		activeInput = null;
		focusedId = null;
		eventsMenuOpen = false;
		dragKind = DragKind.NONE;
		scrollDrag = null;
		commandInputSuggestions.reset();
	}

	private void closeImmediately() {
		if (closed) {
			return;
		}
		closing = false;
		onClose();
	}

	private void finishClose() {
		if (closed) {
			return;
		}
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.screen == this) {
			minecraft.setScreen(null);
		} else {
			cleanup();
		}
	}

	private void cleanup() {
		if (closed) {
			return;
		}
		closed = true;
		closing = false;
		endSelectionDrag();
		AreaGuiCamera.stop();
		saveUiState();
		activeInput = null;
		hoveredCard = null;
		hits.clear();
		focusables.clear();
		hoverAmounts.clear();
		toggleAmounts.clear();
		pressStarts.clear();
		scrolls.clear();
		toasts.clear();
		commandInputSuggestions.reset();
		commandSuggestionAnchorValid = false;
		AreaGuiPreview.clear();
		lastPreviewState = null;
		lastPreviewFocus = null;
		AreaGuiStore.screenClosed(this);
	}

	// ---- Callbacks from the store ----------------------------------------------------------------

	void onSnapshot(AreaGuiState newState) {
		if (closed || closing) {
			return;
		}
		state = newState;
		if (!uiStateRestored) {
			uiStateRestored = true;
			restoreUiState();
		}
		validateLeftScope();
		syncPreview();
	}

	private void restoreUiState() {
		if (state == null) {
			return;
		}
		restorePointerPosition();
		pendingRightScroll = uiState.rightScroll;
		if (uiState.rootMode == AreaGuiUiState.RootMode.DETAILS) {
			UUID uuid = null;
			if (!uiState.focusedArea.isEmpty()) {
				try {
					uuid = UUID.fromString(uiState.focusedArea);
				} catch (IllegalArgumentException ignored) {
					// A malformed or stale UUID simply falls back to the right-only view.
				}
			}
			if (uuid != null && findEntry(uuid) != null) {
				focusedArea = uuid;
				scopeAll = false;
				explicitScope = List.of(uuid);
				leftDrawMode = LeftMode.DETAILS;
				transitionLeft(LeftMode.DETAILS);
				pendingLeftScroll = uiState.leftScroll;
			}
		} else if (uiState.rootMode == AreaGuiUiState.RootMode.PALETTE) {
			openPaletteAll();
			if (!uiState.paletteSearch.isEmpty()) {
				paletteSearch.setValue(uiState.paletteSearch);
			}
			pendingLeftScroll = uiState.leftScroll;
		}
	}

	private void saveUiState() {
		if (lastMouseX >= 0.0 && lastMouseY >= 0.0) {
			uiState.mouseX = lastMouseX;
			uiState.mouseY = lastMouseY;
		}
		if (state == null) {
			uiState.save();
			return;
		}
		AreaGuiUiState.RootMode root = AreaGuiUiState.RootMode.NONE;
		String focus = "";
		switch (leftMode) {
			case DETAILS -> {
				if (focusedArea != null && findEntry(focusedArea) != null) {
					root = AreaGuiUiState.RootMode.DETAILS;
					focus = focusedArea.toString();
				}
			}
			case PALETTE -> root = AreaGuiUiState.RootMode.PALETTE;
			case FORM, CONFIRM, EVENTS -> {
				if (focusedArea != null && findEntry(focusedArea) != null) {
					root = AreaGuiUiState.RootMode.DETAILS;
					focus = focusedArea.toString();
				} else {
					root = AreaGuiUiState.RootMode.PALETTE;
				}
			}
			default -> {
			}
		}
		uiState.rootMode = root;
		uiState.focusedArea = focus;
		uiState.search = searchInput.value();
		uiState.paletteSearch = paletteSearch.value();
		uiState.tipDismissed = tipDismissed;
		ScrollState right = scrolls.get("right");
		uiState.rightScroll = right != null ? right.target : 0F;
		ScrollState left = scrolls.get("left");
		uiState.leftScroll = (leftMode == LeftMode.DETAILS || leftMode == LeftMode.PALETTE) && left != null ? left.target : 0F;
		uiState.save();
	}

	private void restorePointerPosition() {
		if (uiState.mouseX < 0.0 || uiState.mouseY < 0.0) {
			return;
		}
		Minecraft minecraft = Minecraft.getInstance();
		var window = minecraft.getWindow();
		double guiX = Math.max(0.0, Math.min(width, uiState.mouseX));
		double guiY = Math.max(0.0, Math.min(height, uiState.mouseY));
		double screenX = guiX * window.getScreenWidth() / (double) window.getGuiScaledWidth();
		double screenY = guiY * window.getScreenHeight() / (double) window.getGuiScaledHeight();
		GLFW.glfwSetCursorPos(window.handle(), screenX, screenY);
	}

	void onActionResult(AreaGuiAction action, AreaGuiResult result, AreaGuiState newState) {
		if (closed || closing) {
			return;
		}
		state = newState;
		Component message = Component.translatable(result.messageKey(), result.args().toArray());
		if (AreaGuiAction.isCommandEdit(action)) {
			if (result.success()) {
				commandFailureRestore = null;
				errorBanner = null;
				if (leftMode == LeftMode.EVENTS) {
					if (action instanceof AreaGuiAction.AddCommandGroup) {
						openLastCommandGroupAfterCreate();
					} else {
						reloadCommandEditorAfterSave();
					}
				}
			} else {
				Consumer<String> restore = commandFailureRestore;
				commandFailureRestore = null;
				if (restore != null) {
					restore.accept(message.getString());
				}
				showToast(message, true);
				errorBanner = message;
			}
			validateLeftScope();
			syncPreview();
			return;
		}
		boolean noChange = !result.success() && "loquat.command.nothingChanged".equals(result.messageKey());
		showToast(message, !result.success() && !noChange);
		if (!result.success() && !noChange) {
			errorBanner = message;
		} else {
			errorBanner = null;
			if (action instanceof AreaGuiAction.AddTag || action instanceof AreaGuiAction.RemoveTag) {
				tagInput.clear();
			}
			if (leftMode == LeftMode.CONFIRM) {
				if (confirmFormKind != null) {
					formKind = confirmFormKind;
					confirmFormKind = null;
					transitionLeft(LeftMode.FORM);
					activeInput = null;
					focusedId = null;
					resetScroll("left");
					if (formKind == OpKind.RESTRICTIONS) {
						lastRestrictionTarget = null; // reload the toggles from the fresh snapshot
					}
				} else if (focusedArea != null) {
					transitionLeft(LeftMode.DETAILS);
					activeInput = null;
					focusedId = null;
					resetScroll("left");
				} else {
					restorePalette();
				}
			} else if (leftMode == LeftMode.FORM && formKind == OpKind.RESTRICTIONS) {
				lastRestrictionTarget = null; // reload the toggles from the fresh snapshot
			} else if (leftMode == LeftMode.EVENTS && action instanceof AreaGuiAction.Spawn) {
				eventsSpawnForm = false;
				activeInput = null;
				focusedId = null;
				resetScroll("left");
			}
			if (noChange && (action instanceof AreaGuiAction.AddTag || action instanceof AreaGuiAction.RemoveTag)) {
				tagInput.clear();
			}
		}
		validateLeftScope();
		syncPreview();
	}

	// ---- Navigation / scope helpers --------------------------------------------------------------

	@Nullable
	private AreaGuiState.AreaEntry findEntry(@Nullable UUID uuid) {
		if (state == null || uuid == null) {
			return null;
		}
		for (AreaGuiState.AreaEntry entry : state.areas()) {
			if (entry.uuid().equals(uuid)) {
				return entry;
			}
		}
		return null;
	}

	private List<AreaGuiState.AreaEntry> selectedEntries() {
		if (state == null) {
			return List.of();
		}
		List<AreaGuiState.AreaEntry> result = new ArrayList<>();
		for (AreaGuiState.AreaEntry entry : state.areas()) {
			if (entry.selected()) {
				result.add(entry);
			}
		}
		return result;
	}

	private List<UUID> resolveScope() {
		if (state == null) {
			return List.of();
		}
		if (scopeAll) {
			List<UUID> all = new ArrayList<>();
			for (AreaGuiState.AreaEntry entry : state.areas()) {
				if (entry.selected()) {
					all.add(entry.uuid());
				}
			}
			return all;
		}
		if (explicitScope.isEmpty()) {
			return List.of();
		}
		List<UUID> result = new ArrayList<>(explicitScope.size());
		for (UUID uuid : explicitScope) {
			if (findEntry(uuid) != null) {
				result.add(uuid);
			}
		}
		return result;
	}

	@Nullable
	private AreaGuiState.AreaEntry singleTargetEntry() {
		List<UUID> targets = resolveScope();
		if (targets.size() != 1) {
			return null;
		}
		return findEntry(targets.get(0));
	}

	private void validateLeftScope() {
		if (leftMode == LeftMode.NONE) {
			focusedArea = null;
			return;
		}
		if (focusedArea != null && findEntry(focusedArea) == null) {
			focusedArea = null;
			doCloseLeft();
			return;
		}
		if (leftMode == LeftMode.EVENTS) {
			List<UUID> targets = resolveScope();
			if (targets.size() != 1 || commandsArea == null || !targets.get(0).equals(commandsArea) ||
					findEntry(commandsArea) == null) {
				doCloseLeft();
				return;
			}
			if (!commandsDraft && commandsGroup >= 0 && currentCommandGroup() == null) {
				leaveCommandGroupToList();
			}
			return;
		}
		if (leftMode == LeftMode.DETAILS) {
			if (focusedArea == null) {
				closeLeft();
			}
			return;
		}
		List<UUID> targets = resolveScope();
		if (targets.isEmpty()) {
			closeLeft();
			return;
		}
		if (leftMode == LeftMode.FORM && formKind == OpKind.RESTRICTIONS && targets.size() != 1) {
			closeLeft();
		}
	}

	private void onCardClicked(UUID uuid) {
		requestCommandLeave(() -> onCardClickedImpl(uuid));
	}

	private void onCardClickedImpl(UUID uuid) {
		if (uuid.equals(focusedArea) && leftMode != LeftMode.NONE) {
			closeLeft();
		} else {
			openDetails(uuid);
		}
	}

	private void openDetails(UUID uuid) {
		focusedArea = uuid;
		scopeAll = false;
		explicitScope = List.of(uuid);
		transitionLeft(LeftMode.DETAILS);
		activeInput = null;
		errorBanner = null;
		focusedId = null;
		resetScroll("left");
		syncPreview();
	}

	private void openPaletteAll() {
		if (state == null) {
			return;
		}
		focusedArea = null;
		paletteScopeAll = true;
		paletteExplicitScope = List.of();
		scopeAll = true;
		explicitScope = List.of();
		transitionLeft(LeftMode.PALETTE);
		paletteSearch.clear();
		activeInput = null;
		errorBanner = null;
		focusedId = null;
		resetScroll("left");
		syncPreview();
	}

	private void togglePaletteAll() {
		if (leftMode == LeftMode.PALETTE) {
			closeLeft();
		} else {
			openPaletteAll();
		}
	}

	private void restorePalette() {
		scopeAll = paletteScopeAll;
		explicitScope = paletteExplicitScope;
		transitionLeft(LeftMode.PALETTE);
		activeInput = null;
		errorBanner = null;
		focusedId = null;
		resetScroll("left");
	}

	private void closeLeft() {
		requestCommandLeave(this::doCloseLeft);
	}

	private void doCloseLeft() {
		transitionLeft(LeftMode.NONE);
		focusedArea = null;
		activeInput = null;
		errorBanner = null;
		focusedId = null;
		enterAction = null;
		syncPreview();
	}

	private void goBack() {
		requestCommandLeave(this::doGoBack);
	}

	private void doGoBack() {
		if (leftMode == LeftMode.NONE) {
			return;
		}
		activeInput = null;
		errorBanner = null;
		if (leftMode == LeftMode.EVENTS) {
			if (eventsMenuOpen) {
				eventsMenuOpen = false;
				focusedId = null;
				return;
			}
			if (eventsSpawnForm) {
				leaveEventsSpawnForm();
				return;
			}
			if (commandsDraft || commandsGroup >= 0) {
				leaveCommandGroupToList();
				return;
			}
			focusedId = null;
			resetScroll("left");
			if (focusedArea != null && findEntry(focusedArea) != null) {
				transitionLeft(LeftMode.DETAILS);
			} else {
				restorePalette();
			}
			return;
		}
		switch (leftMode) {
			case DETAILS -> closeLeft();
			case PALETTE -> closeLeft();
			case FORM -> {
				if (focusedArea != null && findEntry(focusedArea) != null) {
					transitionLeft(LeftMode.DETAILS);
					focusedId = null;
					resetScroll("left");
				} else {
					restorePalette();
				}
			}
			case CONFIRM -> {
				if (confirmFormKind != null) {
					formKind = confirmFormKind;
					confirmFormKind = null;
					transitionLeft(LeftMode.FORM);
					focusedId = null;
					resetScroll("left");
				} else if (focusedArea != null && findEntry(focusedArea) != null) {
					transitionLeft(LeftMode.DETAILS);
					focusedId = null;
					resetScroll("left");
				} else {
					restorePalette();
				}
			}
			default -> {
			}
		}
	}

	private void transitionLeft(LeftMode mode) {
		LeftMode previous = leftMode;
		if (mode != LeftMode.EVENTS && previous == LeftMode.EVENTS) {
			clearCommandsEditorState();
		}
		if (mode != LeftMode.NONE) {
			if (previous != LeftMode.NONE) {
				leftPageProgress = 0F;
				leftPageStart = now;
				leftPageDir = pageOrder(mode) >= pageOrder(previous) ? 1F : -1F;
			} else {
				leftPageProgress = 1F;
			}
			leftDrawMode = mode;
		} else {
			leftPageProgress = 1F;
		}
		leftMode = mode;
		float target = mode != LeftMode.NONE ? 1F : 0F;
		if (leftTarget != target) {
			leftAnimFrom = leftProgress;
			leftAnimTo = target;
			leftAnimStart = now;
			leftTarget = target;
		}
	}

	private static int pageOrder(LeftMode mode) {
		return switch (mode) {
			case FORM, EVENTS -> 2;
			case CONFIRM -> 3;
			default -> 1;
		};
	}

	private void updateLeftProgress(long frameNow) {
		float target = leftMode != LeftMode.NONE ? 1F : 0F;
		if (leftTarget != target) {
			leftAnimFrom = leftProgress;
			leftAnimTo = target;
			leftAnimStart = frameNow;
			leftTarget = target;
		}
		if (LoquatClientConfig.reducedMotion) {
			leftProgress = target;
			return;
		}
		float t = (frameNow - leftAnimStart) / (float) AreaGuiTheme.MOTION_NORMAL;
		if (t >= 1F) {
			leftProgress = target;
			return;
		}
		leftProgress = leftAnimFrom + (leftAnimTo - leftAnimFrom) * GuiDraw.easeOutCubic(t);
		leftProgress = Math.max(0F, Math.min(1F, leftProgress));
	}

	private void updateLeftPage(long frameNow) {
		if (LoquatClientConfig.reducedMotion || leftPageProgress >= 1F) {
			leftPageProgress = 1F;
			return;
		}
		float t = clamp((frameNow - leftPageStart) / (float) AreaGuiTheme.MOTION_NORMAL, 0F, 1F);
		leftPageProgress = GuiDraw.easeOutCubic(t);
	}

	private void updateIntroProgress(long frameNow) {
		if (LoquatClientConfig.reducedMotion) {
			introProgress = 1F;
			return;
		}
		float t = clamp(frameNow / (float) AreaGuiTheme.MOTION_SLOW, 0F, 1F);
		introProgress = GuiDraw.easeOutCubic(t);
	}

	private void openForm(OpKind op) {
		formKind = op;
		errorBanner = null;
		activeInput = null;
		focusedId = null;
		resetScroll("left");
		switch (op) {
			case COLOR -> {
				initColorForm();
				activeInput = hexInput;
				focusedId = "color:hex";
			}
			case TAGS -> {
				tagInput.clear();
				activeInput = tagInput;
				focusedId = "tags:input";
			}
			case PLACE -> {
				if (selectedProgram != null && (state == null || !state.programs().contains(selectedProgram))) {
					selectedProgram = null;
				}
			}
			case RESTRICTIONS -> {
				restrictInput.setValue("*");
				lastRestrictionTarget = null;
				restrictionFlags = 0;
				activeInput = restrictInput;
				focusedId = "restriction:target";
			}
			default -> {
			}
		}
		transitionLeft(LeftMode.FORM);
	}

	private void initColorForm() {
		Integer common = null;
		boolean first = true;
		boolean mixed = false;
		for (UUID uuid : resolveScope()) {
			AreaGuiState.AreaEntry entry = findEntry(uuid);
			if (entry == null) {
				continue;
			}
			int color = entry.outlineColor();
			if (first) {
				common = color;
				first = false;
			} else if (!Objects.equals(common, color)) {
				mixed = true;
			}
		}
		if (!mixed && common != null && common >= 0) {
			colorUseDefault = false;
			hexInput.setValue(String.format(Locale.ROOT, "#%06X", common & 0xFFFFFF));
			hexInput.selectAll();
		} else if (!mixed && common != null) {
			colorUseDefault = true;
			hexInput.clear();
		} else {
			colorUseDefault = false;
			hexInput.clear();
		}
	}

	private void openConfirmFromPalette(OpKind op) {
		confirmKind = op;
		confirmFormKind = null;
		transitionLeft(LeftMode.CONFIRM);
		activeInput = null;
		errorBanner = null;
		resetScroll("left");
		focusedId = confirmDanger(op) ? "left:footer:cancel" : "left:footer:submit";
	}

	private void openConfirmFromForm(OpKind op) {
		confirmKind = op;
		confirmFormKind = formKind;
		transitionLeft(LeftMode.CONFIRM);
		activeInput = null;
		errorBanner = null;
		resetScroll("left");
		focusedId = confirmDanger(op) ? "left:footer:cancel" : "left:footer:submit";
	}

	private void openPaletteAction(OpKind op) {
		switch (op) {
			case EVENTS -> openEventsPanel();
			case COLOR, TAGS, PLACE, RESTRICTIONS -> openForm(op);
			case EMPTY, DELETE -> openConfirmFromPalette(op);
			default -> {
			}
		}
	}

	private void openActionFromDetails(OpKind op) {
		if (focusedArea == null || findEntry(focusedArea) == null || AreaGuiStore.isBusy()) {
			return;
		}
		scopeAll = false;
		explicitScope = List.of(focusedArea);
		switch (op) {
			case EVENTS -> openEventsPanel();
			case COLOR, TAGS, PLACE, RESTRICTIONS -> openForm(op);
			case EMPTY, DELETE -> openConfirmFromPalette(op);
			default -> {
			}
		}
	}

	private static boolean confirmDanger(OpKind op) {
		return op == OpKind.DELETE || op == OpKind.EMPTY;
	}

	private static boolean isRootAction(OpKind op) {
		return op != OpKind.CLEAR_RESTRICTIONS;
	}

	// ---- Actions ---------------------------------------------------------------------------------

	private boolean submit(AreaGuiAction action) {
		if (AreaGuiStore.sendAction(action)) {
			errorBanner = null;
			return true;
		}
		return false;
	}

	private void submitColor() {
		Integer rgb = colorUseDefault ? Integer.valueOf(-1) : parseHexColor(hexInput.value());
		if (rgb == null) {
			return;
		}
		List<UUID> targets = resolveScope();
		if (targets.isEmpty()) {
			return;
		}
		submit(new AreaGuiAction.SetColor(targets, rgb));
	}

	@Nullable
	private String tagValidation() {
		String raw = tagInput.value();
		String trimmed = raw.trim();
		if (trimmed.isEmpty()) {
			return tr("loquat.gui.tags.blank");
		}
		if (trimmed.length() > 64) {
			return tr("loquat.gui.tags.tooLong");
		}
		return null;
	}

	private void submitAddTag() {
		if (tagValidation() != null || AreaGuiStore.pendingAction() != null) {
			return;
		}
		List<UUID> targets = resolveScope();
		if (targets.isEmpty()) {
			return;
		}
		submit(new AreaGuiAction.AddTag(targets, tagInput.value().trim()));
	}

	private void submitRemoveTag() {
		if (tagValidation() != null || AreaGuiStore.pendingAction() != null) {
			return;
		}
		List<UUID> targets = resolveScope();
		if (targets.isEmpty()) {
			return;
		}
		submit(new AreaGuiAction.RemoveTag(targets, tagInput.value().trim()));
	}

	private void removeTag(String tag) {
		if (AreaGuiStore.pendingAction() != null) {
			return;
		}
		List<UUID> targets = resolveScope();
		if (targets.isEmpty()) {
			return;
		}
		submit(new AreaGuiAction.RemoveTag(targets, tag));
	}

	private void submitRestrictions() {
		AreaGuiState.AreaEntry entry = singleTargetEntry();
		String target = restrictInput.value().trim();
		if (entry == null || target.isEmpty() || AreaGuiStore.pendingAction() != null) {
			return;
		}
		submit(new AreaGuiAction.SetRestrictions(List.of(entry.uuid()), target, restrictionFlags & 0xF));
	}

	@Nullable
	private AreaGuiAction buildConfirmAction() {
		if (confirmKind == null || state == null) {
			return null;
		}
		List<UUID> targets = resolveScope();
		if (targets.isEmpty()) {
			return null;
		}
		return switch (confirmKind) {
			case DELETE -> new AreaGuiAction.Delete(targets);
			case EMPTY -> new AreaGuiAction.Empty(targets);
			case CLEAR_RESTRICTIONS -> new AreaGuiAction.ClearRestrictions(targets);
			case PLACE -> selectedProgram == null ? null : new AreaGuiAction.Place(targets, selectedProgram);
			default -> null;
		};
	}

	private void submitConfirm() {
		if (AreaGuiStore.pendingAction() != null) {
			return;
		}
		AreaGuiAction action = buildConfirmAction();
		if (action != null) {
			submit(action);
		}
	}

	private void toggleOutline() {
		if (state == null || AreaGuiStore.pendingAction() != null) {
			return;
		}
		submit(new AreaGuiAction.SetOutlineMode(!state.outlineMode()));
	}

	private void unselect(UUID uuid) {
		requestCommandLeave(() -> doUnselect(uuid));
	}

	private void doUnselect(UUID uuid) {
		if (AreaGuiStore.pendingAction() != null) {
			return;
		}
		submit(new AreaGuiAction.Unselect(List.of(uuid)));
	}

	private void select(UUID uuid) {
		requestCommandLeave(() -> doSelect(uuid));
	}

	private void doSelect(UUID uuid) {
		if (AreaGuiStore.pendingAction() != null) {
			return;
		}
		submit(new AreaGuiAction.Select(List.of(uuid)));
	}

	private void copyUuid(UUID uuid) {
		minecraft.keyboardHandler.setClipboard(uuid.toString());
		showToast(Component.translatable("loquat.msg.copied"), false);
	}

	private void showToast(Component message, boolean error) {
		toasts.push(message, error, now);
	}

	@Nullable
	private static Integer parseHexColor(String raw) {
		String value = raw.trim();
		if (value.startsWith("#")) {
			value = value.substring(1);
		}
		if (value.length() != 6) {
			return null;
		}
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
			if (!hex) {
				return null;
			}
		}
		return Integer.parseInt(value, 16) & 0xFFFFFF;
	}

	// ---- Preview / motion ------------------------------------------------------------------------

	private void syncPreview() {
		if (closed || state == null) {
			return;
		}
		UUID target = focusedArea;
		if (hoveredCard != null && findEntry(hoveredCard) != null) {
			target = hoveredCard;
		} else if (target != null && findEntry(target) == null) {
			target = null;
		}
		if (state != lastPreviewState || !Objects.equals(target, lastPreviewFocus)) {
			lastPreviewState = state;
			lastPreviewFocus = target;
			AreaGuiPreview.set(state, target);
		}
	}

	private ScrollState scroll(String id) {
		return scrolls.computeIfAbsent(id, key -> new ScrollState());
	}

	private void resetScroll(String id) {
		ScrollState st = scroll(id);
		st.offset = 0F;
		st.target = 0F;
		st.max = 0F;
		st.fadeTop = 0F;
		st.fadeBottom = 0F;
	}

	private void updateScrollOffsets() {
		for (ScrollState st : scrolls.values()) {
			if (LoquatClientConfig.reducedMotion) {
				st.offset = st.target;
			} else {
				st.offset = GuiDraw.approach(st.offset, st.target, 18F, dt);
			}
			float clamped = clamp(st.offset, 0F, st.max);
			if (clamped != st.offset) {
				st.offset = clamped;
				st.target = clamp(st.target, 0F, st.max);
			}
		}
	}

	private static float clamp(float value, float min, float max) {
		return Math.max(min, Math.min(max, value));
	}

	// ---- Input events ----------------------------------------------------------------------------

	private static boolean isWorkbenchKey(KeyEvent event) {
		return LoquatKeyMappings.OPEN_WORKBENCH.matches(event)
				&& LoquatKeyMappings.OPEN_WORKBENCH.getKeyModifier().isActive(null);
	}

	private static boolean isWorkbenchKey(MouseButtonEvent event) {
		return LoquatKeyMappings.OPEN_WORKBENCH.matchesMouse(event)
				&& LoquatKeyMappings.OPEN_WORKBENCH.getKeyModifier().isActive(null);
	}

	private boolean handleWorkbenchKey() {
		if (leftMode == LeftMode.EVENTS && modalMessageKey != null) {
			playClick();
			dismissModal(false);
			return true;
		}
		if (leftMode == LeftMode.EVENTS && AreaGuiStore.isBusy()) {
			return true;
		}
		requestCloseGui();
		return true;
	}

	@Override
	public boolean preeditUpdated(@Nullable PreeditEvent event) {
		preeditActive = event != null;
		return false;
	}

	private void onInputEdited(TextInput input) {
		if (input == hexInput) {
			colorUseDefault = false;
		}
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (closed) {
			return false;
		}
		if (closing) {
			return true;
		}
		if (isWorkbenchKey(event)) {
			return handleWorkbenchKey();
		}
		int key = event.key();
		if (leftMode == LeftMode.EVENTS && modalMessageKey != null) {
			if (event.isEscape() || key == 259) {
				playClick();
				dismissModal(false);
				return true;
			}
			if (key == 258) {
				cycleModalFocus(event.hasShiftDown());
				return true;
			}
			if (key == 257 || key == 335) {
				if (focusedId != null && focusedId.startsWith("commands:modal:")) {
					activateFocused();
				}
				return true;
			}
			return true;
		}
		if (leftMode == LeftMode.EVENTS && AreaGuiStore.isBusy()) {
			return true;
		}
		if (AreaGuiCamera.isCapturing() || AreaGuiCamera.isPanning()) {
			if (event.isEscape()) {
				AreaGuiCamera.cancelDrags();
			}
			return true;
		}
		syncCommandSuggestions();
		if (commandInputSuggestions.keyPressed(event)) {
			return true;
		}
		if (event.isEscape()) {
			if (leftMode == LeftMode.EVENTS) {
				if (eventsMenuOpen) {
					eventsMenuOpen = false;
					focusedId = null;
				} else if (eventsSpawnForm) {
					requestCommandLeave(this::leaveEventsSpawnForm);
				} else if (commandsDraft || commandsGroup >= 0) {
					requestCommandLeave(this::leaveCommandGroupToList);
				} else {
					requestCommandLeave(this::doCloseLeft);
				}
				return true;
			}
			if (leftMode != LeftMode.NONE) {
				closeLeft();
			} else {
				closeGui();
			}
			return true;
		}
		if (key == 258) { // Tab / Shift+Tab focus cycling
			if (leftMode == LeftMode.EVENTS && activeInput != null && isCommandsInput(activeInput) &&
					isCommandsInputDirty()) {
				attemptCommitActiveCommandInput();
				return true;
			}
			cycleFocus(event.hasShiftDown());
			return true;
		}
		boolean ctrl = event.hasControlDown();
		if (key == 75 && ctrl) { // Ctrl+K: operations for all selected areas
			if (state != null && AreaGuiStore.pendingAction() == null) {
				playClick();
				requestCommandLeave(this::openPaletteAll);
			}
			return true;
		}
		if (activeInput != null) {
			switch (key) {
				case 259 -> {
					if (activeInput.backspace()) {
						onInputEdited(activeInput);
					}
				}
				case 261 -> {
					if (activeInput.delete()) {
						onInputEdited(activeInput);
					}
				}
				case 262 -> activeInput.moveRight();
				case 263 -> activeInput.moveLeft();
				case 268 -> activeInput.moveHome();
				case 269 -> activeInput.moveEnd();
				case 257, 335 -> {
					if (!preeditActive && enterAction != null) {
						playClick();
						enterAction.run();
					}
				}
				case 65 -> {
					if (ctrl) {
						activeInput.selectAll();
					}
				}
				case 86 -> {
					if (ctrl) {
						String clipboard = minecraft.keyboardHandler.getClipboard();
						if (activeInput.paste(clipboard)) {
							onInputEdited(activeInput);
						}
					}
				}
				default -> {
				}
			}
			return true;
		}
		if (key == 257 || key == 335) { // Enter
			boolean handled = false;
			if (focusedId != null) {
				handled = activateFocused();
			}
			if (!handled && defaultEnterAction != null) {
				playClick();
				defaultEnterAction.run();
			}
			return true;
		}
		if (key == 259) { // Backspace acts as a keyboard Back outside text fields
			if (leftMode != LeftMode.NONE) {
				playClick();
				goBack();
				return true;
			}
			return false;
		}
		if (key == 265 || key == 264) { // keyboard scrolling
			String scrollId = (leftMode != LeftMode.NONE && leftProgress > 0.05F) ? "left" : "right";
			ScrollState st = scroll(scrollId);
			st.target = clamp(st.target + (key == 265 ? -1F : 1F) * 44F, 0F, st.max);
			return true;
		}
		return false;
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		if (closed) {
			return false;
		}
		if (closing) {
			return true;
		}
		if (activeInput == null) {
			return false;
		}
		if (preeditActive) {
			return true;
		}
		int codepoint = event.codepoint();
		if (codepoint < 32) {
			return true;
		}
		if (activeInput.charTyped(codepoint)) {
			onInputEdited(activeInput);
		}
		return true;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (closed) {
			return false;
		}
		if (closing) {
			return true;
		}
		if (isWorkbenchKey(event)) {
			return handleWorkbenchKey();
		}
		if (AreaGuiCamera.isCapturing() || AreaGuiCamera.isPanning()) {
			return true;
		}
		lastMouseX = event.x();
		lastMouseY = event.y();
		keyboardFocusVisible = false;
		int button = event.button();
		if (leftMode == LeftMode.EVENTS) {
			if (modalMessageKey != null) {
				if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
					Hot clicked = hotAt(event.x(), event.y());
					if (clicked != null && clicked.enabled && clicked.id.startsWith("commands:modal:")) {
						focusedId = clicked.focusable ? clicked.id : focusedId;
						flashPress(clicked.id);
						playClick();
						if (clicked.action != null) {
							clicked.action.run();
						}
					}
				}
				return true;
			}
			if (AreaGuiStore.isBusy()) {
				return true;
			}
			if (commandInputSuggestions.mouseClicked(event.x(), event.y())) {
				return true;
			}
			syncCommandSuggestions();
			if (eventsMenuOpen) {
				if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
					for (int i = hits.size() - 1; i >= 0; i--) {
						Hot hot = hits.get(i);
						if (!hot.id.startsWith("events:menu:") || !hot.contains(event.x(), event.y())) {
							continue;
						}
						if (hot.enabled && hot.action != null) {
							focusedId = hot.focusable ? hot.id : focusedId;
							flashPress(hot.id);
							playClick();
							eventsMenuOpen = false;
							hot.action.run();
						}
						return true;
					}
					eventsMenuOpen = false;
				}
				return true;
			}
			if (activeInput != null && isCommandsInput(activeInput) && isCommandsInputDirty()) {
				if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
					Hot clicked = hotAt(event.x(), event.y());
					if (clicked != null && clicked.enabled && clicked.input == activeInput) {
						// Clicking inside the active field only moves the caret.
					} else if (clicked != null && clicked.enabled && discardActiveRowForHot(clicked)) {
						// Deleting the row containing the draft: let the normal handling run.
					} else if (clicked != null && clicked.enabled && clicked.action != null &&
							isCommandLeaveHot(clicked)) {
						requestCommandLeave(clicked.action);
						return true;
					} else {
						attemptCommitActiveCommandInput();
						return true;
					}
				} else {
					attemptCommitActiveCommandInput();
					return true;
				}
			}
		}
		if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && !isOverUi(event.x(), event.y())) {
			endSelectionDrag();
			activeInput = null;
			focusedId = null;
			cameraClickX = event.x();
			cameraClickY = event.y();
			cameraDragDistance = 0F;
			AreaGuiCamera.beginCapture();
			return true;
		}
		if (button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
			if (isOverUi(event.x(), event.y())) {
				return true;
			}
			endSelectionDrag();
			activeInput = null;
			focusedId = null;
			AreaGuiCamera.beginPan();
			return true;
		}
		if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
			if (!isOverUi(event.x(), event.y()) && !selecting) {
				activeInput = null;
				focusedId = null;
				selecting = true;
				if (!LoquatClient.get().isOutlineMode()) {
					LoquatClient.get().requestOutlineMode();
				}
			}
			return true;
		}
		if (button != 0) {
			return true;
		}
		double px = event.x();
		double py = event.y();
		ScrollState bar = scrollbarAt(px, py);
		if (bar != null) {
			activeInput = null;
			scrollDrag = bar;
			if (py >= bar.thumbY && py < bar.thumbY + bar.thumbH) {
				scrollDragGrab = (float) py - bar.thumbY;
			} else {
				float travel = bar.trackH - bar.thumbH;
				float ratio = travel <= 0F ? 0F : clamp(((float) py - bar.trackY - bar.thumbH / 2F) / travel, 0F, 1F);
				bar.offset = ratio * bar.max;
				bar.target = bar.offset;
				scrollDragGrab = bar.thumbH / 2F;
			}
			return true;
		}
		for (int i = hits.size() - 1; i >= 0; i--) {
			Hot hot = hits.get(i);
			if (!hot.contains(px, py)) {
				continue;
			}
			if (hot.enabled) {
				if (hot.action != null) {
					focusedId = hot.focusable ? hot.id : focusedId;
					activeInput = hot.input;
					flashPress(hot.id);
					playClick();
					hot.action.run();
				} else if (hot.input != null) {
					focusedId = hot.id;
					activeInput = hot.input;
					hot.input.moveCursorFromClick(font, (float) (px - (hot.x + 8F)), Math.max(8F, hot.w - 16F));
					caretResetAt = now;
					playClick();
				}
			} else {
				activeInput = null;
			}
			return true;
		}
		activeInput = null;
		return false;
	}

	@Override
	public void mouseMoved(double x, double y) {
		if (closed || closing || !AreaGuiCamera.isCapturing()) {
			return;
		}
		var mouse = minecraft.mouseHandler;
		double dx = mouse.getXVelocity();
		double dy = mouse.getYVelocity();
		cameraDragDistance += (float) Math.hypot(dx, dy);
		AreaGuiCamera.look(dx, dy);
	}

	private void handleWorldLeftClick(double px, double py) {
		UUID clickedArea = areaAt(px, py);
		if (clickedArea != null) {
			endSelectionDrag();
			activeInput = null;
			focusedId = null;
			requestCommandLeave(() -> openDetails(clickedArea));
			return;
		}
		if (leftMode == LeftMode.DETAILS) {
			closeLeft();
		}
		endSelectionDrag();
		activeInput = null;
		focusedId = null;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (closed) {
			return false;
		}
		if (closing) {
			return true;
		}
		if (AreaGuiCamera.isCapturing()) {
			return true;
		}
		lastMouseX = event.x();
		lastMouseY = event.y();
		if (AreaGuiCamera.isPanning()) {
			AreaGuiCamera.pan(dragX, dragY, minecraft.gameRenderer.getMainCamera().getFov(), height);
			return true;
		}
		if (dragKind != DragKind.NONE) {
			updateDragTarget(event.y());
			return true;
		}
		if (scrollDrag == null) {
			return false;
		}
		ScrollState bar = scrollDrag;
		float travel = bar.trackH - bar.thumbH;
		if (travel <= 0F) {
			return true;
		}
		float ratio = clamp(((float) event.y() - bar.trackY - scrollDragGrab) / travel, 0F, 1F);
		bar.offset = ratio * bar.max;
		bar.target = bar.offset;
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (closing) {
			return true;
		}
		if (dragKind != DragKind.NONE) {
			if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
				finishDrag();
			}
			return true;
		}
		if (event.button() == GLFW.GLFW_MOUSE_BUTTON_RIGHT && selecting) {
			endSelectionDrag();
			return true;
		}
		if (AreaGuiCamera.isCapturing()) {
			if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
				boolean click = cameraDragDistance <= CAMERA_CLICK_SLOP;
				AreaGuiCamera.endCapture();
				if (click && !closed) {
					handleWorldLeftClick(cameraClickX, cameraClickY);
				}
			}
			return true;
		}
		if (AreaGuiCamera.isPanning()) {
			if (event.button() == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
				AreaGuiCamera.endPan();
			}
			if (!closed) {
				lastMouseX = event.x();
				lastMouseY = event.y();
			}
			return true;
		}
		if (!closed) {
			lastMouseX = event.x();
			lastMouseY = event.y();
		}
		if (scrollDrag == null) {
			return false;
		}
		scrollDrag = null;
		return true;
	}

	@Nullable
	private ScrollState scrollbarAt(double px, double py) {
		if (leftMode != LeftMode.NONE && leftProgress > 0.05F && leftW > 0) {
			ScrollState left = scrolls.get("left");
			if (left != null && left.containsScrollbar(px, py)) {
				return left;
			}
		}
		ScrollState right = scrolls.get("right");
		return right != null && right.containsScrollbar(px, py) ? right : null;
	}

	@Override
	public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		if (closed) {
			return false;
		}
		if (closing) {
			return true;
		}
		if (AreaGuiCamera.isCapturing()) {
			AreaGuiCamera.zoom(scrollY);
			return true;
		}
		lastMouseX = x;
		lastMouseY = y;
		if (commandInputSuggestions.mouseScrolled(x, y, scrollY)) {
			return true;
		}
		syncCommandSuggestions();
		if (leftMode == LeftMode.EVENTS && eventsMenuOpen) {
			eventsMenuOpen = false;
		}
		float delta = (float) -scrollY * 28F;
		if (leftMode != LeftMode.NONE && leftProgress > 0.05F && x >= leftX && x < leftX + leftW && y >= leftY && y < leftY + leftH) {
			ScrollState st = scroll("left");
			st.target = clamp(st.target + delta, 0F, st.max);
			return true;
		}
		if (x >= rightX && x < rightX + rightW && y >= rightY && y < rightY + rightH) {
			ScrollState st = scroll("right");
			st.target = clamp(st.target + delta, 0F, st.max);
			return true;
		}
		if (scrollY != 0.0D) {
			AreaGuiCamera.zoom(scrollY);
			return true;
		}
		return false;
	}

	public boolean isSelecting() {
		return selecting;
	}

	private void endSelectionDrag() {
		if (!selecting) {
			return;
		}
		selecting = false;
		LoquatClient.get().endAimDrag();
	}

	private boolean isOverUi(double px, double py) {
		if (commandInputSuggestions.contains(px, py)) {
			return true;
		}
		if ((leftMode != LeftMode.NONE || leftProgress > 0.002F) && leftW > 0) {
			float leftEdge = leftX - ((1F - leftProgress) + exitAmount) * AreaGuiTheme.PANEL_SLIDE;
			if (px >= leftEdge && px < leftEdge + leftW && py >= leftY && py < leftY + leftH) {
				return true;
			}
		}
		if (rightW > 0) {
			float rightEdge = rightX + ((1F - introProgress) + exitAmount) * AreaGuiTheme.PANEL_SLIDE;
			if (px >= rightEdge && px < rightEdge + rightW && py >= rightY && py < rightY + rightH) {
				return true;
			}
		}
		return false;
	}

	@Nullable
	public Vec3 hoverRayDirection(Camera camera) {
		if (closed || closing || AreaGuiCamera.isCapturing()) {
			return null;
		}
		Minecraft minecraft = Minecraft.getInstance();
		var window = minecraft.getWindow();
		double mouseX = minecraft.mouseHandler.getScaledXPos(window);
		double mouseY = minecraft.mouseHandler.getScaledYPos(window);
		if (isOverUi(mouseX, mouseY)) {
			return null;
		}
		return rayDirection(camera, mouseX, mouseY);
	}

	private Vec3 rayDirection(Camera camera, double mouseX, double mouseY) {
		var window = Minecraft.getInstance().getWindow();
		double guiWidth = window.getGuiScaledWidth();
		double guiHeight = window.getGuiScaledHeight();
		float tanHalfFov = (float) Math.tan(Math.toRadians(camera.getFov()) / 2.0D);
		double aspect = (double) window.getWidth() / window.getHeight();
		double normalizedX = mouseX / guiWidth * 2.0D - 1.0D;
		double normalizedY = 1.0D - mouseY / guiHeight * 2.0D;
		double rightScale = normalizedX * tanHalfFov * aspect;
		double upScale = normalizedY * tanHalfFov;
		var forward = camera.forwardVector();
		var left = camera.leftVector();
		var up = camera.upVector();
		return new Vec3(
				forward.x() - left.x() * rightScale + up.x() * upScale,
				forward.y() - left.y() * rightScale + up.y() * upScale,
				forward.z() - left.z() * rightScale + up.z() * upScale).normalize();
	}

	@Nullable
	private UUID areaAt(double px, double py) {
		if (state == null) {
			return null;
		}
		Camera camera = minecraft.gameRenderer.getMainCamera();
		Vec3 from = camera.position();
		Vec3 direction = rayDirection(camera, px, py);
		Vec3 to = from.add(direction.scale(128));
		UUID nearest = null;
		double nearestDist = Double.MAX_VALUE;
		for (AreaGuiState.AreaEntry entry : state.areas()) {
			for (AABB box : entry.boxes()) {
				Optional<Vec3> hit = box.clip(from, to);
				if (hit.isPresent()) {
					double dist = hit.get().distanceToSqr(from);
					if (dist < nearestDist) {
						nearestDist = dist;
						nearest = entry.uuid();
					}
				}
			}
		}
		return nearest;
	}

	private void cycleFocus(boolean backward) {
		if (focusables.isEmpty()) {
			return;
		}
		keyboardFocusVisible = true;
		int index = -1;
		for (int i = 0; i < focusables.size(); i++) {
			if (focusables.get(i).id.equals(focusedId)) {
				index = i;
				break;
			}
		}
		int next;
		if (backward) {
			next = index <= 0 ? focusables.size() - 1 : index - 1;
		} else {
			next = index < 0 || index >= focusables.size() - 1 ? 0 : index + 1;
		}
		Hot hot = focusables.get(next);
		focusedId = hot.id;
		activeInput = hot.input;
		if (hot.input != null) {
			caretResetAt = now;
		}
	}

	private void cycleModalFocus(boolean backward) {
		List<Hot> modalFocusables = new ArrayList<>();
		for (Hot hot : focusables) {
			if (hot.id.startsWith("commands:modal:")) {
				modalFocusables.add(hot);
			}
		}
		if (modalFocusables.isEmpty()) {
			return;
		}
		keyboardFocusVisible = true;
		int index = -1;
		for (int i = 0; i < modalFocusables.size(); i++) {
			if (modalFocusables.get(i).id.equals(focusedId)) {
				index = i;
				break;
			}
		}
		int next;
		if (backward) {
			next = index <= 0 ? modalFocusables.size() - 1 : index - 1;
		} else {
			next = index < 0 || index >= modalFocusables.size() - 1 ? 0 : index + 1;
		}
		focusedId = modalFocusables.get(next).id;
		activeInput = null;
	}

	private boolean activateFocused() {
		if (focusedId == null) {
			return false;
		}
		Hot target = null;
		for (int i = hits.size() - 1; i >= 0; i--) {
			Hot hot = hits.get(i);
			if (hot.id.equals(focusedId)) {
				target = hot;
				break;
			}
		}
		if (target == null || !target.enabled) {
			return false;
		}
		if (target.input != null) {
			activeInput = target.input;
			caretResetAt = now;
			return true;
		}
		if (target.action != null) {
			activeInput = null;
			flashPress(target.id);
			playClick();
			target.action.run();
			return true;
		}
		return false;
	}

	private void playClick() {
		if (!LoquatClientConfig.sounds) {
			return;
		}
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.player == null) {
			return;
		}
		minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F, 0.16F));
	}

	// ---- Layout / drawing primitives -------------------------------------------------------------

	private void layout() {
		boolean dense = width < 700 || height < 420;
		int margin = dense ? 8 : AreaGuiTheme.OUTER_MARGIN;
		int gap = dense ? 6 : AreaGuiTheme.PANEL_GAP;
		int available = Math.max(0, width - margin * 2);
		int panelH = Math.max(0, height - margin * 2);
		// Auto GUI scale often leaves only ~480x270 logical pixels. Shrink both panels continuously instead of
		// using fixed desktop-sized widths, so the middle of the screen keeps showing the world.
		float widthT = clamp((width - 420F) / (900F - 420F), 0F, 1F);
		int preferredRight = Math.round(lerp(148F, AreaGuiTheme.RIGHT_PANEL_WIDTH, widthT));
		int preferredLeft = Math.round(lerp(204F, AreaGuiTheme.LEFT_PANEL_WIDTH, widthT));
		int baseRight = Math.min(preferredRight, available);
		boolean leftReserved = leftMode != LeftMode.NONE || leftProgress > 0.002F;
		if (leftReserved) {
			int remaining = Math.max(0, available - gap - baseRight);
			int minLeft = Math.min(180, available);
			if (remaining < minLeft) {
				int deficit = minLeft - remaining;
				int take = Math.min(deficit, Math.max(0, baseRight - 132));
				baseRight -= take;
				remaining = Math.max(0, available - gap - baseRight);
			}
			leftW = Math.min(preferredLeft, remaining);
		} else {
			leftW = 0;
		}
		rightW = baseRight;
		rightX = width - rightW;
		rightY = margin;
		rightH = panelH;
		leftX = margin;
		leftY = margin;
		leftH = panelH;
	}

	private static float lerp(float from, float to, float t) {
		return from + (to - from) * t;
	}

	private void renderFrameSetup(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		g = graphics;
		boolean captured = AreaGuiCamera.isCapturing();
		mx = captured || closing ? -1 : mouseX;
		my = captured || closing ? -1 : mouseY;
		long realNow = Util.getMillis();
		if (lastFrameAt == 0L) {
			lastFrameAt = realNow - 16L;
		}
		float realDt = Math.min(0.1F, Math.max(0.001F, (realNow - lastFrameAt) / 1000F));
		lastFrameAt = realNow;
		dt = realDt / LoquatClientConfig.animationSlowdownFactor();
		if (closing) {
			closeProgress = Math.min(1F, closeProgress + dt * 1000F / AreaGuiTheme.MOTION_EXIT);
			exitAmount = GuiDraw.easeInCubic(closeProgress);
		} else {
			exitAmount = 0F;
		}
		eventsMenuAmount = toggle("events:menu", eventsMenuOpen);
		animClock += dt * 1000.0;
		now = Math.round(animClock);
		updateLeftProgress(now);
		updateLeftPage(now);
		updateIntroProgress(now);
		updateScrollOffsets();
		layout();
		hits.clear();
		focusables.clear();
		dragRows.clear();
		enterAction = null;
		defaultEnterAction = null;
		hoveredCard = null;
		layerAlpha = 1F;
		suppressHits = closing;
		eventsAddH = 0F;
		commandSuggestionAnchorValid = false;
		clipX0 = 0F;
		clipY0 = 0F;
		clipX1 = width;
		clipY1 = height;
		if (state != null) {
			syncTransientRefs();
		}
		hoveredWorldArea = null;
		if (state != null && !captured && !AreaGuiCamera.isPanning() && mx >= 0 && my >= 0 &&
				mx < width && my < height && !isOverUi(mx, my)) {
			hoveredWorldArea = areaAt(mx, my);
		}
		commandInputSuggestions.invalidateLayout();
	}

	private void syncTransientRefs() {
		if (state == null || (leftMode != LeftMode.FORM && leftMode != LeftMode.CONFIRM)) {
			return;
		}
		if (selectedProgram != null && !state.programs().contains(selectedProgram)) {
			selectedProgram = null;
		}
		if (selectedSpawner != null && !state.spawners().contains(selectedSpawner)) {
			selectedSpawner = null;
		}
		if (selectedDifficulty != null && !state.difficulties().contains(selectedDifficulty)) {
			selectedDifficulty = null;
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		if (closed) {
			return;
		}
		if (!AreaGuiCamera.isCapturing() && !closing) {
			lastMouseX = mouseX;
			lastMouseY = mouseY;
		}
		renderFrameSetup(graphics, mouseX, mouseY);
		if (closing && closeProgress >= 1F) {
			if (!closeFinishScheduled) {
				closeFinishScheduled = true;
				Minecraft.getInstance().execute(this::finishClose);
			}
			return;
		}
		syncCommandSuggestions();
		renderRightPanel();
		if (leftMode != LeftMode.NONE || leftProgress > 0.002F) {
			renderLeftPanel();
		}
		layerAlpha = 1F;
		suppressHits = false;
		float exitAlpha = 1F - exitAmount;
		if (leftMode == LeftMode.EVENTS && leftDrawMode == LeftMode.EVENTS && eventsMenuAmount > 0.002F && exitAlpha > 0.002F) {
			renderEventsMenu(eventsMenuAmount * exitAlpha);
		}
		if (!closing) {
			renderCommandSuggestions();
		}
		toasts.render(graphics, font, width, mx, my, now, dt, exitAlpha);
		renderCameraHint();
		syncPreview();
		if (!closing) {
			drawTooltip();
		}
	}

	private void renderCameraHint() {
		if (g == null || AreaGuiCamera.isCapturing() || AreaGuiCamera.isPanning()) {
			return;
		}
		float leftEdge = (leftMode != LeftMode.NONE || leftProgress > 0.002F)
				? leftX - ((1F - leftProgress) + exitAmount) * AreaGuiTheme.PANEL_SLIDE + leftW
				: 0F;
		float rightEdge = rightW > 0 ? rightX + ((1F - introProgress) + exitAmount) * AreaGuiTheme.PANEL_SLIDE : width;
		float available = rightEdge - leftEdge;
		if (available <= 24F) {
			return;
		}
		String text = tr("loquat.gui.camera.hint");
		int textWidth = font.width(text);
		if (textWidth + 16F > available) {
			text = tr("loquat.gui.camera.hint.short");
			textWidth = font.width(text);
			if (textWidth + 16F > available) {
				return;
			}
		}
		float centerX = (leftEdge + rightEdge) / 2F;
		float pillW = textWidth + 16F;
		float pillH = 14F;
		float x = Math.round(centerX - pillW / 2F);
		float y = Math.round(height - 42F - pillH);
		float hintAlpha = 1F - exitAmount;
		GuiDraw.fillRounded(
				g,
				x,
				y,
				Math.round(pillW),
				Math.round(pillH),
				5F,
				GuiDraw.mulAlpha(AreaGuiTheme.PANEL_INSET, hintAlpha));
		g.text(
				font,
				text,
				Math.round(centerX - textWidth / 2F),
				Math.round(y + 3F),
				GuiDraw.mulAlpha(AreaGuiTheme.TEXT_MUTED, hintAlpha));
	}

	private void drawTooltip() {
		if (g == null) {
			return;
		}
		Hot hovered = null;
		for (int i = hits.size() - 1; i >= 0; i--) {
			Hot hot = hits.get(i);
			if (hot.tooltip != null && hot.contains(mx, my)) {
				hovered = hot;
				break;
			}
		}
		tooltip.render(
				g,
				font,
				hovered != null ? hovered.id : null,
				hovered != null ? hovered.tooltip : null,
				hovered != null ? hovered.x : 0F,
				hovered != null ? hovered.y : 0F,
				hovered != null ? hovered.w : 0F,
				hovered != null ? hovered.h : 0F,
				width,
				height,
				dt);
	}

	private int a(int color) {
		if (layerAlpha >= 0.999F) {
			return color;
		}
		float alpha = ((color >>> 24) & 0xFF) / 255F * layerAlpha;
		return GuiDraw.withAlpha(color, alpha);
	}

	private void box(float x, float y, float w, float h, float radius, int color) {
		if (w <= 0F || h <= 0F) {
			return;
		}
		GuiDraw.fillRounded(g, x, y, Math.round(w), Math.round(h), radius, a(color));
	}

	private void insetBox(float x, float y, float w, float h, int fill) {
		box(x, y, w, h, AreaGuiTheme.CARD_RADIUS, fill);
	}

	private void elevation(float x, float y, float w, float h, float radius, float strength) {
		for (int spread = 4; spread >= 1; spread--) {
			float offsetY = 1.5F + spread * 0.65F;
			box(
					x - spread,
					y - spread + offsetY,
					w + spread * 2F,
					h + spread * 2F,
					radius + spread,
					GuiDraw.withAlpha(AreaGuiTheme.SHADOW, 0.055F * strength));
		}
	}

	private float[] clip(float x0, float y0, float x1, float y1) {
		float[] old = {clipX0, clipY0, clipX1, clipY1};
		int ix0 = Math.round(Math.max(0F, Math.min(x0, x1)));
		int iy0 = Math.round(Math.max(0F, Math.min(y0, y1)));
		int ix1 = Math.round(Math.max(0F, Math.min(width, Math.max(x0, x1))));
		int iy1 = Math.round(Math.max(0F, Math.min(height, Math.max(y0, y1))));
		g.enableScissor(ix0, iy0, ix1, iy1);
		clipX0 = ix0;
		clipY0 = iy0;
		clipX1 = ix1;
		clipY1 = iy1;
		return old;
	}

	private void unclip(float[] old) {
		g.disableScissor();
		clipX0 = old[0];
		clipY0 = old[1];
		clipX1 = old[2];
		clipY1 = old[3];
	}

	private void addHot(
			String id,
			float x,
			float y,
			float w,
			float h,
			boolean enabled,
			boolean focusable,
			@Nullable TextInput input,
			@Nullable List<Component> tooltip,
			@Nullable Runnable action
	) {
		if (suppressHits) {
			return;
		}
		float x0 = Math.max(x, clipX0);
		float y0 = Math.max(y, clipY0);
		float x1 = Math.min(x + w, clipX1);
		float y1 = Math.min(y + h, clipY1);
		if (x1 <= x0 || y1 <= y0) {
			return;
		}
		Hot hot = new Hot(id, x0, y0, x1 - x0, y1 - y0, enabled, focusable, input, tooltip, action);
		hits.add(hot);
		if (focusable && enabled) {
			focusables.add(hot);
		}
	}

	private float hover(String id, float x, float y, float w, float h, boolean enabled) {
		boolean over = enabled && mx >= x && mx < x + w && my >= y && my < y + h && mx >= clipX0 && mx < clipX1 && my >= clipY0 && my < clipY1;
		return hoverAmount(id, over);
	}

	private float hoverAmount(String id, boolean over) {
		float target = over ? 1F : 0F;
		float current = hoverAmounts.getOrDefault(id, 0F);
		float next = LoquatClientConfig.reducedMotion ? target : GuiDraw.approach(current, target, 18F, dt);
		if (next <= 0.002F) {
			hoverAmounts.remove(id);
			next = 0F;
		} else {
			hoverAmounts.put(id, next);
		}
		return next;
	}

	/**
	 * Animates toggle-like state (active icon buttons, switches, selections) between off and on. The first call
	 * snaps to the initial state so restoring a session never plays a fake activation; later changes ease in.
	 */
	private float toggle(String id, boolean on) {
		float target = on ? 1F : 0F;
		float current = toggleAmounts.getOrDefault(id, target);
		if (LoquatClientConfig.reducedMotion) {
			toggleAmounts.put(id, target);
			return target;
		}
		float next = GuiDraw.approach(current, target, 18F, dt);
		if (Math.abs(next - target) < 0.002F) {
			toggleAmounts.put(id, target);
			return target;
		}
		toggleAmounts.put(id, next);
		return next;
	}

	private void flashPress(String id) {
		if (!LoquatClientConfig.reducedMotion) {
			pressStarts.put(id, now);
		}
	}

	private float press(String id) {
		Long start = pressStarts.get(id);
		if (start == null) {
			return 0F;
		}
		if (LoquatClientConfig.reducedMotion) {
			pressStarts.remove(id);
			return 0F;
		}
		long elapsed = now - start;
		if (elapsed >= AreaGuiTheme.MOTION_FAST) {
			pressStarts.remove(id);
			return 0F;
		}
		float t = clamp(elapsed / (float) AreaGuiTheme.MOTION_FAST, 0F, 1F);
		return 1F - GuiDraw.easeOutCubic(t);
	}

	private boolean isFocused(String id) {
		return id.equals(focusedId);
	}

	private void focusRing(float x, float y, float w, float h) {
		if (!keyboardFocusVisible) {
			return;
		}
		int color = a(AreaGuiTheme.FOCUS_RING);
		int x0 = Math.round(x);
		int y0 = Math.round(y);
		int x1 = Math.round(x + w);
		int y1 = Math.round(y + h);
		g.fill(x0, y0, x1, y0 + 1, color);
		g.fill(x0, y1 - 1, x1, y1, color);
		g.fill(x0, y0 + 1, x0 + 1, y1 - 1, color);
		g.fill(x1 - 1, y0 + 1, x1, y1 - 1, color);
	}

	private void text(String value, float x, float y, int color) {
		GuiDraw.text(g, font, value, Math.round(x), Math.round(y), a(color));
	}

	private void textBold(String value, float x, float y, int color) {
		GuiDraw.text(g, font, "§l" + value, Math.round(x), Math.round(y), a(color));
	}

	private void sectionLabel(String value, float x, float y) {
		textBold(value, x, y, AreaGuiTheme.TEXT_SECONDARY);
	}

	private void textCentered(String value, float centerX, float y, int color) {
		GuiDraw.text(g, font, value, Math.round(centerX - font.width(value) / 2F), Math.round(y), a(color));
	}

	private void textRight(String value, float rightX, float y, int color) {
		GuiDraw.text(g, font, value, Math.round(rightX - font.width(value)), Math.round(y), a(color));
	}

	private void textTrunc(String value, float x, float y, float maxWidth, int color) {
		GuiDraw.text(g, font, GuiDraw.truncate(font, value, Math.max(0, Math.round(maxWidth))), Math.round(x), Math.round(y), a(color));
	}

	private void textTruncBold(String value, float x, float y, float maxWidth, int color) {
		GuiDraw.text(
				g,
				font,
				"§l" + GuiDraw.truncateBold(font, value, Math.max(0, Math.round(maxWidth))),
				Math.round(x),
				Math.round(y),
				a(color));
	}

	private void icon(UiIcon icon, float x, float y, int color) {
		icon.draw(g, Math.round(x), Math.round(y), a(color));
	}

	private List<FormattedCharSequence> wrapLines(String value, float maxWidth) {
		return font.split(Component.literal(value), Math.max(16, Math.round(maxWidth)));
	}

	private float drawWrapped(String value, float x, float y, float maxWidth, int color) {
		float yy = y;
		for (FormattedCharSequence line : wrapLines(value, maxWidth)) {
			g.text(font, line, Math.round(x), Math.round(yy), a(color), false);
			yy += font.lineHeight + 1;
		}
		return yy;
	}

	private void drawSpinner(float centerX, float centerY, int color) {
		int phase = LoquatClientConfig.reducedMotion ? 0 : (int) ((now / 110L) % 4L);
		int[] dx = {-4, 2, 2, -4};
		int[] dy = {-4, -4, 2, 2};
		for (int i = 0; i < 4; i++) {
			int age = (i - phase + 4) % 4;
			float alpha = switch (age) {
				case 0 -> 1F;
				case 1 -> 0.62F;
				case 2 -> 0.36F;
				default -> 0.18F;
			};
			int c = a(GuiDraw.withAlpha(color, alpha));
			int px = Math.round(centerX) + dx[i];
			int py = Math.round(centerY) + dy[i];
			g.fill(px, py, px + 2, py + 2, c);
		}
	}

	private void drawScrollbar(float x, float y, float h, ScrollState st, float contentH, float viewportH) {
		float w = AreaGuiTheme.SCROLLBAR_WIDTH;
		if (contentH <= viewportH + 0.5F || viewportH <= 0F || h <= 0F) {
			st.scrollable = false;
			if (scrollDrag == st) {
				scrollDrag = null;
			}
			return;
		}
		float max = Math.max(1F, contentH - viewportH);
		float thumbH = Math.max(18F, h * Math.min(1F, viewportH / contentH));
		float t = clamp(st.offset / max, 0F, 1F);
		float thumbY = y + (h - thumbH) * t;
		st.trackX = x;
		st.trackY = y;
		st.trackH = h;
		st.thumbY = thumbY;
		st.thumbH = thumbH;
		st.scrollable = true;
		float hitW = w + 8F;
		float centerX = x + w / 2F;
		boolean hot = scrollDrag == st
				|| (mx >= centerX - hitW / 2F && mx < centerX + hitW / 2F && my >= y && my < y + h);
		box(x, y, w, h, w / 2F, hot ? GuiDraw.withAlpha(AreaGuiTheme.TEXT_MUTED, 0.28F) : AreaGuiTheme.SCROLL_TRACK);
		box(
				x,
				thumbY,
				w,
				thumbH,
				w / 2F,
				GuiDraw.withAlpha(hot ? AreaGuiTheme.TEXT : AreaGuiTheme.TEXT_MUTED, hot ? 0.9F : 0.7F));
	}

	private void updateScroll(ScrollState st, float contentHeight, float viewportHeight) {
		st.max = Math.max(0F, contentHeight - viewportHeight);
		st.target = clamp(st.target, 0F, st.max);
		if (st.offset > st.max) {
			st.offset = st.max;
		}
	}

	private static int dangerSurface(float hover) {
		return GuiDraw.mix(
				GuiDraw.mix(AreaGuiTheme.CONTROL, AreaGuiTheme.DANGER, 0.24F),
				GuiDraw.mix(AreaGuiTheme.CONTROL_HOVER, AreaGuiTheme.DANGER, 0.38F),
				hover);
	}

	private static int dangerSurfaceDisabled() {
		return GuiDraw.mix(AreaGuiTheme.CONTROL_DISABLED, AreaGuiTheme.DANGER, 0.10F);
	}

	private static int dangerBadgeSurface(float hover) {
		return GuiDraw.mix(
				GuiDraw.mix(AreaGuiTheme.CONTROL, AreaGuiTheme.DANGER, 0.18F),
				GuiDraw.mix(AreaGuiTheme.CONTROL_HOVER, AreaGuiTheme.DANGER, 0.28F),
				hover);
	}

	private static int dangerBadgeSurfaceDisabled() {
		return GuiDraw.mix(AreaGuiTheme.CONTROL_DISABLED, AreaGuiTheme.DANGER, 0.14F);
	}

	private static int dangerForeground() {
		return GuiDraw.mix(AreaGuiTheme.TEXT, AreaGuiTheme.DANGER, 0.28F);
	}

	/**
	 * Paints a background-to-transparent veil over the clipped content whenever more content remains above or below.
	 * Call while the viewport scissor is still active, before the scrollbar is drawn so the bar stays crisp.
	 */
	private void drawScrollFades(float x0, float x1, float top, float bottom, ScrollState st) {
		float topTarget = st.max > 0.5F && st.offset > 0.5F ? 1F : 0F;
		float bottomTarget = st.max > 0.5F && st.offset < st.max - 0.5F ? 1F : 0F;
		if (LoquatClientConfig.reducedMotion) {
			st.fadeTop = topTarget;
			st.fadeBottom = bottomTarget;
		} else {
			st.fadeTop = GuiDraw.approach(st.fadeTop, topTarget, 18F, dt);
			st.fadeBottom = GuiDraw.approach(st.fadeBottom, bottomTarget, 18F, dt);
		}
		if (st.fadeTop <= 0.002F) {
			st.fadeTop = 0F;
		}
		if (st.fadeBottom <= 0.002F) {
			st.fadeBottom = 0F;
		}
		float viewportH = bottom - top;
		if (viewportH <= 0F || (st.fadeTop <= 0F && st.fadeBottom <= 0F)) {
			return;
		}
		float fadeH = Math.min(AreaGuiTheme.SCROLL_FADE, viewportH * 0.4F);
		int base = a(AreaGuiTheme.PANEL);
		int ix0 = Math.round(x0);
		int ix1 = Math.round(x1);
		if (st.fadeTop > 0F) {
			int solid = GuiDraw.mulAlpha(base, st.fadeTop);
			g.fillGradient(ix0, Math.round(top), ix1, Math.round(top + fadeH), solid, solid & 0x00FFFFFF);
		}
		if (st.fadeBottom > 0F) {
			int solid = GuiDraw.mulAlpha(base, st.fadeBottom);
			g.fillGradient(ix0, Math.round(bottom - fadeH), ix1, Math.round(bottom), solid & 0x00FFFFFF, solid);
		}
	}

	// ---- Controls --------------------------------------------------------------------------------

	private void drawButton(
			String id,
			float x,
			float y,
			float w,
			float h,
			String label,
			@Nullable UiIcon icon,
			@Nullable String trailing,
			int style,
			boolean enabled,
			boolean spinner,
			@Nullable List<Component> tooltip,
			@Nullable Runnable action
	) {
		float hover = hover(id, x, y, w, h, enabled);
		float pressed = press(id);
		int bg;
		int fg;
		int leadColor;
		int trailingColor;
		if (!enabled) {
			if (style == STYLE_PRIMARY) {
				bg = GuiDraw.mix(AreaGuiTheme.CONTROL_DISABLED, AreaGuiTheme.ACCENT, 0.16F);
			} else if (style == STYLE_DANGER) {
				bg = dangerSurfaceDisabled();
			} else {
				bg = AreaGuiTheme.CONTROL_DISABLED;
			}
			fg = AreaGuiTheme.TEXT_DISABLED;
			leadColor = AreaGuiTheme.TEXT_DISABLED;
			trailingColor = AreaGuiTheme.TEXT_DISABLED;
		} else if (style == STYLE_PRIMARY) {
			bg = GuiDraw.mix(AreaGuiTheme.ACCENT, AreaGuiTheme.WHITE, hover * 0.35F);
			fg = AreaGuiTheme.TEXT_ON_ACCENT;
			leadColor = AreaGuiTheme.TEXT_ON_ACCENT;
			trailingColor = GuiDraw.withAlpha(AreaGuiTheme.TEXT_ON_ACCENT, 0.62F);
		} else if (style == STYLE_DANGER) {
			bg = dangerSurface(hover);
			fg = dangerForeground();
			leadColor = AreaGuiTheme.DANGER;
			trailingColor = AreaGuiTheme.TEXT_SECONDARY;
		} else {
			bg = GuiDraw.mix(AreaGuiTheme.CONTROL, AreaGuiTheme.CONTROL_HOVER, hover);
			fg = GuiDraw.mix(AreaGuiTheme.TEXT_SECONDARY, AreaGuiTheme.TEXT, hover);
			leadColor = fg;
			trailingColor = GuiDraw.mix(AreaGuiTheme.TEXT_MUTED, AreaGuiTheme.TEXT_SECONDARY, hover);
		}
		if (pressed > 0F && enabled) {
			float mix = style == STYLE_PRIMARY ? pressed * 0.30F : pressed * 0.55F;
			bg = GuiDraw.mix(bg, AreaGuiTheme.CONTROL_PRESSED, mix);
		}
		box(x, y, w, h, AreaGuiTheme.CONTROL_RADIUS, bg);

		float leading = icon != null ? 17F : spinner ? 15F : 0F;
		float trailingW = trailing != null ? font.width(trailing) + 10F : 0F;
		float maxLabelW = Math.max(0F, w - trailingW - leading - 12F);
		String shown = GuiDraw.truncate(font, label, Math.round(maxLabelW));
		float labelW = font.width(shown);
		float contentW = leading + labelW;
		float startX;
		if (trailing != null) {
			float availableW = w - trailingW - 12F;
			startX = x + 6F + (availableW - contentW) / 2F;
		} else {
			startX = x + (w - contentW) / 2F;
		}
		float centerY = y + h / 2F;
		float pressOffset = pressed * 1F;
		if (spinner) {
			int spinnerColor = !enabled
					? AreaGuiTheme.TEXT_SECONDARY
					: style == STYLE_PRIMARY ? AreaGuiTheme.TEXT_ON_ACCENT : style == STYLE_DANGER ? AreaGuiTheme.DANGER : AreaGuiTheme.ACCENT;
			drawSpinner(startX + 4.5F, centerY + pressOffset, spinnerColor);
		} else if (icon != null) {
			icon(icon, startX, centerY - 6F + pressOffset, leadColor);
		}
		text(shown, startX + leading, centerY - 4F + pressOffset, fg);
		if (trailing != null) {
			textRight(trailing, x + w - 8F, centerY - 4F + pressOffset, trailingColor);
		}
		if (isFocused(id) && enabled) {
			focusRing(x - 1F, y - 1F, w + 2F, h + 2F);
		}
		boolean clickable = enabled && action != null;
		addHot(id, x, y, w, h, clickable, true, null, tooltip, clickable ? action : null);
	}

	private void drawIconButton(
			String id,
			float x,
			float y,
			UiIcon icon,
			@Nullable List<Component> tooltip,
			boolean enabled,
			boolean active,
			boolean spinner,
			@Nullable Runnable action
	) {
		float size = AreaGuiTheme.SMALL_CONTROL_HEIGHT;
		float hover = hover(id, x, y, size, size, enabled);
		float pressed = press(id);
		float activeAmount = toggle("icon:" + id, active);
		int bg;
		int fg;
		if (!enabled) {
			bg = GuiDraw.mix(
					AreaGuiTheme.CONTROL_DISABLED,
					GuiDraw.mix(AreaGuiTheme.CONTROL_DISABLED, AreaGuiTheme.ACCENT, 0.20F),
					activeAmount);
			fg = AreaGuiTheme.TEXT_DISABLED;
		} else {
			int idleBg = GuiDraw.mix(AreaGuiTheme.CONTROL, AreaGuiTheme.CONTROL_HOVER, hover);
			int activeBg = GuiDraw.mix(AreaGuiTheme.ACCENT, AreaGuiTheme.WHITE, hover * 0.35F);
			bg = GuiDraw.mix(idleBg, activeBg, activeAmount);
			int idleFg = GuiDraw.mix(AreaGuiTheme.TEXT_SECONDARY, AreaGuiTheme.TEXT, hover);
			fg = GuiDraw.mix(idleFg, AreaGuiTheme.TEXT_ON_ACCENT, activeAmount);
		}
		if (pressed > 0F && enabled) {
			bg = GuiDraw.mix(bg, AreaGuiTheme.CONTROL_PRESSED, pressed * (0.35F + 0.25F * activeAmount));
		}
		box(x, y, size, size, AreaGuiTheme.CONTROL_RADIUS, bg);
		float pressOffset = pressed * 1F;
		if (spinner) {
			int spinnerColor = !enabled
					? AreaGuiTheme.TEXT_SECONDARY
					: GuiDraw.mix(AreaGuiTheme.ACCENT, AreaGuiTheme.TEXT_ON_ACCENT, activeAmount);
			drawSpinner(
					x + size / 2F,
					y + size / 2F + pressOffset,
					spinnerColor);
		} else {
			icon(icon, x + (size - 12F) / 2F, y + (size - 12F) / 2F + pressOffset, fg);
		}
		if (isFocused(id) && enabled) {
			focusRing(x - 1F, y - 1F, size + 2F, size + 2F);
		}
		boolean clickable = enabled && action != null;
		addHot(id, x, y, size, size, clickable, true, null, tooltip, clickable ? action : null);
	}

	private float drawTextInput(
			String id,
			float x,
			float y,
			float w,
			TextInput input,
			String placeholder,
			@Nullable List<Component> tooltip,
			@Nullable Runnable onEnter
	) {
		float h = AreaGuiTheme.CONTROL_HEIGHT;
		boolean focused = activeInput == input;
		float hover = hover(id, x, y, w, h, true);
		int bg = focused
				? GuiDraw.mix(AreaGuiTheme.CONTROL_HOVER, AreaGuiTheme.ACCENT, 0.06F)
				: GuiDraw.mix(AreaGuiTheme.PANEL_INSET, AreaGuiTheme.CONTROL, hover * 0.8F);
		box(x, y, w, h, AreaGuiTheme.CONTROL_RADIUS, bg);
		float textX = x + 8F;
		float textY = y + Math.round((h - 9F) / 2F);
		float maxW = Math.max(8F, w - 16F);
		int color = focused ? AreaGuiTheme.TEXT : AreaGuiTheme.TEXT_SECONDARY;
		String value = input.value();
		if (value.isEmpty()) {
			if (focused) {
				drawCaret(textX, textY);
			} else {
				textTrunc(placeholder, textX, textY, maxW, AreaGuiTheme.TEXT_MUTED);
			}
		} else {
			drawInputValue(input, textX, textY, maxW, color, focused);
		}
		if (isFocused(id)) {
			focusRing(x - 1F, y - 1F, w + 2F, h + 2F);
		}
		addHot(id, x, y, w, h, true, true, input, tooltip, null);
		if (focused) {
			enterAction = onEnter;
		}
		return h;
	}

	private void drawInputValue(TextInput input, float x, float y, float maxW, int color, boolean focused) {
		String value = input.value();
		int cursor = input.isSelectAll() ? value.length() : input.cursor();
		int start = input.visibleStart(font, maxW);
		String shown = font.plainSubstrByWidth(value.substring(start), Math.max(0, Math.round(maxW)));
		float caretX = x + font.width(value.substring(Math.min(start, cursor), Math.min(cursor, start + shown.length())));
		if (input.isSelectAll() && !shown.isEmpty()) {
			box(x - 1F, y - 1F, font.width(shown) + 2F, 11F, 2F, AreaGuiTheme.ACCENT_SOFT);
		}
		text(shown, x, y, color);
		if (focused) {
			drawCaret(caretX, y);
		}
	}

	private void drawCaret(float caretX, float y) {
		if (preeditActive) {
			return;
		}
		boolean visible = LoquatClientConfig.reducedMotion || now - caretResetAt < 500L || (now / 500L) % 2L == 0L;
		if (!visible) {
			return;
		}
		g.fill(
				Math.round(caretX),
				Math.round(y) - 1,
				Math.round(caretX) + 1,
				Math.round(y) + font.lineHeight + 1,
				a(AreaGuiTheme.TEXT));
	}

	// ---- Right panel -----------------------------------------------------------------------------

	private void renderRightPanel() {
		if (rightW <= 0) {
			return;
		}
		List<AreaGuiState.AreaEntry> selectedAreas = selectedEntries();
		areaTagCounts.clear();
		for (AreaGuiState.AreaEntry entry : selectedAreas) {
			for (String tag : entry.tags()) {
				areaTagCounts.merge(tag, 1, Integer::sum);
			}
		}
		int pad = AreaGuiTheme.RIGHT_PANEL_PADDING;
		float cw = rightW - pad * 2F;
		float intro = introProgress;
		float exit = exitAmount;
		float rx = rightX + ((1F - intro) + exit) * AreaGuiTheme.PANEL_SLIDE;
		float cx = rx + pad;
		layerAlpha = intro * (1F - exit);
		boolean compact = cw < 220F;
		float btn = AreaGuiTheme.SMALL_CONTROL_HEIGHT;
		boolean busy = AreaGuiStore.showsBusy();
		boolean showSearch = state != null && selectedAreas.size() > 8;
		String query = showSearch ? searchInput.value().trim().toLowerCase(Locale.ROOT) : "";
		List<AreaGuiState.AreaEntry> filtered = null;
		if (state != null) {
			filtered = new ArrayList<>();
			for (AreaGuiState.AreaEntry entry : selectedAreas) {
				if (matchesQuery(entry, query)) {
					filtered.add(entry);
				}
			}
		}
		// The panel hugs its content: a single area gets a compact floating card instead of a full-height slab.
		// Only long lists grow to the available height and start scrolling.
		float tipBlock = tipDismissed ? 0F : tipHeight(cw) + 6F;
		float searchBlock = showSearch ? AreaGuiTheme.CONTROL_HEIGHT + 8F : 0F;
		float fixedH = pad * 2F + btn + 12F + tipBlock + searchBlock + 4F + AreaGuiTheme.FOOTER_HEIGHT;
		float listContentH = state == null
				? 2F * (AreaGuiTheme.CARD_HEIGHT + AreaGuiTheme.CARD_GAP) - AreaGuiTheme.CARD_GAP
				: (filtered.isEmpty() ? 32F : filtered.size() * (AreaGuiTheme.CARD_HEIGHT + AreaGuiTheme.CARD_GAP) - AreaGuiTheme.CARD_GAP);
		float maxH = Math.max(0F, height - rightY * 2F);
		float targetH = Math.round(Math.min(maxH, fixedH + listContentH));
		if (rightPanelHeight < 0F || LoquatClientConfig.reducedMotion) {
			rightPanelHeight = targetH;
		} else {
			rightPanelHeight = GuiDraw.approach(rightPanelHeight, targetH, 14F, dt);
		}
		rightH = Math.round(rightPanelHeight);
		rightY = Math.round((height - rightH) / 2F);
		GuiDraw.panel(g, rx, rightY, rightW, rightH, AreaGuiTheme.PANEL, AreaGuiTheme.PANEL_RADIUS, intro * (1F - exit));
		float ctop = rightY + pad;
		float cbottom = rightY + rightH - pad;
		float headerY = ctop;

		// Header controls (registered before the cards so the cards never shadow them).
		float closeX = cx + cw - btn;
		drawIconButton("right:close", closeX, headerY, UiIcon.CLOSE, List.of(tc("loquat.gui.button.close")), true, false, false, this::requestCloseGui);
		float toggleX = closeX - 4F - btn;
		boolean outlinePending = AreaGuiStore.pendingAction() instanceof AreaGuiAction.SetOutlineMode;
		boolean outlineEnabled = state != null && !busy;
		List<Component> outlineTip;
		if (state == null) {
			outlineTip = List.of(tc("loquat.gui.outline.toggle"), tc("loquat.gui.reason.loading"));
		} else if (busy && !outlinePending) {
			outlineTip = List.of(tc("loquat.gui.outline.toggle"), tc("loquat.gui.reason.pending"));
		} else {
			outlineTip = List.of(
					tc("loquat.gui.outline.toggle"),
					tc(state.outlineMode() ? "loquat.gui.outline.on" : "loquat.gui.outline.off"));
		}
		drawIconButton(
				"right:outline",
				toggleX,
				headerY,
				UiIcon.EYE,
				outlineTip,
				outlineEnabled,
				state != null && state.outlineMode(),
				outlinePending,
				this::toggleOutline);

		// Title + selected count pill.
		String title = tr(compact ? "loquat.gui.title.short" : "loquat.gui.title");
		float pillW = 0F;
		String pillText = "";
		if (state != null) {
			pillText = String.valueOf(selectedAreas.size());
			pillW = font.width(pillText) + 10F;
		}
		float titleMax = Math.max(0F, toggleX - 6F - (state != null ? pillW + 6F : 0F) - cx - 4F);
		String shownTitle = GuiDraw.truncateBold(font, title, Math.round(titleMax));
		textBold(shownTitle, cx, headerY + (btn - 9F) / 2F, AreaGuiTheme.TEXT);
		if (state != null) {
			float pillX = cx + font.width("§l" + shownTitle) + 6F;
			float pillY = headerY + 5F;
			box(pillX, pillY, pillW, 12F, 6F, AreaGuiTheme.ACCENT_SOFT);
			textCentered(pillText, pillX + pillW / 2F, pillY + 2F, AreaGuiTheme.ACCENT);
		}

		float bodyTop = headerY + btn + 12F;

		// First-open tip.
		if (!tipDismissed) {
			float tipH = tipHeight(cw);
			insetBox(cx, bodyTop, cw, tipH, AreaGuiTheme.PANEL_INSET);
			icon(UiIcon.INFO, cx + 6F, bodyTop + 5F, AreaGuiTheme.INFO);
			drawWrapped(tr("loquat.gui.tip"), cx + 24F, bodyTop + 6F, cw - 24F - btn - 6F, AreaGuiTheme.TEXT_SECONDARY);
			drawIconButton(
					"right:tip",
					cx + cw - btn,
					bodyTop + (tipH - btn) / 2F,
					UiIcon.CLOSE,
					List.of(tc("loquat.gui.tip.dismiss")),
					true,
					false,
					false,
					() -> tipDismissed = true);
			bodyTop += tipH + 6F;
		}

		if (showSearch) {
			drawTextInput(
					"right:search",
					cx,
					bodyTop,
					cw,
					searchInput,
					tr("loquat.gui.search.placeholder"),
					null,
					null);
			bodyTop += AreaGuiTheme.CONTROL_HEIGHT + 8F;
		}

		float footerTop = cbottom - AreaGuiTheme.FOOTER_HEIGHT;
		listX = cx;
		listY = bodyTop;
		listW = Math.max(0F, cw);
		listH = Math.max(0F, footerTop - 4F - bodyTop);

		// Card list (clipped and scrollable).
		float[] listClip = clip(cx - 2F, listY, rx + rightW - 4F, listY + listH);
		ScrollState listScroll = scroll("right");
		if (state == null) {
			renderLoadingSkeleton(listX, listY, listW, listH);
			updateScroll(listScroll, 0F, listH);
		} else {
			if (filtered.isEmpty()) {
				String emptyKey = selectedAreas.isEmpty() ? "loquat.gui.msg.noAreas" : "loquat.gui.empty.search";
				float emptyY = listY + (listH - font.lineHeight) / 2F;
				textCentered(tr(emptyKey), listX + listW / 2F, emptyY, AreaGuiTheme.TEXT_MUTED);
				updateScroll(listScroll, 0F, listH);
				pendingRightScroll = Float.NaN;
			} else {
				float gap = AreaGuiTheme.CARD_GAP;
				float contentH = filtered.size() * (AreaGuiTheme.CARD_HEIGHT + gap) - gap;
				updateScroll(listScroll, contentH, listH);
				if (!Float.isNaN(pendingRightScroll)) {
					listScroll.target = clamp(pendingRightScroll, 0F, listScroll.max);
					listScroll.offset = listScroll.target;
					pendingRightScroll = Float.NaN;
				}
				float y = listY - listScroll.offset;
				int index = 0;
				for (AreaGuiState.AreaEntry entry : filtered) {
					float cardAppear = LoquatClientConfig.reducedMotion
							? 1F
							: clamp((now - Math.min(index, 8) * 28F) / (float) AreaGuiTheme.MOTION_SLOW, 0F, 1F);
					cardAppear = GuiDraw.easeOutCubic(cardAppear);
					if (cardAppear > 0.002F) {
						float panelAlpha = layerAlpha;
						layerAlpha = panelAlpha * cardAppear;
						drawCard(entry, listX, y + (1F - cardAppear) * 8F, listW);
						layerAlpha = panelAlpha;
					}
					y += AreaGuiTheme.CARD_HEIGHT + gap;
					index++;
				}
			}
		}
		drawScrollFades(cx - 2F, rx + rightW - 4F, listY, listY + listH, listScroll);
		unclip(listClip);
		if (state != null) {
			drawScrollbar(rx + rightW - 7F, listY, listH, listScroll, Math.max(0F, listScroll.max + listH), listH);
		}

		// Footer.
		boolean opsBusy = AreaGuiStore.showsBusy();
		boolean opsEnabled = state != null && !opsBusy;
		List<Component> opsTip = null;
		if (state == null) {
			opsTip = List.of(tc("loquat.gui.reason.loading"));
		} else if (opsBusy) {
			opsTip = List.of(tc("loquat.gui.reason.pending"));
		}
		drawButton(
				"right:actions",
				cx,
				footerTop + 5F,
				cw,
				AreaGuiTheme.CONTROL_HEIGHT,
				tr("loquat.gui.button.actions"),
				UiIcon.MORE,
				compact ? null : tr("loquat.gui.hint.ctrlK"),
				STYLE_PRIMARY,
				opsEnabled,
				false,
				opsTip,
				this::togglePaletteAll);

		layerAlpha = 1F;
	}

	private float tipHeight(float cw) {
		float textWidth = Math.max(24F, cw - 24F - AreaGuiTheme.SMALL_CONTROL_HEIGHT - 6F);
		int lines = wrapLines(tr("loquat.gui.tip"), textWidth).size();
		return Math.max(AreaGuiTheme.SMALL_CONTROL_HEIGHT, lines * 10F + 10F);
	}

	private static boolean matchesQuery(AreaGuiState.AreaEntry entry, String query) {
		if (query.isEmpty()) {
			return true;
		}
		if (entry.shortId().toLowerCase(Locale.ROOT).contains(query)) {
			return true;
		}
		for (String tag : entry.tags()) {
			if (tag.toLowerCase(Locale.ROOT).contains(query)) {
				return true;
			}
		}
		return false;
	}

	private void renderLoadingSkeleton(float x, float y, float w, float h) {
		float pulse = LoquatClientConfig.reducedMotion ? 0.5F : 0.5F + 0.5F * (float) Math.sin(now / 420.0);
		int bg = GuiDraw.mix(AreaGuiTheme.PANEL_INSET, AreaGuiTheme.CONTROL, 0.15F + 0.2F * pulse);
		int bar = GuiDraw.mix(AreaGuiTheme.CONTROL, AreaGuiTheme.CONTROL_HOVER, 0.2F + 0.3F * pulse);
		float gap = AreaGuiTheme.CARD_GAP;
		float cardH = AreaGuiTheme.CARD_HEIGHT;
		float yy = y;
		for (int i = 0; i < 4 && yy + cardH <= y + h + 1F; i++) {
			box(x, yy, w, cardH, AreaGuiTheme.CARD_RADIUS, bg);
			box(x + 14F, yy + 9F, Math.min(w * 0.45F, 110F), 8F, 3F, bar);
			box(x + 14F, yy + 24F, Math.min(w * 0.65F, 150F), 7F, 3F, bar);
			yy += cardH + gap;
		}
		textCentered(tr("loquat.gui.loading"), x + w / 2F, Math.min(y + h - 12F, y + 12F), AreaGuiTheme.TEXT_MUTED);
	}

	private void drawCard(AreaGuiState.AreaEntry entry, float x, float y, float w) {
		float h = AreaGuiTheme.CARD_HEIGHT;
		if (y + h < clipY0 || y > clipY1) {
			return;
		}
		String cardId = "card:" + entry.uuid();
		boolean focused = entry.uuid().equals(focusedArea);
		boolean over = mx >= x && mx < x + w && my >= y && my < y + h && mx >= clipX0 && mx < clipX1 && my >= clipY0 && my < clipY1;
		boolean worldOver = entry.uuid().equals(hoveredWorldArea);
		float hover = hoverAmount(cardId, over || worldOver);
		if (over || worldOver) {
			hoveredCard = entry.uuid();
		}
		float pressed = press(cardId);
		float lift = Math.max(hover, focused ? 0.8F : 0F);
		float drawY = y - lift * 1.5F + pressed * 1F;
		int base = focused ? AreaGuiTheme.CARD_FOCUSED : AreaGuiTheme.CARD;
		int bg = GuiDraw.mix(GuiDraw.mix(base, AreaGuiTheme.CARD_HOVER, hover * 0.9F), AreaGuiTheme.CONTROL_PRESSED, pressed * 0.3F);
		elevation(x, drawY, w, h, AreaGuiTheme.CARD_RADIUS, 0.65F + 0.35F * lift);
		box(x, drawY, w, h, AreaGuiTheme.CARD_RADIUS, bg);
		int accent = 0xFF000000 | (AreaOutlineColors.selected(entry.outlineColor() < 0 ? null : entry.outlineColor()) & 0xFFFFFF);
		box(x + 7F, drawY + 10F, 3F, h - 20F, 1.5F, accent);
		if (focused || hover > 0.02F) {
			focusRing(x - 1F, drawY - 1F, w + 2F, h + 2F);
		}

		float btn = AreaGuiTheme.SMALL_CONTROL_HEIGHT;
		float textX = x + 15F;
		float rightLimit = x + w - 31F;
		String tagsText;
		List<String> tags = orderedCardTags(entry);
		if (entry.tags().isEmpty()) {
			tagsText = tr("loquat.gui.card.noTags");
		} else {
			String summary;
			if (tags.size() > 3) {
				summary = String.join(", ", tags.subList(0, 2)) + " +" + (tags.size() - 2);
			} else {
				summary = String.join(", ", tags);
			}
			tagsText = tr("loquat.command.list.more.tags", summary);
		}
		textTrunc("#" + entry.shortId(), textX, drawY + 9F, rightLimit - textX - 2F, AreaGuiTheme.TEXT);
		int tagsColor = entry.tags().isEmpty() ? AreaGuiTheme.TEXT_MUTED : AreaGuiTheme.TEXT_SECONDARY;
		if (tags.size() > 3) {
			String visibleTags = tr("loquat.command.list.more.tags", String.join(", ", tags.subList(0, 2)));
			String moreText = " +" + (tags.size() - 2);
			float maxWidth = rightLimit - textX - 2F;
			String shownTags = GuiDraw.truncate(font, visibleTags, Math.max(0, Math.round(maxWidth - font.width(moreText))));
			text(shownTags, textX, drawY + 24F, tagsColor);
			float moreX = textX + font.width(shownTags);
			text(moreText, moreX, drawY + 24F, AreaGuiTheme.TEXT_MUTED);
			List<String> hiddenTags = tags.subList(2, tags.size());
			addHot(
					"card:tags:" + entry.uuid(),
					moreX,
					drawY + 23F,
					font.width(moreText),
					font.lineHeight + 2F,
					true,
					false,
					null,
					List.of(Component.translatable("loquat.command.list.more.tags", String.join(", ", hiddenTags))),
					null);
		} else {
			textTrunc(tagsText, textX, drawY + 24F, rightLimit - textX - 2F, tagsColor);
		}

		boolean busy = AreaGuiStore.showsBusy();
		addHot(cardId, x, y, w, h, true, true, null, null, () -> onCardClicked(entry.uuid()));
		List<Component> unselectTip = busy
				? List.of(tc("loquat.gui.card.unselect"), tc("loquat.gui.reason.pending"))
				: List.of(tc("loquat.gui.card.unselect"));
		drawIconButton(
				"unselect:" + entry.uuid(),
				x + w - 6F - btn,
				drawY + (h - btn) / 2F,
				UiIcon.MINUS,
				unselectTip,
				!busy,
				false,
				false,
				() -> unselect(entry.uuid()));
	}

	private List<String> orderedCardTags(AreaGuiState.AreaEntry entry) {
		List<String> unique = new ArrayList<>();
		List<String> shared = new ArrayList<>();
		for (String tag : entry.tags()) {
			if (areaTagCounts.getOrDefault(tag, 0) <= 1) {
				unique.add(tag);
			} else {
				shared.add(tag);
			}
		}
		unique.addAll(shared);
		return unique;
	}

	// ---- Left panel ------------------------------------------------------------------------------

	private void renderLeftPanel() {
		if (leftW <= 0 || leftH <= 0) {
			return;
		}
		float slide = ((1F - leftProgress) + exitAmount) * AreaGuiTheme.PANEL_SLIDE;
		float lx = leftX - slide;
		float ly = leftY;
		float lw = leftW;
		float lh = leftH;
		float progress = leftProgress * (1F - exitAmount);
		float page = leftPageProgress;
		float pageShift = (1F - page) * AreaGuiTheme.PANEL_SLIDE * 0.75F * leftPageDir;
		GuiDraw.panel(g, lx, ly, Math.round(lw), Math.round(lh), AreaGuiTheme.PANEL, AreaGuiTheme.PANEL_RADIUS, progress);
		layerAlpha = progress;
		boolean leftClosing = leftMode == LeftMode.NONE;
		suppressHits = leftClosing;
		float[] panelClip = clip(lx, ly, lx + lw, ly + lh);

		int pad = AreaGuiTheme.PANEL_PADDING;
		float cx = lx + pad;
		float cw = Math.max(0F, lw - pad * 2F);
		float btn = AreaGuiTheme.SMALL_CONTROL_HEIGHT;
		float headerY = ly + pad - 4F;
		float contentBottom = ly + lh - pad;

		// Compact header: back arrow, title, close.
		LeftMode mode = leftDrawMode;
		String title = switch (mode) {
			case DETAILS -> tr("loquat.gui.header.details");
			case PALETTE -> tr("loquat.gui.header.actions");
			case FORM -> formKind != null ? tr(formKind.titleKey) : tr("loquat.gui.header.actions");
			case CONFIRM -> tr("loquat.gui.header.confirm");
			case EVENTS -> modalMessageKey != null ? tr("loquat.gui.header.confirm") :
					(eventsSpawnForm ? tr("loquat.gui.action.spawn") :
							(commandsDraft ? tr("loquat.gui.commands.newGroup") :
									(commandsGroup >= 0 ? tr("loquat.gui.commands.group", commandsGroup + 1) :
											tr("loquat.gui.action.events"))));
			default -> "";
		};
		drawIconButton(
				"left:back",
				cx,
				headerY,
				UiIcon.ARROW_LEFT,
				List.of(tc("loquat.gui.button.back")),
				!leftClosing,
				false,
				false,
				this::goBack);
		float closeX = cx + cw - btn;
		drawIconButton(
				"left:close",
				closeX,
				headerY,
				UiIcon.CLOSE,
				List.of(tc("loquat.gui.button.close")),
				!leftClosing,
				false,
				false,
				this::closeLeft);
		float titleX = cx + btn + 6F + pageShift * 0.5F;
		float headerAlpha = layerAlpha;
		layerAlpha = progress * page;
		textTruncBold(title, titleX, headerY + (btn - 9F) / 2F, closeX - 6F - titleX, AreaGuiTheme.TEXT);
		layerAlpha = headerAlpha;

		float bodyTop = headerY + btn + 12F;

		// Error banner pinned above the scrollable body.
		if (errorBanner != null && !leftClosing) {
			float bannerH = 24F;
			String msg = errorBanner.getString();
			box(cx, bodyTop, cw, bannerH, AreaGuiTheme.CARD_RADIUS, AreaGuiTheme.DANGER_SOFT);
			icon(UiIcon.WARNING, cx + 6F, bodyTop + 6F, AreaGuiTheme.DANGER);
			textTrunc(msg, cx + 22F, bodyTop + 7.5F, cw - 28F, AreaGuiTheme.TEXT);
			addHot("left:banner", cx, bodyTop, cw, bannerH, false, false, null, List.of(errorBanner), null);
			bodyTop += bannerH + 6F;
		}

		if (contentBottom - bodyTop < 16F) {
			suppressHits = false;
			layerAlpha = 1F;
			unclip(panelClip);
			return;
		}

		// Scrollable body (forms/confirms/details reserve a fixed footer under it).
		boolean eventsList = mode == LeftMode.EVENTS && modalMessageKey == null && !eventsSpawnForm &&
				!commandsDraft && commandsGroup < 0;
		boolean fixedFooter = mode == LeftMode.FORM || mode == LeftMode.CONFIRM || mode == LeftMode.DETAILS ||
				eventsList;
		float footerReserve = eventsList ? AreaGuiTheme.CONTROL_HEIGHT + 12F :
				AreaGuiTheme.CONTROL_HEIGHT + (mode == LeftMode.DETAILS ? 10F : 24F);
		float bodyBottom = fixedFooter ? contentBottom - footerReserve : contentBottom;
		ScrollState scrollState = scroll("left");
		float viewportH = bodyBottom - bodyTop;
		float bodyCx = cx + pageShift;
		layerAlpha = progress * page;
		if (viewportH > 4F) {
			float[] bodyClip = clip(cx - 2F, bodyTop, cx + cw + 2F, bodyBottom);
			float contentStart = bodyTop - scrollState.offset;
			float y = contentStart;
			switch (mode) {
				case DETAILS -> y = renderDetailsBody(bodyCx, cw, y);
				case PALETTE -> y = renderPaletteBody(bodyCx, cw, y);
				case FORM -> y = renderFormBody(bodyCx, cw, y);
				case CONFIRM -> y = renderConfirmBody(bodyCx, cw, y);
				case EVENTS -> y = renderEventsBody(bodyCx, cw, y);
				default -> {
				}
			}
			float contentHeight = Math.max(0F, y - contentStart);
			updateScroll(scrollState, contentHeight, viewportH);
			if (!Float.isNaN(pendingLeftScroll)) {
				scrollState.target = clamp(pendingLeftScroll, 0F, scrollState.max);
				scrollState.offset = scrollState.target;
				pendingLeftScroll = Float.NaN;
			}
			drawScrollFades(cx - 2F, cx + cw + 2F, bodyTop, bodyBottom, scrollState);
			unclip(bodyClip);
			drawScrollbar(lx + lw - 7F, bodyTop, viewportH, scrollState, contentHeight, viewportH);
		} else {
			updateScroll(scrollState, 0F, 0F);
			scrollState.scrollable = false;
			scrollState.fadeTop = 0F;
			scrollState.fadeBottom = 0F;
			if (scrollDrag == scrollState) {
				scrollDrag = null;
			}
			if (fixedFooter && !eventsList) {
				beginFormFooter();
				formSubmitEnabled = false;
				formSubmitAction = null;
			}
		}

		if (fixedFooter) {
			if (mode == LeftMode.DETAILS) {
				renderDetailsFooter(cx, cw, contentBottom, leftClosing);
			} else if (eventsList) {
				renderEventsAddFooter(cx, cw, contentBottom, leftClosing);
			} else {
				renderFormFooter(cx, cw, contentBottom, mode, leftClosing);
			}
		}

		layerAlpha = 1F;
		suppressHits = false;
		unclip(panelClip);
	}

	private float renderDetailsBody(float cx, float cw, float y) {
		AreaGuiState.AreaEntry entry = findEntry(focusedArea);
		if (entry == null) {
			return y;
		}
		float btn = AreaGuiTheme.SMALL_CONTROL_HEIGHT;
		float topH = 34F;
		elevation(cx, y, cw, topH, AreaGuiTheme.CONTROL_RADIUS, 0.55F);
		box(cx, y, cw, topH, AreaGuiTheme.CONTROL_RADIUS, AreaGuiTheme.CARD);
		int accent = 0xFF000000 | (AreaOutlineColors.selected(entry.outlineColor() < 0 ? null : entry.outlineColor()) & 0xFFFFFF);
		box(cx + 8F, y + 8F, 3F, topH - 16F, 1.5F, accent);
		textBold("#" + entry.shortId(), cx + 16F, y + 6F, AreaGuiTheme.TEXT);
		textTrunc(entry.uuid().toString(), cx + 16F, y + 19F, cw - 16F - btn - 12F, AreaGuiTheme.TEXT_MUTED);
		drawIconButton(
				"details:copy",
				cx + cw - 6F - btn,
				y + (topH - btn) / 2F,
				UiIcon.COPY,
				List.of(tc("loquat.gui.button.copyUuid")),
				!AreaGuiStore.showsBusy(),
				false,
				false,
				() -> copyUuid(entry.uuid()));
		y += topH + 10F;

		Vec3 center = entry.center();
		AABB bounds = entry.bounds();
		float infoH = 43F;
		box(cx, y, cw, infoH, AreaGuiTheme.CARD_RADIUS, AreaGuiTheme.PANEL_INSET);
		float infoX = cx + 10F;
		textTrunc(
				tr("loquat.gui.details.center", fmt(center.x), fmt(center.y), fmt(center.z)),
				infoX,
				y + 7F,
				cw - 20F,
				AreaGuiTheme.TEXT_SECONDARY);
		textTrunc(
				tr("loquat.gui.details.size", fmt(bounds.getXsize()), fmt(bounds.getYsize()), fmt(bounds.getZsize())),
				infoX,
				y + 18F,
				cw - 20F,
				AreaGuiTheme.TEXT_SECONDARY);
		textTrunc(tr("loquat.gui.details.boxes", entry.boxes().size()), infoX, y + 29F, cw - 20F, AreaGuiTheme.TEXT_SECONDARY);
		y += infoH + 13F;

		sectionLabel(tr("loquat.gui.header.actions"), cx + 2F, y);
		y += 13F;

		// The former secondary action menu now lives directly in the details view as a responsive tile grid.
		boolean busy = AreaGuiStore.showsBusy();
		List<OpKind> actions = new ArrayList<>();
		for (OpKind op : OpKind.values()) {
			if (isRootAction(op)) {
				actions.add(op);
			}
		}
		float tileGap = 6F;
		int cols = cw >= 300F ? 3 : 2;
		float tileW = (cw - tileGap * (cols - 1)) / cols;
		float tileH = 46F;
		for (int i = 0; i < actions.size(); i++) {
			int col = i % cols;
			int row = i / cols;
			drawDetailsActionTile(
					actions.get(i),
					cx + col * (tileW + tileGap),
					y + row * (tileH + tileGap),
					tileW,
					tileH,
					busy);
		}
		y += ((actions.size() + cols - 1) / cols) * (tileH + tileGap) - tileGap + 14F;

		sectionLabel(tr("loquat.gui.details.info"), cx + 2F, y);
		y += 14F;
		y = drawWrapped(
				tr("loquat.command.list.more.tags", entry.tags().isEmpty() ? tr("loquat.gui.none") : String.join(", ", entry.tags())),
				cx + 2F,
				y,
				cw - 4F,
				AreaGuiTheme.TEXT_SECONDARY) + 4F;
		y = drawWrapped(
				tr("loquat.gui.details.zones", entry.zones().isEmpty() ? tr("loquat.gui.none") : String.join(", ", entry.zones())),
				cx + 2F,
				y,
				cw - 4F,
				AreaGuiTheme.TEXT_SECONDARY) + 4F;
		y = drawWrapped(
				tr("loquat.gui.details.globalRestrictions", joinBehaviorNames(entry.globalRestrictions())),
				cx + 2F,
				y,
				cw - 4F,
				AreaGuiTheme.TEXT_SECONDARY) + 4F;
		String playerValue;
		if (state != null && entry.playerRestrictions().containsKey(state.playerName())) {
			playerValue = joinBehaviorNames(entry.playerRestrictions().getOrDefault(state.playerName(), 0));
		} else {
			playerValue = tr("loquat.gui.inherit");
		}
		String playerName = state != null ? state.playerName() : "";
		y = drawWrapped(
				tr("loquat.gui.details.yourRestrictions", playerName, playerValue),
				cx + 2F,
				y,
				cw - 4F,
				AreaGuiTheme.TEXT_SECONDARY) + 5F;
		icon(
				entry.hasAttachedData() ? UiIcon.INFO : UiIcon.MINUS,
				cx + 2F,
				y + 1F,
				entry.hasAttachedData() ? AreaGuiTheme.INFO : AreaGuiTheme.TEXT_MUTED);
		text(
				tr(entry.hasAttachedData() ? "loquat.gui.details.hasData" : "loquat.gui.details.noData"),
				cx + 18F,
				y,
				entry.hasAttachedData() ? AreaGuiTheme.INFO : AreaGuiTheme.TEXT_MUTED);
		return y + 13F;
	}

	private void drawDetailsActionTile(OpKind op, float x, float y, float w, float h, boolean busy) {
		String id = "details:action:" + op.name();
		String reason = paletteReason(op, 1, busy);
		boolean enabled = reason == null;
		float hover = hover(id, x, y, w, h, enabled);
		boolean danger = op == OpKind.DELETE;
		int bg;
		if (danger) {
			bg = enabled ? dangerSurface(hover) : dangerSurfaceDisabled();
		} else {
			bg = !enabled ? AreaGuiTheme.CARD_DISABLED : GuiDraw.mix(AreaGuiTheme.CARD, AreaGuiTheme.CARD_HOVER, hover);
		}
		box(x, y, w, h, AreaGuiTheme.CARD_RADIUS, bg);
		int iconColor;
		if (!enabled) {
			iconColor = AreaGuiTheme.TEXT_DISABLED;
		} else if (danger) {
			iconColor = AreaGuiTheme.DANGER;
		} else {
			iconColor = GuiDraw.mix(AreaGuiTheme.TEXT_SECONDARY, AreaGuiTheme.ACCENT, hover);
		}
		float badge = 20F;
		float badgeX = x + (w - badge) / 2F;
		float badgeY = y + 6F;
		int badgeBg;
		if (!enabled) {
			badgeBg = danger ? dangerBadgeSurfaceDisabled() : AreaGuiTheme.CONTROL_DISABLED;
		} else {
			badgeBg = danger ? dangerBadgeSurface(hover) : GuiDraw.mix(AreaGuiTheme.CONTROL, AreaGuiTheme.CONTROL_HOVER, hover);
		}
		box(badgeX, badgeY, badge, badge, AreaGuiTheme.CARD_RADIUS, badgeBg);
		icon(op.icon, badgeX + (badge - 12F) / 2F, badgeY + (badge - 12F) / 2F, iconColor);
		String label = GuiDraw.truncate(font, tr(op.titleKey), Math.max(0, Math.round(w - 8F)));
		int labelColor = !enabled ? AreaGuiTheme.TEXT_DISABLED : danger ? dangerForeground() : AreaGuiTheme.TEXT;
		textCentered(label, x + w / 2F, y + 30F, labelColor);
		if (isFocused(id) && enabled) {
			focusRing(x - 1F, y - 1F, w + 2F, h + 2F);
		}
		List<Component> tooltip = enabled
				? List.of(tc(op.titleKey), tc(op.descKey))
				: List.of(tc(op.titleKey), Component.literal(reason));
		addHot(id, x, y, w, h, enabled, true, null, tooltip, enabled ? () -> openActionFromDetails(op) : null);
	}

	private float renderPaletteBody(float cx, float cw, float y) {
		List<UUID> targets = resolveScope();
		int count = targets.size();
		boolean busy = AreaGuiStore.showsBusy();
		String scopeText;
		if (count == 1) {
			AreaGuiState.AreaEntry entry = findEntry(targets.get(0));
			scopeText = tr("loquat.gui.scope.single") + (entry != null ? "  #" + entry.shortId() : "");
		} else {
			scopeText = tr("loquat.gui.scope.multiple", count);
		}
		float scopeH = 28F;
		insetBox(cx, y, cw, scopeH, AreaGuiTheme.PANEL_INSET);
		icon(UiIcon.LAYERS, cx + 9F, y + (scopeH - 12F) / 2F, AreaGuiTheme.ACCENT);
		textTrunc(scopeText, cx + 26F, y + (scopeH - 9F) / 2F, cw - 34F, AreaGuiTheme.TEXT);
		y += scopeH + 8F;

		drawTextInput(
				"palette:search",
				cx,
				y,
				cw,
				paletteSearch,
				tr("loquat.gui.search.actions"),
				null,
				null);
		y += AreaGuiTheme.CONTROL_HEIGHT + 8F;

		String query = paletteSearch.value().trim().toLowerCase(Locale.ROOT);
		boolean any = false;
		for (Group group : Group.values()) {
			List<OpKind> rows = new ArrayList<>();
			for (OpKind op : OpKind.values()) {
				if (op.group != group || !isRootAction(op)) {
					continue;
				}
				String reason = paletteReason(op, count, busy);
				String title = tr(op.titleKey);
				String sub = reason != null ? reason : tr(op.descKey);
				if (query.isEmpty() || title.toLowerCase(Locale.ROOT).contains(query) || sub.toLowerCase(Locale.ROOT).contains(query)) {
					rows.add(op);
				}
			}
			if (rows.isEmpty()) {
				continue;
			}
			any = true;
			sectionLabel(tr(group.key), cx + 2F, y);
			y += 14F;
			for (OpKind op : rows) {
				y = drawPaletteRow(op, cx, cw, y, count, busy);
				y += 5F;
			}
			y += 6F;
		}
		if (!any) {
			textCentered(tr("loquat.gui.empty.actions"), cx + cw / 2F, y + 10F, AreaGuiTheme.TEXT_MUTED);
			y += 26F;
		}
		return y;
	}

	@Nullable
	private String paletteReason(OpKind op, int count, boolean busy) {
		if (state == null) {
			return tr("loquat.gui.reason.loading");
		}
		if (busy) {
			return tr("loquat.gui.reason.pending");
		}
		if (count <= 0) {
			return tr("loquat.gui.reason.noSelection");
		}
		return switch (op) {
			case PLACE -> state.programs().isEmpty() ? tr("loquat.gui.reason.noPrograms") : null;
			case RESTRICTIONS -> count != 1 ? tr("loquat.gui.reason.singleOnly") : null;
			case EVENTS -> count != 1 ? tr("loquat.gui.reason.singleOnly") : null;
			default -> null;
		};
	}

	private float drawPaletteRow(OpKind op, float cx, float cw, float y, int count, boolean busy) {
		float h = 42F;
		String rowId = "palette:" + op.name();
		String reason = paletteReason(op, count, busy);
		boolean enabled = reason == null;
		float hover = hover(rowId, cx, y, cw, h, enabled);
		boolean danger = op == OpKind.DELETE;
		int bg;
		if (danger) {
			bg = enabled ? dangerSurface(hover) : dangerSurfaceDisabled();
		} else {
			bg = !enabled ? AreaGuiTheme.CARD_DISABLED : GuiDraw.mix(AreaGuiTheme.CARD, AreaGuiTheme.CARD_HOVER, hover);
		}
		box(cx, y, cw, h, AreaGuiTheme.CARD_RADIUS, bg);
		int iconColor;
		if (!enabled) {
			iconColor = AreaGuiTheme.TEXT_DISABLED;
		} else if (danger) {
			iconColor = AreaGuiTheme.DANGER;
		} else {
			iconColor = GuiDraw.mix(AreaGuiTheme.TEXT_SECONDARY, AreaGuiTheme.ACCENT, hover);
		}
		float badge = 20F;
		float badgeX = cx + 9F;
		float badgeY = y + (h - badge) / 2F;
		int badgeBg;
		if (!enabled) {
			badgeBg = danger ? dangerBadgeSurfaceDisabled() : AreaGuiTheme.CONTROL_DISABLED;
		} else {
			badgeBg = danger ? dangerBadgeSurface(hover) : GuiDraw.mix(AreaGuiTheme.CONTROL, AreaGuiTheme.CONTROL_HOVER, hover);
		}
		box(badgeX, badgeY, badge, badge, AreaGuiTheme.CARD_RADIUS, badgeBg);
		icon(op.icon, badgeX + (badge - 12F) / 2F, badgeY + (badge - 12F) / 2F, iconColor);
		float textX = cx + 36F;
		int titleColor = !enabled ? AreaGuiTheme.TEXT_DISABLED : danger ? dangerForeground() : AreaGuiTheme.TEXT;
		textTrunc(tr(op.titleKey), textX, y + 9F, cw - 44F, titleColor);
		String sub = enabled ? tr(op.descKey) : reason;
		int subColor = enabled ? AreaGuiTheme.TEXT_MUTED : GuiDraw.mix(AreaGuiTheme.TEXT_DISABLED, AreaGuiTheme.WARNING, 0.65F);
		textTrunc(sub, textX, y + 23F, cw - 44F, subColor);
		if (isFocused(rowId) && enabled) {
			focusRing(cx - 1F, y - 1F, cw + 2F, h + 2F);
		}
		List<Component> tooltip = enabled ? null : List.of(Component.literal(reason));
		addHot(rowId, cx, y, cw, h, enabled, true, null, tooltip, enabled ? () -> openPaletteAction(op) : null);
		return y + h;
	}

	// ---- Forms -----------------------------------------------------------------------------------

	// ---- Events editor ---------------------------------------------------------------------------

	private void openEventsPanel() {
		List<UUID> targets = resolveScope();
		if (targets.size() != 1) {
			return;
		}
		AreaGuiState.AreaEntry entry = findEntry(targets.get(0));
		if (entry == null) {
			return;
		}
		clearCommandsEditorState();
		commandsArea = entry.uuid();
		eventsFilter = lastEventsFilter;
		eventsSpawnForm = false;
		eventsMenuOpen = false;
		commandsGroup = -1;
		errorBanner = null;
		activeInput = null;
		focusedId = null;
		resetScroll("left");
		transitionLeft(LeftMode.EVENTS);
		syncPreview();
		AreaGuiStore.requestState(true);
	}

	@Nullable
	private AreaGuiState.AreaEntry commandsEntry() {
		return commandsArea == null ? null : findEntry(commandsArea);
	}

	@Nullable
	private AreaCommandGroup currentCommandGroup() {
		AreaGuiState.AreaEntry entry = commandsEntry();
		if (entry == null || commandsGroup < 0) {
			return null;
		}
		List<AreaCommandGroup> groups = entry.commands().groups();
		return commandsGroup < groups.size() ? groups.get(commandsGroup) : null;
	}

	private void clearCommandsEditorState() {
		if (activeInput != null && isCommandsInput(activeInput)) {
			activeInput = null;
		}
		commandInputSuggestions.reset();
		commandSuggestionAnchorValid = false;
		commandsArea = null;
		eventsFilter = EventsFilter.ALL;
		eventsSpawnForm = false;
		eventsMenuOpen = false;
		commandsGroup = -1;
		commandsDraft = false;
		commandsDraftEnter = true;
		commandsDraftPos = Vec3.ZERO;
		commandRows.clear();
		commandPosX.clear();
		commandPosY.clear();
		commandPosZ.clear();
		commandPosError = null;
		commandFailureRestore = null;
		modalMessageKey = null;
		modalMessageArgs = new Object[0];
		modalDanger = true;
		modalConfirmLabelKey = "loquat.gui.button.confirm";
		modalConfirmAction = null;
		modalCancelAction = null;
		dragKind = DragKind.NONE;
		dragFrom = -1;
		dragTo = -1;
		dragOver = -1;
		dragAfter = false;
		dragRows.clear();
	}

	private void leaveCommandGroupToList() {
		commandsGroup = -1;
		commandsDraft = false;
		eventsSpawnForm = false;
		eventsMenuOpen = false;
		commandsDraftEnter = true;
		commandsDraftPos = Vec3.ZERO;
		commandRows.clear();
		commandPosError = null;
		activeInput = null;
		focusedId = null;
		errorBanner = null;
		commandInputSuggestions.reset();
		commandSuggestionAnchorValid = false;
		resetScroll("left");
	}

	private void reloadCommandEditorAfterSave() {
		if (leftMode != LeftMode.EVENTS) {
			return;
		}
		if (commandsGroup >= 0) {
			AreaCommandGroup group = currentCommandGroup();
			if (group == null) {
				leaveCommandGroupToList();
			} else {
				loadCommandGroupInputs(group);
			}
		}
	}

	private void openLastCommandGroupAfterCreate() {
		AreaGuiState.AreaEntry entry = commandsEntry();
		if (entry == null) {
			return;
		}
		List<AreaCommandGroup> groups = entry.commands().groups();
		if (groups.isEmpty()) {
			return;
		}
		commandsGroup = groups.size() - 1;
		loadCommandGroupInputs(groups.get(commandsGroup));
		errorBanner = null;
		resetScroll("left");
	}

	private void loadCommandGroupInputs(AreaCommandGroup group) {
		commandsDraft = false;
		setCommandPosFields(group.pos());
		commandRows.clear();
		for (String command : group.commands()) {
			commandRows.add(new CommandRow(command));
		}
		activeInput = null;
		focusedId = null;
		commandInputSuggestions.reset();
		commandSuggestionAnchorValid = false;
	}

	private void setCommandPosFields(Vec3 pos) {
		commandPosX.setValue(formatCoord(pos.x));
		commandPosY.setValue(formatCoord(pos.y));
		commandPosZ.setValue(formatCoord(pos.z));
		commandPosError = null;
	}

	private static String formatCoord(double value) {
		double rounded = Math.rint(value);
		if (value == rounded && Math.abs(value) < 1e15) {
			return Long.toString((long) rounded);
		}
		return Double.toString(value);
	}

	@Nullable
	private Vec3 parsePositionInputs() {
		try {
			double x = Double.parseDouble(commandPosX.value().trim());
			double y = Double.parseDouble(commandPosY.value().trim());
			double z = Double.parseDouble(commandPosZ.value().trim());
			if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
				return null;
			}
			return new Vec3(x, y, z);
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static String normalizeCommandInput(String raw) {
		String command = raw.trim();
		if (command.startsWith("/")) {
			command = command.substring(1).trim();
		}
		return command;
	}

	private boolean isCommandsInput(TextInput input) {
		if (input == commandPosX || input == commandPosY || input == commandPosZ) {
			return true;
		}
		for (CommandRow row : commandRows) {
			if (row.input == input) {
				return true;
			}
		}
		return false;
	}

	@Nullable
	private CommandRow commandRowOf(TextInput input) {
		for (CommandRow row : commandRows) {
			if (row.input == input) {
				return row;
			}
		}
		return null;
	}

	@Nullable
	private TextInput activeCommandInput() {
		if (activeInput == null) {
			return null;
		}
		CommandRow row = commandRowOf(activeInput);
		return row == null ? null : row.input;
	}

	private void syncCommandSuggestions() {
		boolean enabled = leftMode == LeftMode.EVENTS && leftDrawMode == LeftMode.EVENTS &&
				modalMessageKey == null && !AreaGuiStore.isBusy() && !closed &&
				leftPageProgress >= 1F;
		commandInputSuggestions.update(activeCommandInput(), enabled);
	}

	private boolean isCommandsInputDirty() {
		if (activeInput == null || !isCommandsInput(activeInput)) {
			return false;
		}
		if (activeInput == commandPosX || activeInput == commandPosY || activeInput == commandPosZ) {
			Vec3 parsed = parsePositionInputs();
			if (commandsDraft) {
				return parsed == null || !parsed.equals(commandsDraftPos);
			}
			AreaCommandGroup group = currentCommandGroup();
			if (group == null) {
				return false;
			}
			return parsed == null || !parsed.equals(group.pos());
		}
		CommandRow row = commandRowOf(activeInput);
		return row != null && row.isDirty();
	}

	private boolean hasDirtyCommandsInput() {
		return leftMode == LeftMode.EVENTS && isCommandsInputDirty();
	}

	private void attemptCommitActiveCommandInput() {
		if (AreaGuiStore.isBusy() || activeInput == null) {
			return;
		}
		TextInput input = activeInput;
		if (!isCommandsInput(input)) {
			return;
		}
		if (!isCommandsInputDirty()) {
			activeInput = null;
			return;
		}
		if (input == commandPosX || input == commandPosY || input == commandPosZ) {
			commitCommandPosition(input);
		} else {
			CommandRow row = commandRowOf(input);
			if (row != null) {
				commitCommandRow(row);
			}
		}
	}

	private void commitCommandPosition(TextInput source) {
		if (commandsArea == null || AreaGuiStore.isBusy()) {
			return;
		}
		Vec3 parsed = parsePositionInputs();
		if (parsed == null) {
			commandPosError = tr("loquat.gui.error.invalidPosition");
			activeInput = source;
			return;
		}
		if (commandsDraft) {
			commandsDraftPos = parsed;
			setCommandPosFields(parsed);
			activeInput = null;
			focusedId = null;
			return;
		}
		AreaCommandGroup group = currentCommandGroup();
		if (group == null) {
			return;
		}
		if (parsed.equals(group.pos())) {
			commandPosX.setValue(formatCoord(group.pos().x));
			commandPosY.setValue(formatCoord(group.pos().y));
			commandPosZ.setValue(formatCoord(group.pos().z));
			commandPosError = null;
			activeInput = null;
			focusedId = null;
			return;
		}
		AreaGuiAction action = new AreaGuiAction.SetCommandGroupPos(
				commandsArea,
				commandsGroup,
				parsed);
		final String focus = source == commandPosX ? "commands:pos:x" :
				(source == commandPosY ? "commands:pos:y" : "commands:pos:z");
		commandFailureRestore = message -> {
			commandPosError = message;
			activeInput = source;
			focusedId = focus;
		};
		commandPosError = null;
		activeInput = null;
		focusedId = null;
		if (!submit(action)) {
			commandFailureRestore = null;
			activeInput = source;
		}
	}

	private void commitCommandRow(CommandRow row) {
		if (!row.isDirty()) {
			activeInput = null;
			focusedId = null;
			return;
		}
		if (commandsArea == null || (!commandsDraft && currentCommandGroup() == null) || AreaGuiStore.isBusy()) {
			return;
		}
		int index = commandRows.indexOf(row);
		String command = normalizeCommandInput(row.input.value());
		if (command.isEmpty()) {
			row.error = tr("loquat.gui.error.commandEmpty");
			activeInput = row.input;
			return;
		}
		if (command.length() > MAX_COMMAND_LENGTH) {
			row.error = tr("loquat.gui.error.commandTooLong", MAX_COMMAND_LENGTH);
			activeInput = row.input;
			return;
		}
		AreaGuiAction action;
		if (row.isNew()) {
			if (index != commandRows.size() - 1) {
				return;
			}
			if (commandsDraft) {
				action = new AreaGuiAction.AddCommandGroup(
						commandsArea,
						commandsDraftEnter,
						commandsDraftPos,
						command);
				final String focus = "commands:cmd:" + index;
				commandFailureRestore = message -> {
					row.error = message;
					activeInput = row.input;
					focusedId = focus;
				};
				row.error = null;
				activeInput = null;
				focusedId = null;
				if (!submit(action)) {
					commandFailureRestore = null;
					activeInput = row.input;
				}
				return;
			}
			if (currentCommandGroup().commands().size() >= MAX_COMMANDS_PER_GROUP) {
				row.error = tr("loquat.gui.error.commandLimit", MAX_COMMANDS_PER_GROUP);
				activeInput = row.input;
				return;
			}
			action = new AreaGuiAction.AddCommand(
					commandsArea,
					commandsGroup,
					command);
		} else {
			action = new AreaGuiAction.SetCommand(
					commandsArea,
					commandsGroup,
					index,
					command);
		}
		final String focus = "commands:cmd:" + index;
		commandFailureRestore = message -> {
			row.error = message;
			activeInput = row.input;
			focusedId = focus;
		};
		row.error = null;
		activeInput = null;
		focusedId = null;
		if (!submit(action)) {
			commandFailureRestore = null;
			activeInput = row.input;
		}
	}

	private void discardCommandsInput(@Nullable TextInput input) {
		if (input == null) {
			return;
		}
		if (input == commandPosX || input == commandPosY || input == commandPosZ) {
			if (commandsDraft) {
				setCommandPosFields(commandsDraftPos);
			} else {
				AreaCommandGroup group = currentCommandGroup();
				if (group != null) {
					setCommandPosFields(group.pos());
				}
			}
			return;
		}
		CommandRow row = commandRowOf(input);
		if (row == null) {
			return;
		}
		if (row.isNew()) {
			commandRows.remove(row);
		} else {
			row.input.setValue(row.saved);
			row.error = null;
		}
	}

	private void requestCommandLeave(Runnable action) {
		if (leftMode != LeftMode.EVENTS) {
			action.run();
			return;
		}
		if (modalMessageKey != null) {
			return;
		}
		if (!hasDirtyCommandsInput()) {
			action.run();
			return;
		}
		TextInput restoreInput = activeInput;
		String restoreFocus = focusedId;
		activeInput = null;
		focusedId = "commands:modal:cancel";
		modalMessageKey = "loquat.gui.commands.discard.warning";
		modalMessageArgs = new Object[0];
		modalDanger = true;
		modalConfirmLabelKey = "loquat.gui.commands.discard.confirm";
		modalConfirmAction = () -> {
			discardCommandsInput(restoreInput);
			action.run();
		};
		modalCancelAction = () -> {
			activeInput = restoreInput;
			focusedId = restoreFocus;
		};
	}

	private void requestCloseGui() {
		if (leftMode == LeftMode.EVENTS && modalMessageKey != null) {
			dismissModal(false);
			return;
		}
		if (leftMode == LeftMode.EVENTS) {
			requestCommandLeave(this::closeGui);
		} else {
			closeGui();
		}
	}

	private void showDeleteGroupModal(int groupIndex, int commandCount) {
		if (modalMessageKey != null) {
			return;
		}
		activeInput = null;
		focusedId = "commands:modal:cancel";
		modalMessageKey = "loquat.gui.commands.deleteGroup.warning";
		modalMessageArgs = new Object[]{groupIndex + 1, commandCount};
		modalDanger = true;
		modalConfirmLabelKey = "loquat.gui.button.confirm";
		modalConfirmAction = () -> submit(new AreaGuiAction.RemoveCommandGroup(
				commandsArea,
				groupIndex));
		modalCancelAction = null;
	}

	private void dismissModal(boolean confirm) {
		Runnable onConfirm = modalConfirmAction;
		Runnable onCancel = modalCancelAction;
		modalMessageKey = null;
		modalMessageArgs = new Object[0];
		modalConfirmAction = null;
		modalCancelAction = null;
		modalDanger = true;
		modalConfirmLabelKey = "loquat.gui.button.confirm";
		focusedId = null;
		if (confirm) {
			if (onConfirm != null) {
				onConfirm.run();
			}
		} else if (onCancel != null) {
			onCancel.run();
		}
	}

	@Nullable
	private Hot hotAt(double px, double py) {
		for (int i = hits.size() - 1; i >= 0; i--) {
			Hot hot = hits.get(i);
			if (hot.contains(px, py)) {
				return hot;
			}
		}
		return null;
	}

	private static boolean isCommandLeaveHot(Hot hot) {
		String id = hot.id;
		return id.equals("left:back") || id.equals("left:close") || id.equals("right:close") ||
				id.equals("right:actions") || id.startsWith("card:") || id.startsWith("unselect:") ||
				id.startsWith("events:tab:");
	}

	private boolean discardActiveRowForHot(Hot hot) {
		if (!hot.id.startsWith("commands:cmd:del:")) {
			return false;
		}
		int index;
		try {
			index = Integer.parseInt(hot.id.substring("commands:cmd:del:".length()));
		} catch (NumberFormatException e) {
			return false;
		}
		if (index < 0 || index >= commandRows.size()) {
			return false;
		}
		CommandRow row = commandRows.get(index);
		if (row.input != activeInput) {
			return false;
		}
		activeInput = null;
		focusedId = null;
		row.error = null;
		return true;
	}

	private void setEventsFilter(EventsFilter filter) {
		if (AreaGuiStore.isBusy() || eventsFilter == filter) {
			return;
		}
		eventsFilter = filter;
		lastEventsFilter = filter;
		eventsMenuOpen = false;
		activeInput = null;
		focusedId = null;
		errorBanner = null;
		resetScroll("left");
	}

	private void toggleEventsMenu() {
		if (AreaGuiStore.isBusy()) {
			return;
		}
		eventsMenuOpen = !eventsMenuOpen;
		activeInput = null;
		focusedId = null;
	}

	private void openEventsAddGroup() {
		eventsMenuOpen = false;
		addCommandGroup();
		resetScroll("left");
	}

	private void openEventsSpawnForm() {
		if (AreaGuiStore.isBusy() || state == null || !state.spawnAvailable()) {
			return;
		}
		eventsMenuOpen = false;
		eventsSpawnForm = true;
		commandsDraft = false;
		commandsGroup = -1;
		commandRows.clear();
		commandPosError = null;
		activeInput = null;
		focusedId = null;
		errorBanner = null;
		resetScroll("left");
	}

	private void leaveEventsSpawnForm() {
		eventsSpawnForm = false;
		activeInput = null;
		focusedId = null;
		errorBanner = null;
		resetScroll("left");
	}

	private void openCommandGroup(int index) {
		AreaGuiState.AreaEntry entry = commandsEntry();
		if (entry == null) {
			return;
		}
		List<AreaCommandGroup> groups = entry.commands().groups();
		if (index < 0 || index >= groups.size()) {
			return;
		}
		commandsGroup = index;
		eventsSpawnForm = false;
		loadCommandGroupInputs(groups.get(index));
		errorBanner = null;
		resetScroll("left");
		syncPreview();
	}

	private void addCommandGroup() {
		if (AreaGuiStore.isBusy() || commandsArea == null) {
			return;
		}
		AreaGuiState.AreaEntry entry = commandsEntry();
		if (entry == null) {
			return;
		}
		commandsDraft = true;
		commandsDraftEnter = true;
		commandsDraftPos = entry.center();
		commandsGroup = -1;
		eventsSpawnForm = false;
		eventsMenuOpen = false;
		commandRows.clear();
		setCommandPosFields(commandsDraftPos);
		errorBanner = null;
		activeInput = null;
		focusedId = null;
		resetScroll("left");
	}

	private void deleteCommandGroup(int index) {
		if (AreaGuiStore.isBusy()) {
			return;
		}
		AreaGuiState.AreaEntry entry = commandsEntry();
		if (entry == null) {
			return;
		}
		List<AreaCommandGroup> groups = entry.commands().groups();
		if (index < 0 || index >= groups.size()) {
			return;
		}
		AreaCommandGroup group = groups.get(index);
		if (group.commands().isEmpty()) {
			submit(new AreaGuiAction.RemoveCommandGroup(commandsArea, index));
		} else {
			showDeleteGroupModal(index, group.commands().size());
		}
	}

	private void addCommandRow() {
		if (AreaGuiStore.isBusy()) {
			return;
		}
		if (!commandsDraft) {
			AreaCommandGroup group = currentCommandGroup();
			if (group == null || group.commands().size() >= MAX_COMMANDS_PER_GROUP) {
				return;
			}
		}
		if (!commandRows.isEmpty() && commandRows.get(commandRows.size() - 1).isNew()) {
			return;
		}
		CommandRow row = new CommandRow(null);
		commandRows.add(row);
		errorBanner = null;
		activeInput = row.input;
		focusedId = "commands:cmd:" + (commandRows.size() - 1);
		ScrollState st = scroll("left");
		st.target = Float.MAX_VALUE;
	}

	private void deleteCommandRow(int index) {
		if (index < 0 || index >= commandRows.size()) {
			return;
		}
		CommandRow row = commandRows.get(index);
		if (activeInput == row.input) {
			activeInput = null;
			focusedId = null;
		}
		if (row.isNew()) {
			commandRows.remove(index);
			return;
		}
		if (AreaGuiStore.isBusy()) {
			return;
		}
		submit(new AreaGuiAction.RemoveCommand(commandsArea, commandsGroup, index));
	}

	private void setCommandGroupPosFromButton(Vec3 pos) {
		if (AreaGuiStore.isBusy() || commandsArea == null || (!commandsDraft && currentCommandGroup() == null)) {
			return;
		}
		if (!Double.isFinite(pos.x) || !Double.isFinite(pos.y) || !Double.isFinite(pos.z)) {
			return;
		}
		if (commandsDraft) {
			commandsDraftPos = pos;
			setCommandPosFields(pos);
			activeInput = null;
			focusedId = null;
			return;
		}
		commandPosError = null;
		if (submit(new AreaGuiAction.SetCommandGroupPos(
				commandsArea,
				commandsGroup,
				pos))) {
			activeInput = null;
			focusedId = null;
		}
	}

	private void setCommandGroupPosToPlayer() {
		LocalPlayer player = minecraft.player;
		if (player == null) {
			return;
		}
		setCommandGroupPosFromButton(player.position());
	}

	private void setCommandGroupTrigger(boolean enter) {
		if (AreaGuiStore.isBusy() || commandsArea == null || (!commandsDraft && currentCommandGroup() == null)) {
			return;
		}
		if (commandsDraft) {
			commandsDraftEnter = enter;
			return;
		}
		AreaCommandGroup group = currentCommandGroup();
		if (group.enter() == enter) {
			return;
		}
		if (submit(new AreaGuiAction.SetCommandGroupTrigger(commandsArea, commandsGroup, enter))) {
			activeInput = null;
			focusedId = null;
		}
	}

	private void beginDrag(DragKind kind, int index) {
		if (AreaGuiStore.isBusy()) {
			return;
		}
		if (kind == DragKind.COMMAND) {
			if (commandsGroup < 0) {
				return;
			}
			for (CommandRow row : commandRows) {
				if (row.isNew()) {
					return;
				}
			}
			AreaCommandGroup group = currentCommandGroup();
			if (group == null || index < 0 || index >= group.commands().size()) {
				return;
			}
		} else {
			AreaGuiState.AreaEntry entry = commandsEntry();
			if (entry == null) {
				return;
			}
			List<AreaCommandGroup> groups = entry.commands().groups();
			if (index < 0 || index >= groups.size()) {
				return;
			}
		}
		dragKind = kind;
		dragFrom = index;
		dragTo = index;
		dragOver = -1;
		dragAfter = false;
		activeInput = null;
		focusedId = null;
	}

	private void updateDragTarget(double mouseY) {
		if (dragKind == DragKind.NONE) {
			return;
		}
		boolean wantCommand = dragKind == DragKind.COMMAND;
		int total;
		if (wantCommand) {
			AreaCommandGroup group = currentCommandGroup();
			if (group == null) {
				return;
			}
			total = group.commands().size();
		} else {
			AreaGuiState.AreaEntry entry = commandsEntry();
			if (entry == null) {
				return;
			}
			total = entry.commands().groups().size();
		}
		List<DragRow> visible = new ArrayList<>();
		for (DragRow row : dragRows) {
			if (row.command() == wantCommand) {
				visible.add(row);
			}
		}
		if (visible.isEmpty()) {
			return;
		}
		int currentIndex = -1;
		for (int i = 0; i < visible.size(); i++) {
			if (visible.get(i).index() == dragFrom) {
				currentIndex = i;
				break;
			}
		}
		int slot = 0;
		for (DragRow row : visible) {
			if (mouseY > row.y() + row.h() / 2F) {
				slot++;
			}
		}
		if (slot == currentIndex || slot == currentIndex + 1) {
			dragTo = dragFrom;
			dragOver = -1;
			dragAfter = false;
			return;
		}
		if (slot >= visible.size()) {
			dragOver = visible.get(visible.size() - 1).index();
			dragAfter = true;
			dragTo = total - 1;
		} else {
			int anchor = visible.get(slot).index();
			dragOver = anchor;
			dragAfter = false;
			dragTo = dragFrom < anchor ? anchor - 1 : anchor;
		}
		dragTo = Math.max(0, Math.min(total - 1, dragTo));
	}

	private void finishDrag() {
		DragKind kind = dragKind;
		int from = dragFrom;
		int to = dragTo;
		dragKind = DragKind.NONE;
		dragFrom = -1;
		dragTo = -1;
		dragOver = -1;
		dragAfter = false;
		if (kind == DragKind.NONE || from < 0 || to < 0 || from == to || AreaGuiStore.isBusy()) {
			return;
		}
		if (kind == DragKind.GROUP) {
			submit(new AreaGuiAction.MoveCommandGroup(commandsArea, from, to));
		} else {
			submit(new AreaGuiAction.MoveCommand(commandsArea, commandsGroup, from, to));
		}
	}

	private float renderEventsBody(float cx, float cw, float y) {
		AreaGuiState.AreaEntry entry = commandsEntry();
		if (entry == null) {
			return y;
		}
		if (modalMessageKey != null) {
			return renderCommandsModal(cx, cw, y);
		}
		if (eventsSpawnForm) {
			return renderEventsSpawnForm(entry, cx, cw, y);
		}
		if (!commandsDraft && commandsGroup >= 0 && currentCommandGroup() == null) {
			commandsGroup = -1;
			commandRows.clear();
			commandPosError = null;
			activeInput = null;
		}
		if (!commandsDraft && commandsGroup < 0) {
			return renderEventsListPage(entry, cx, cw, y);
		}
		return renderCommandGroupPage(entry, cx, cw, y);
	}

	private float renderCommandsModal(float cx, float cw, float y) {
		boolean danger = modalDanger;
		int accent = danger ? AreaGuiTheme.DANGER : AreaGuiTheme.ACCENT;
		icon(UiIcon.WARNING, cx, y + 1F, accent);
		textTrunc(tr("loquat.gui.header.confirm"), cx + 18F, y, cw - 18F, AreaGuiTheme.TEXT);
		y += 16F;
		y = drawCallout(tr(modalMessageKey, modalMessageArgs), cx, y, cw, danger) + 10F;
		float gap = 8F;
		float bw = (cw - gap) / 2F;
		drawButton(
				"commands:modal:cancel",
				cx,
				y,
				bw,
				AreaGuiTheme.CONTROL_HEIGHT,
				tr("loquat.gui.button.cancel"),
				null,
				null,
				STYLE_SECONDARY,
				true,
				false,
				null,
				() -> dismissModal(false));
		drawButton(
				"commands:modal:confirm",
				cx + bw + gap,
				y,
				bw,
				AreaGuiTheme.CONTROL_HEIGHT,
				tr(modalConfirmLabelKey),
				null,
				null,
				danger ? STYLE_DANGER : STYLE_PRIMARY,
				true,
				false,
				null,
				() -> dismissModal(true));
		return y + AreaGuiTheme.CONTROL_HEIGHT;
	}

	private float renderEventsListPage(AreaGuiState.AreaEntry entry, float cx, float cw, float y) {
		boolean busy = AreaGuiStore.showsBusy();
		List<AreaCommandGroup> groups = entry.commands().groups();
		List<AreaGuiState.EventEntry> events = entry.events();
		EventsFilter[] filters = EventsFilter.values();
		float gap = 4F;
		float tabW = (cw - gap * (filters.length - 1)) / filters.length;
		for (int i = 0; i < filters.length; i++) {
			EventsFilter filter = filters[i];
			drawButton(
					"events:tab:" + filter.name().toLowerCase(Locale.ROOT),
					cx + i * (tabW + gap),
					y,
					tabW,
					AreaGuiTheme.CONTROL_HEIGHT,
					tr(filter.key),
					null,
					null,
					eventsFilter == filter ? STYLE_PRIMARY : STYLE_SECONDARY,
					!busy,
					false,
					null,
					busy ? null : () -> setEventsFilter(filter));
		}
		y += AreaGuiTheme.CONTROL_HEIGHT + 8F;
		String caption = tr(switch (eventsFilter) {
			case ALL -> "loquat.gui.events.allHint";
			case COMMANDS -> "loquat.gui.events.commandsHint";
			case EVENTS -> "loquat.gui.events.eventsHint";
		});
		y = drawWrapped(caption, cx, y, cw, AreaGuiTheme.TEXT_MUTED) + 8F;
		boolean showGroups = eventsFilter != EventsFilter.EVENTS;
		boolean showEvents = eventsFilter != EventsFilter.COMMANDS;
		if (showGroups) {
			sectionLabel(tr("loquat.gui.commands.groups", groups.size(), groups.size()), cx + 2F, y);
			y += 14F;
			if (groups.isEmpty()) {
				text(tr("loquat.gui.commands.emptyGroups"), cx + 2F, y, AreaGuiTheme.TEXT_MUTED);
				y += 18F;
			} else {
				for (int index = 0; index < groups.size(); index++) {
					y = drawCommandGroupCard(index, groups.get(index), cx, cw, y, busy);
					y += 6F;
				}
			}
		}
		if (showGroups && showEvents) {
			y += 4F;
		}
		if (showEvents) {
			sectionLabel(tr("loquat.gui.events.events", events.size()), cx + 2F, y);
			y += 14F;
			if (events.isEmpty()) {
				text(tr("loquat.gui.events.emptyEvents"), cx + 2F, y, AreaGuiTheme.TEXT_MUTED);
				y += 18F;
			} else {
				for (int index = 0; index < events.size(); index++) {
					y = drawEventCard(index, events.get(index), cx, cw, y, busy);
					y += 6F;
				}
			}
		}
		return y + 4F;
	}

	private void renderEventsAddFooter(float cx, float cw, float contentBottom, boolean closing) {
		boolean busy = AreaGuiStore.showsBusy();
		float footerY = contentBottom - AreaGuiTheme.CONTROL_HEIGHT;
		eventsAddX = cx;
		eventsAddY = footerY;
		eventsAddW = cw;
		eventsAddH = AreaGuiTheme.CONTROL_HEIGHT;
		String label;
		UiIcon icon;
		boolean canAdd;
		List<Component> tip = null;
		Runnable action;
		if (eventsFilter == EventsFilter.COMMANDS) {
			AreaGuiState.AreaEntry entry = commandsEntry();
			boolean canAddGroup = entry != null && entry.commands().count(true) < MAX_GROUPS_PER_TRIGGER;
			label = tr("loquat.gui.events.menu.addGroup");
			icon = UiIcon.COMMAND;
			canAdd = canAddGroup;
			if (!canAddGroup) {
				tip = List.of(tc("loquat.gui.error.groupLimit", MAX_GROUPS_PER_TRIGGER));
			}
			action = this::openEventsAddGroup;
		} else if (eventsFilter == EventsFilter.EVENTS) {
			boolean spawnAvailable = state != null && state.spawnAvailable();
			label = tr("loquat.gui.events.menu.addSpawn");
			icon = UiIcon.CUBE;
			canAdd = spawnAvailable;
			if (!spawnAvailable) {
				tip = List.of(tc("loquat.gui.reason.spawnUnavailable"));
			}
			action = this::openEventsSpawnForm;
		} else {
			label = tr("loquat.gui.events.add");
			icon = UiIcon.PLUS;
			canAdd = true;
			action = this::toggleEventsMenu;
		}
		if (busy) {
			tip = List.of(tc("loquat.gui.reason.pending"));
		}
		boolean clickable = canAdd && !busy && !closing;
		drawButton(
				"events:add",
				cx,
				footerY,
				cw,
				AreaGuiTheme.CONTROL_HEIGHT,
				label,
				icon,
				null,
				STYLE_PRIMARY,
				clickable,
				false,
				tip,
				clickable ? action : null);
	}

	private float drawEventCard(
			int index,
			AreaGuiState.EventEntry event,
			float cx,
			float cw,
			float y,
			boolean busy) {
		float h = 56F;
		float btn = AreaGuiTheme.SMALL_CONTROL_HEIGHT;
		String id = "events:event:" + index;
		float hov = hover(id, cx, y, cw, h, !busy);
		int bg = busy ? AreaGuiTheme.CARD_DISABLED :
				GuiDraw.mix(AreaGuiTheme.CARD, AreaGuiTheme.CARD_HOVER, hov * 0.6F);
		box(cx, y, cw, h, AreaGuiTheme.CARD_RADIUS, bg);
		float textX = cx + 10F;
		float stopX = cx + cw - 6F - btn;
		String name = eventDisplayName(event.type());
		textTrunc(
				name,
				textX,
				y + 7F,
				Math.max(0F, stopX - 6F - textX),
				busy ? AreaGuiTheme.TEXT_DISABLED : AreaGuiTheme.TEXT);
		String detail;
		if (event.spawner() != null) {
			String difficulty = event.difficulty() == null ? tr("loquat.gui.spawn.defaultDifficulty") :
					event.difficulty().toString();
			detail = tr(
					"loquat.gui.events.spawnSummary",
					event.spawner().toString(),
					difficulty,
					Math.min(event.wave(), event.totalWaves()),
					event.totalWaves());
		} else {
			detail = event.type().toString();
		}
		textTrunc(
				detail,
				textX,
				y + 21F,
				cw - 20F,
				busy ? AreaGuiTheme.TEXT_DISABLED : AreaGuiTheme.TEXT_SECONDARY);
		String runtime = tr("loquat.gui.events.elapsed", formatDuration(event.ticksExisted()));
		if (event.expireTicks() > 0) {
			int remaining = Math.max(0, event.expireTicks() - event.ticksWithoutPlayers());
			runtime += " · " + tr("loquat.gui.events.expire", formatDuration(remaining));
		} else {
			runtime += " · " + tr("loquat.gui.events.neverExpires");
		}
		textTrunc(runtime, textX, y + 35F, cw - 20F, AreaGuiTheme.TEXT_MUTED);
		drawIconButton(
				"events:event:stop:" + index,
				stopX,
				y + (h - btn) / 2F,
				UiIcon.CLOSE,
				List.of(tc("loquat.gui.events.stop")),
				!busy,
				false,
				false,
				busy ? null : () -> showStopEventModal(event));
		return y + h;
	}

	private void showStopEventModal(AreaGuiState.EventEntry event) {
		if (modalMessageKey != null || AreaGuiStore.isBusy()) {
			return;
		}
		activeInput = null;
		focusedId = "commands:modal:cancel";
		modalMessageKey = "loquat.gui.events.stop.warning";
		modalMessageArgs = new Object[]{eventDisplayName(event.type())};
		modalDanger = true;
		modalConfirmLabelKey = "loquat.gui.events.stop";
		modalConfirmAction = () -> submit(new AreaGuiAction.StopEvent(event.id()));
		modalCancelAction = null;
	}

	private static String eventDisplayName(Identifier type) {
		String key = "loquat".equals(type.getNamespace()) ?
				"loquat.event_type." + type.getPath() :
				"loquat.event_type." + type.getNamespace() + "." + type.getPath();
		return Component.translatableWithFallback(key, type.toString()).getString();
	}

	private static String formatDuration(int ticks) {
		int clamped = Math.max(0, ticks);
		int seconds = clamped / 20;
		if (seconds >= 60) {
			return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
		}
		return String.format(Locale.ROOT, "%.1fs", clamped / 20.0);
	}

	private void renderEventsMenu(float alpha) {
		if (eventsAddH <= 0F || leftMode != LeftMode.EVENTS) {
			return;
		}
		boolean busy = AreaGuiStore.showsBusy();
		boolean spawnAvailable = state != null && state.spawnAvailable();
		AreaGuiState.AreaEntry entry = commandsEntry();
		boolean canAddGroup = !busy && entry != null &&
				entry.commands().count(true) < MAX_GROUPS_PER_TRIGGER;
		boolean canAddSpawn = !busy && spawnAvailable;
		float pad = 4F;
		float rowH = AreaGuiTheme.CONTROL_HEIGHT;
		float menuW = Math.max(140F, eventsAddW);
		float menuH = rowH * 2F + pad * 2F + 2F;
		float x = clamp(eventsAddX, 4F, Math.max(4F, width - 4F - menuW));
		float y = eventsAddY - menuH - 4F;
		if (y < 4F) {
			y = Math.min(height - 4F - menuH, eventsAddY + eventsAddH + 4F);
		}
		layerAlpha = alpha;
		suppressHits = !eventsMenuOpen;
		elevation(x, y, menuW, menuH, AreaGuiTheme.CARD_RADIUS, 1F);
		box(x, y, menuW, menuH, AreaGuiTheme.CARD_RADIUS, AreaGuiTheme.PANEL_RAISED);
		float rowX = x + pad;
		float rowW = menuW - pad * 2F;
		float rowY = y + pad;
		List<Component> groupTip = null;
		if (busy) {
			groupTip = List.of(tc("loquat.gui.reason.pending"));
		} else if (!canAddGroup) {
			groupTip = List.of(tc("loquat.gui.error.groupLimit", MAX_GROUPS_PER_TRIGGER));
		}
		drawButton(
				"events:menu:group",
				rowX,
				rowY,
				rowW,
				rowH,
				tr("loquat.gui.events.menu.addGroup"),
				UiIcon.COMMAND,
				null,
				STYLE_SECONDARY,
				canAddGroup,
				false,
				groupTip,
				canAddGroup ? this::openEventsAddGroup : null);
		rowY += rowH + 2F;
		List<Component> spawnTip = null;
		if (busy) {
			spawnTip = List.of(tc("loquat.gui.reason.pending"));
		} else if (!spawnAvailable) {
			spawnTip = List.of(tc("loquat.gui.reason.spawnUnavailable"));
		}
		drawButton(
				"events:menu:spawn",
				rowX,
				rowY,
				rowW,
				rowH,
				tr("loquat.gui.events.menu.addSpawn"),
				UiIcon.CUBE,
				null,
				STYLE_SECONDARY,
				canAddSpawn,
				false,
				spawnTip,
				canAddSpawn ? this::openEventsSpawnForm : null);
		suppressHits = false;
		layerAlpha = 1F;
	}

	private float drawCommandGroupCard(
			int index,
			AreaCommandGroup group,
			float cx,
			float cw,
			float y,
			boolean busy) {
		float h = 44F;
		float btn = AreaGuiTheme.SMALL_CONTROL_HEIGHT;
		String id = "commands:group:" + index;
		float hov = hover(id, cx, y, cw, h, !busy);
		int bg = busy ? AreaGuiTheme.CARD_DISABLED :
				GuiDraw.mix(AreaGuiTheme.CARD, AreaGuiTheme.CARD_HOVER, hov);
		box(cx, y, cw, h, AreaGuiTheme.CARD_RADIUS, bg);
		if (dragKind == DragKind.GROUP && dragOver == index) {
			float lineY = dragAfter ? y + h + 1F : y - 3F;
			box(cx, lineY, cw, 2F, 1F, AreaGuiTheme.ACCENT);
		}
		icon(
				UiIcon.GRIP,
				cx + 4F,
				y + (h - 12F) / 2F,
				busy ? AreaGuiTheme.TEXT_DISABLED : AreaGuiTheme.TEXT_MUTED);
		String triggerLabel = tr(group.enter() ? "loquat.gui.commands.tab.enter" :
				"loquat.gui.commands.tab.leave");
		int triggerColor = group.enter() ? AreaGuiTheme.ACCENT : AreaGuiTheme.INFO;
		float triggerW = font.width(triggerLabel) + 10F;
		float triggerX = cx + cw - 6F - btn - 6F - triggerW;
		box(
				triggerX,
				y + 6F,
				triggerW,
				13F,
				6F,
				GuiDraw.withAlpha(triggerColor, 0.18F));
		textCentered(triggerLabel, triggerX + triggerW / 2F, y + 8.5F, triggerColor);
		textTrunc(
				tr("loquat.gui.commands.group", index + 1),
				cx + 20F,
				y + 8F,
				Math.max(0F, triggerX - 4F - (cx + 20F)),
				busy ? AreaGuiTheme.TEXT_DISABLED : AreaGuiTheme.TEXT);
		String summary = tr(
				"loquat.gui.commands.groupSummary",
				group.commands().size(),
				formatCoord(group.pos().x),
				formatCoord(group.pos().y),
				formatCoord(group.pos().z));
		textTrunc(
				summary,
				cx + 20F,
				y + 23F,
				cw - 20F - btn - 8F,
				busy ? AreaGuiTheme.TEXT_DISABLED : AreaGuiTheme.TEXT_SECONDARY);
		addHot(
				id,
				cx,
				y,
				cw,
				h,
				!busy,
				true,
				null,
				null,
				busy ? null : () -> openCommandGroup(index));
		addHot(
				"commands:group:drag:" + index,
				cx,
				y,
				16F,
				h,
				!busy,
				false,
				null,
				List.of(tc("loquat.gui.commands.drag")),
				busy ? null : () -> beginDrag(DragKind.GROUP, index));
		drawIconButton(
				"commands:delGroup:" + index,
				cx + cw - 6F - btn,
				y + (h - btn) / 2F,
				UiIcon.TRASH,
				List.of(tc("loquat.gui.commands.deleteGroup")),
				!busy,
				false,
				false,
				busy ? null : () -> deleteCommandGroup(index));
		dragRows.add(new DragRow(false, index, y, h));
		return y + h;
	}

	private float renderCommandGroupPage(AreaGuiState.AreaEntry entry, float cx, float cw, float y) {
		AreaCommandGroup group = commandsDraft ? null : currentCommandGroup();
		if (!commandsDraft && group == null) {
			return y;
		}
		boolean busy = AreaGuiStore.showsBusy();
		boolean isEnter = commandsDraft ? commandsDraftEnter : group.enter();
		int savedCount = commandsDraft ? 0 : group.commands().size();
		float gap = 6F;
		float bw = (cw - gap) / 2F;
		sectionLabel(tr("loquat.gui.commands.trigger"), cx + 2F, y);
		y += 14F;
		drawButton(
				"commands:trigger:enter",
				cx,
				y,
				bw,
				AreaGuiTheme.CONTROL_HEIGHT,
				tr("loquat.gui.commands.tab.enter"),
				null,
				null,
				isEnter ? STYLE_PRIMARY : STYLE_SECONDARY,
				!busy,
				false,
				null,
				busy ? null : () -> setCommandGroupTrigger(true));
		drawButton(
				"commands:trigger:leave",
				cx + bw + gap,
				y,
				bw,
				AreaGuiTheme.CONTROL_HEIGHT,
				tr("loquat.gui.commands.tab.leave"),
				null,
				null,
				isEnter ? STYLE_SECONDARY : STYLE_PRIMARY,
				!busy,
				false,
				null,
				busy ? null : () -> setCommandGroupTrigger(false));
		y += AreaGuiTheme.CONTROL_HEIGHT + 12F;

		sectionLabel(tr("loquat.gui.commands.position"), cx + 2F, y);
		y += 14F;
		float fieldW = (cw - gap * 2F) / 3F;
		text("X", cx + 2F, y, AreaGuiTheme.TEXT_MUTED);
		text("Y", cx + fieldW + gap + 2F, y, AreaGuiTheme.TEXT_MUTED);
		text("Z", cx + (fieldW + gap) * 2F + 2F, y, AreaGuiTheme.TEXT_MUTED);
		y += 11F;
		drawCommandInput(
				"commands:pos:x",
				cx,
				y,
				fieldW,
				commandPosX,
				"X",
				!busy,
				() -> commitCommandPosition(commandPosX));
		drawCommandInput(
				"commands:pos:y",
				cx + fieldW + gap,
				y,
				fieldW,
				commandPosY,
				"Y",
				!busy,
				() -> commitCommandPosition(commandPosY));
		drawCommandInput(
				"commands:pos:z",
				cx + (fieldW + gap) * 2F,
				y,
				fieldW,
				commandPosZ,
				"Z",
				!busy,
				() -> commitCommandPosition(commandPosZ));
		y += AreaGuiTheme.CONTROL_HEIGHT + 3F;
		if (commandPosError != null) {
			textTrunc(commandPosError, cx + 2F, y, cw - 4F, AreaGuiTheme.DANGER);
			y += 12F;
		} else {
			y += 3F;
		}
		drawButton(
				"commands:pos:center",
				cx,
				y,
				bw,
				AreaGuiTheme.CONTROL_HEIGHT,
				tr("loquat.gui.commands.pos.center"),
				null,
				null,
				STYLE_SECONDARY,
				!busy,
				false,
				null,
				busy ? null : () -> setCommandGroupPosFromButton(entry.center()));
		drawButton(
				"commands:pos:me",
				cx + bw + gap,
				y,
				bw,
				AreaGuiTheme.CONTROL_HEIGHT,
				tr("loquat.gui.commands.pos.me"),
				null,
				null,
				STYLE_SECONDARY,
				!busy,
				false,
				null,
				busy ? null : this::setCommandGroupPosToPlayer);
		y += AreaGuiTheme.CONTROL_HEIGHT + 12F;

		sectionLabel(tr("loquat.gui.commands.commands", savedCount, MAX_COMMANDS_PER_GROUP), cx + 2F, y);
		y += 14F;
		if (commandRows.isEmpty()) {
			text(tr("loquat.gui.commands.emptyCommands"), cx + 2F, y, AreaGuiTheme.TEXT_MUTED);
			y += 18F;
		} else {
			for (int i = 0; i < commandRows.size(); i++) {
				y = drawCommandRow(i, commandRows.get(i), cx, cw, y, busy);
				y += 5F;
			}
		}
		boolean canAdd = !busy && savedCount < MAX_COMMANDS_PER_GROUP;
		List<Component> tip = null;
		if (busy) {
			tip = List.of(tc("loquat.gui.reason.pending"));
		} else if (!canAdd) {
			tip = List.of(tc("loquat.gui.error.commandLimit", MAX_COMMANDS_PER_GROUP));
		}
		drawButton(
				"commands:addCommand",
				cx,
				y + 2F,
				cw,
				AreaGuiTheme.CONTROL_HEIGHT,
				tr("loquat.gui.commands.addCommand"),
				UiIcon.PLUS,
				savedCount + "/" + MAX_COMMANDS_PER_GROUP,
				STYLE_PRIMARY,
				canAdd,
				false,
				tip,
				busy ? null : this::addCommandRow);
		return y + AreaGuiTheme.CONTROL_HEIGHT + 6F;
	}

	private float drawCommandRow(int index, CommandRow row, float cx, float cw, float y, boolean busy) {
		float h = AreaGuiTheme.CONTROL_HEIGHT;
		float handleW = 16F;
		float btn = AreaGuiTheme.SMALL_CONTROL_HEIGHT;
		float inputX = cx + handleW + 2F;
		float delX = cx + cw - btn;
		float inputW = Math.max(40F, delX - 4F - inputX);
		boolean hasNewRow = false;
		for (CommandRow other : commandRows) {
			if (other.isNew()) {
				hasNewRow = true;
				break;
			}
		}
		boolean dragEnabled = !busy && !hasNewRow;
		addHot(
				"commands:cmd:drag:" + index,
				cx,
				y,
				handleW,
				h,
				dragEnabled,
				false,
				null,
				List.of(tc("loquat.gui.commands.drag")),
				dragEnabled ? () -> beginDrag(DragKind.COMMAND, index) : null);
		icon(
				UiIcon.GRIP,
				cx + 2F,
				y + (h - 12F) / 2F,
				dragEnabled ? AreaGuiTheme.TEXT_MUTED : AreaGuiTheme.TEXT_DISABLED);
		dragRows.add(new DragRow(true, index, y, h));
		drawCommandInput(
				"commands:cmd:" + index,
				inputX,
				y,
				inputW,
				row.input,
				tr("loquat.gui.commands.commandPlaceholder"),
				!busy,
				() -> commitCommandRow(row));
		drawIconButton(
				"commands:cmd:del:" + index,
				delX,
				y + (h - btn) / 2F,
				UiIcon.TRASH,
				List.of(tc("loquat.gui.commands.deleteCommand")),
				!busy,
				false,
				false,
				busy ? null : () -> deleteCommandRow(index));
		float total = h;
		if (row.error != null) {
			textTrunc(row.error, inputX, y + h + 1F, inputW, AreaGuiTheme.DANGER);
			total += 11F;
		}
		if (dragKind == DragKind.COMMAND && dragOver == index) {
			float lineY = dragAfter ? y + h + 1F : y - 3F;
			box(inputX, lineY, inputW, 2F, 1F, AreaGuiTheme.ACCENT);
		}
		return y + total;
	}

	private void drawCommandInput(
			String id,
			float x,
			float y,
			float w,
			TextInput input,
			String placeholder,
			boolean enabled,
			@Nullable Runnable onEnter) {
		float h = AreaGuiTheme.CONTROL_HEIGHT;
		boolean focused = enabled && activeInput == input;
		String error = !enabled ? null : inputError(input);
		float hov = hover(id, x, y, w, h, enabled);
		int bg;
		if (!enabled) {
			bg = AreaGuiTheme.CONTROL_DISABLED;
		} else if (error != null) {
			bg = GuiDraw.mix(AreaGuiTheme.PANEL_INSET, AreaGuiTheme.DANGER, focused ? 0.22F : 0.14F);
		} else if (focused) {
			bg = GuiDraw.mix(AreaGuiTheme.CONTROL_HOVER, AreaGuiTheme.ACCENT, 0.06F);
		} else {
			bg = GuiDraw.mix(AreaGuiTheme.PANEL_INSET, AreaGuiTheme.CONTROL, hov * 0.8F);
		}
		box(x, y, w, h, AreaGuiTheme.CONTROL_RADIUS, bg);
		float textX = x + 8F;
		float textY = y + Math.round((h - 9F) / 2F);
		float maxW = Math.max(8F, w - 16F);
		int color = !enabled ? AreaGuiTheme.TEXT_DISABLED : (focused ? AreaGuiTheme.TEXT : AreaGuiTheme.TEXT_SECONDARY);
		String value = input.value();
		if (value.isEmpty()) {
			if (focused) {
				drawCaret(textX, textY);
			} else {
				textTrunc(placeholder, textX, textY, maxW, AreaGuiTheme.TEXT_MUTED);
			}
		} else {
			drawInputValue(input, textX, textY, maxW, color, focused);
		}
		if (isFocused(id) && enabled) {
			focusRing(x - 1F, y - 1F, w + 2F, h + 2F);
		}
		if (focused && commandRowOf(input) != null && y + h > clipY0 && y < clipY1) {
			commandSuggestionAnchorValid = true;
			commandSuggestionAnchorX = x;
			commandSuggestionAnchorY = y;
			commandSuggestionAnchorW = w;
			commandSuggestionAnchorH = h;
		}
		addHot(id, x, y, w, h, enabled, true, input, null, null);
		if (focused) {
			enterAction = onEnter;
		}
	}

	private void renderCommandSuggestions() {
		if (leftMode != LeftMode.EVENTS || leftDrawMode != LeftMode.EVENTS || modalMessageKey != null ||
				AreaGuiStore.isBusy() || !commandSuggestionAnchorValid || !commandInputSuggestions.isOpen()) {
			commandInputSuggestions.invalidateLayout();
			return;
		}
		List<Suggestion> suggestions = commandInputSuggestions.suggestions();
		int total = suggestions.size();
		float maxTextW = 0F;
		for (Suggestion suggestion : suggestions) {
			maxTextW = Math.max(maxTextW, font.width(suggestion.getText()));
		}
		float belowY = commandSuggestionAnchorY + commandSuggestionAnchorH + 3F;
		float belowSpace = height - 4F - belowY;
		float aboveSpace = commandSuggestionAnchorY - 3F - 4F;
		int belowRows = Math.max(0, (int) Math.floor(belowSpace / COMMAND_SUGGESTION_ROW_HEIGHT));
		int aboveRows = Math.max(0, (int) Math.floor(aboveSpace / COMMAND_SUGGESTION_ROW_HEIGHT));
		int wantedRows = Math.min(COMMAND_SUGGESTION_MAX_ROWS, total);
		boolean openBelow = belowRows >= wantedRows || belowRows >= aboveRows;
		int availableRows = openBelow ? belowRows : aboveRows;
		int rows = Math.min(wantedRows, Math.max(1, availableRows));
		float popupH = rows * COMMAND_SUGGESTION_ROW_HEIGHT + COMMAND_SUGGESTION_PADDING * 2F;
		float y = openBelow ? belowY : commandSuggestionAnchorY - 3F - popupH;
		y = clamp(y, 4F, Math.max(4F, height - 4F - popupH));
		boolean scrollable = total > rows;
		float maxW = Math.max(24F, Math.min(340F, width - 8F));
		float desiredW = Math.max(commandSuggestionAnchorW,
				maxTextW + 16F + (scrollable ? 14F : 0F));
		float w = Math.min(desiredW, maxW);
		float x = clamp(commandSuggestionAnchorX, 4F, Math.max(4F, width - 4F - w));
		commandInputSuggestions.setLayout(
				x,
				y,
				w,
				popupH,
				COMMAND_SUGGESTION_PADDING,
				COMMAND_SUGGESTION_ROW_HEIGHT,
				rows);
		int offset = commandInputSuggestions.offset();
		int selected = commandInputSuggestions.selectedIndex();
		layerAlpha = 1F;
		suppressHits = false;
		elevation(x, y, w, popupH, AreaGuiTheme.CARD_RADIUS, 1F);
		box(x, y, w, popupH, AreaGuiTheme.CARD_RADIUS, AreaGuiTheme.PANEL_RAISED);
		float[] oldClip = clip(x, y, x + w, y + popupH);
		float textW = Math.max(8F, w - 16F - (scrollable ? 14F : 0F));
		for (int i = 0; i < rows; i++) {
			int index = offset + i;
			Suggestion suggestion = suggestions.get(index);
			float rowY = y + COMMAND_SUGGESTION_PADDING + i * COMMAND_SUGGESTION_ROW_HEIGHT;
			String id = "commands:suggest:" + index;
			float hov = hover(id, x + 2F, rowY, w - 4F, COMMAND_SUGGESTION_ROW_HEIGHT, true);
			boolean isSelected = index == selected;
			if (isSelected || hov > 0.01F) {
				int bg = isSelected
						? GuiDraw.mix(AreaGuiTheme.ACCENT_SOFT, AreaGuiTheme.ACCENT_SOFT_HOVER, hov)
						: GuiDraw.withAlpha(AreaGuiTheme.CONTROL_HOVER, hov);
				box(x + 2F, rowY, w - 4F, COMMAND_SUGGESTION_ROW_HEIGHT, 4F, bg);
			}
			if (isSelected) {
				box(
						x + 2F,
						rowY + 2F,
						2F,
						COMMAND_SUGGESTION_ROW_HEIGHT - 4F,
						1F,
						AreaGuiTheme.ACCENT);
			}
			String shown = GuiDraw.truncate(font, suggestion.getText(), Math.max(0, Math.round(textW)));
			text(
					shown,
					x + 9F,
					rowY + Math.round((COMMAND_SUGGESTION_ROW_HEIGHT - 9F) / 2F),
					isSelected ? AreaGuiTheme.TEXT :
							GuiDraw.mix(AreaGuiTheme.TEXT_SECONDARY, AreaGuiTheme.TEXT, hov));
			List<Component> tooltip = suggestion.getTooltip() == null ? null :
					List.of(ComponentUtils.fromMessage(suggestion.getTooltip()));
			addHot(
					id,
					x + 2F,
					rowY,
					w - 4F,
					COMMAND_SUGGESTION_ROW_HEIGHT,
					true,
					false,
					null,
					tooltip,
					null);
		}
		if (scrollable) {
			if (offset > 0) {
				icon(UiIcon.CHEVRON_UP, x + w - 14F, y + 1F, AreaGuiTheme.TEXT_SECONDARY);
			}
			if (offset + rows < total) {
				icon(UiIcon.CHEVRON_DOWN, x + w - 14F, y + popupH - 12F, AreaGuiTheme.TEXT_SECONDARY);
			}
		}
		unclip(oldClip);
	}

	@Nullable
	private String inputError(TextInput input) {
		if (input == commandPosX || input == commandPosY || input == commandPosZ) {
			return commandPosError;
		}
		CommandRow row = commandRowOf(input);
		return row == null ? null : row.error;
	}

	private float renderFormBody(float cx, float cw, float y) {
		if (formKind == null) {
			return y;
		}
		return switch (formKind) {
			case COLOR -> renderColorForm(cx, cw, y);
			case TAGS -> renderTagsForm(cx, cw, y);
			case PLACE -> renderPlaceForm(cx, cw, y);
			case RESTRICTIONS -> renderRestrictionsForm(cx, cw, y);
			default -> y;
		};
	}

	// Shared validation state for the current form frame.
	@Nullable
	private String formError;
	private boolean formSubmitEnabled;
	@Nullable
	private Runnable formSubmitAction;
	private String formSubmitLabel = "loquat.gui.button.apply";
	@Nullable
	private String formStatus;
	private boolean formStatusDanger;

	private void beginFormFooter() {
		formError = null;
		formSubmitEnabled = false;
		formSubmitAction = null;
		formSubmitLabel = "loquat.gui.button.apply";
		formStatus = null;
		formStatusDanger = false;
	}

	private void finishFormFooter() {
		boolean busy = AreaGuiStore.showsBusy();
		if (formError != null) {
			formStatus = formError;
			formStatusDanger = true;
		} else if (busy) {
			formStatus = tr("loquat.gui.pending");
			formStatusDanger = false;
		}
	}

	private float renderColorForm(float cx, float cw, float y) {
		beginFormFooter();
		boolean busy = AreaGuiStore.showsBusy();
		List<UUID> targets = resolveScope();
		boolean canSubmitColor = colorUseDefault || parseHexColor(hexInput.value()) != null;
		Runnable colorEnter = canSubmitColor && !busy && !targets.isEmpty() ? this::submitColor : null;
		// Current / mixed marker.
		String summary = currentColorSummary();
		Integer swatchRgb = currentColorSwatch(targets);
		float sw = 12F;
		int swatchColor = swatchRgb != null ? (0xFF000000 | swatchRgb) : GuiDraw.mix(AreaGuiTheme.CONTROL, AreaGuiTheme.ACCENT, 0.35F);
		box(cx, y, sw, sw, 3F, swatchColor);
		textTrunc(tr("loquat.gui.color.current", summary), cx + sw + 6F, y + 1.5F, cw - sw - 6F, AreaGuiTheme.TEXT_SECONDARY);
		y += sw + 10F;

		text(tr("loquat.gui.color.presets"), cx, y, AreaGuiTheme.TEXT_MUTED);
		y += 12F;
		int size = 28;
		int gap = 8;
		int cols = Math.max(1, (int) ((cw + gap) / (size + gap)));
		Integer currentRgb = colorUseDefault ? null : parseHexColor(hexInput.value());
		for (int i = 0; i < COLOR_PRESETS.length; i++) {
			int preset = COLOR_PRESETS[i];
			int col = i % cols;
			int row = i / cols;
			float px = cx + col * (size + gap);
			float py = y + row * (size + gap);
			if (py + size > y + (COLOR_PRESETS.length + cols - 1) / cols * (size + gap)) {
				// Keep the grid inside its measured band; this branch is only a guard for unusual widths.
			}
			String id = "color:preset:" + i;
			boolean selected = currentRgb != null && (currentRgb & 0xFFFFFF) == preset;
			float hover = hover(id, px, py, size, size, true);
			float selectedAmount = toggle("preset:" + i, selected);
			float glow = Math.max(selectedAmount, hover * 0.48F);
			if (glow > 0.02F) {
				box(px - 2F, py - 2F, size + 4F, size + 4F, AreaGuiTheme.CARD_RADIUS + 2F, GuiDraw.withAlpha(AreaGuiTheme.ACCENT, 0.42F * glow));
			}
			box(px, py, size, size, AreaGuiTheme.CARD_RADIUS, 0xFF000000 | preset);
			float checkAmount = Math.max(selectedAmount, hover);
			if (checkAmount > 0.08F) {
				int checkColor = (luminance(preset) > 0.6F) ? AreaGuiTheme.TEXT_ON_ACCENT : AreaGuiTheme.WHITE;
				icon(
						UiIcon.CHECK,
						px + (size - 12F) / 2F,
						py + (size - 12F) / 2F,
						GuiDraw.withAlpha(checkColor, clamp((checkAmount - 0.08F) / 0.35F, 0F, 1F)));
			}
			if (isFocused(id)) {
				focusRing(px - 1F, py - 1F, size + 2F, size + 2F);
			}
			addHot(id, px, py, size, size, true, true, null, null, () -> {
				hexInput.setValue(String.format(Locale.ROOT, "#%06X", preset));
				colorUseDefault = false;
				focusedId = "left:footer:submit";
			});
		}
		int rows = (COLOR_PRESETS.length + cols - 1) / cols;
		y += rows * (size + gap) + 4F;

		// Default option row.
		float rowH = AreaGuiTheme.CONTROL_HEIGHT;
		String defId = "color:default";
		float defHover = hover(defId, cx, y, cw, rowH, true);
		float defSelected = toggle("color:default", colorUseDefault);
		int idleDefBg = GuiDraw.mix(AreaGuiTheme.CONTROL, AreaGuiTheme.CONTROL_HOVER, defHover);
		int activeDefBg = GuiDraw.mix(
				GuiDraw.mix(AreaGuiTheme.CONTROL, AreaGuiTheme.ACCENT, 0.22F),
				GuiDraw.mix(AreaGuiTheme.CONTROL_HOVER, AreaGuiTheme.ACCENT, 0.3F),
				defHover);
		int defBg = GuiDraw.mix(idleDefBg, activeDefBg, defSelected);
		box(cx, y, cw, rowH, AreaGuiTheme.CONTROL_RADIUS, defBg);
		icon(
				defSelected > 0.5F ? UiIcon.CHECK : UiIcon.PALETTE,
				cx + 9F,
				y + (rowH - 12F) / 2F,
				GuiDraw.mix(AreaGuiTheme.TEXT_SECONDARY, AreaGuiTheme.ACCENT, defSelected));
		text(tr("loquat.gui.color.default"), cx + 27F, y + (rowH - 9F) / 2F, AreaGuiTheme.TEXT);
		if (isFocused(defId)) {
			focusRing(cx - 1F, y - 1F, cw + 2F, rowH + 2F);
		}
		addHot(defId, cx, y, cw, rowH, true, true, null, null, () -> {
			colorUseDefault = true;
			focusedId = "left:footer:submit";
		});
		y += rowH + 8F;

		text(tr("loquat.gui.color.hex"), cx, y, AreaGuiTheme.TEXT_MUTED);
		y += 11F;
		drawTextInput("color:hex", cx, y, cw, hexInput, tr("loquat.gui.color.hexPlaceholder"), null, colorEnter);
		y += AreaGuiTheme.CONTROL_HEIGHT + 4F;

		String validation = null;
		if (!colorUseDefault && !hexInput.value().trim().isEmpty()) {
			if (parseHexColor(hexInput.value()) == null) {
				validation = tr("loquat.gui.color.invalid");
			}
		}
		if (!colorUseDefault) {
			if (hexInput.value().isEmpty()) {
				textTrunc(tr("loquat.gui.color.hint"), cx, y, cw, AreaGuiTheme.TEXT_MUTED);
				y += 12F;
			} else if (validation != null) {
				textTrunc(validation, cx, y, cw, AreaGuiTheme.DANGER);
				y += 12F;
			} else {
				y += 2F;
			}
		} else {
			y += 2F;
		}

		formSubmitLabel = "loquat.gui.button.apply";
		if (validation != null) {
			formError = validation;
		} else if (targets.isEmpty()) {
			formError = tr("loquat.gui.reason.noSelection");
		} else if (!colorUseDefault && hexInput.value().trim().isEmpty()) {
			formStatus = tr("loquat.gui.color.hint");
			formStatusDanger = false;
		} else {
			formSubmitAction = this::submitColor;
		}
		formSubmitEnabled = formError == null && !busy && formSubmitAction != null;
		finishFormFooter();
		return y;
	}

	private String currentColorSummary() {
		List<UUID> targets = resolveScope();
		Integer common = null;
		boolean first = true;
		boolean mixed = false;
		for (UUID uuid : targets) {
			AreaGuiState.AreaEntry entry = findEntry(uuid);
			if (entry == null) {
				continue;
			}
			int color = entry.outlineColor();
			if (first) {
				common = color;
				first = false;
			} else if (!Objects.equals(common, color)) {
				mixed = true;
			}
		}
		if (mixed) {
			return tr("loquat.gui.color.mixed");
		}
		if (common == null || common < 0) {
			return tr("loquat.gui.color.default");
		}
		return String.format(Locale.ROOT, "#%06X", common & 0xFFFFFF);
	}

	@Nullable
	private Integer currentColorSwatch(List<UUID> targets) {
		Integer common = null;
		boolean first = true;
		for (UUID uuid : targets) {
			AreaGuiState.AreaEntry entry = findEntry(uuid);
			if (entry == null) {
				continue;
			}
			int color = entry.outlineColor();
			if (first) {
				common = color;
				first = false;
			} else if (!Objects.equals(common, color)) {
				return null;
			}
		}
		if (common == null || common < 0) {
			return AreaOutlineColors.selected(null) & 0xFFFFFF;
		}
		return common & 0xFFFFFF;
	}

	private static float luminance(int rgb) {
		float r = ((rgb >> 16) & 0xFF) / 255F;
		float g = ((rgb >> 8) & 0xFF) / 255F;
		float b = (rgb & 0xFF) / 255F;
		return 0.2126F * r + 0.7152F * g + 0.0722F * b;
	}

	private float renderTagsForm(float cx, float cw, float y) {
		beginFormFooter();
		boolean busy = AreaGuiStore.showsBusy();
		List<UUID> targets = resolveScope();
		Map<String, Integer> counts = new LinkedHashMap<>();
		for (UUID uuid : targets) {
			AreaGuiState.AreaEntry entry = findEntry(uuid);
			if (entry == null) {
				continue;
			}
			for (String tag : entry.tags()) {
				counts.merge(tag, 1, Integer::sum);
			}
		}
		boolean valid = tagValidation() == null;
		Runnable tagEnter = valid && !busy && !targets.isEmpty() ? this::submitAddTag : null;

		text(tr("loquat.gui.tags.existing"), cx, y, AreaGuiTheme.TEXT_MUTED);
		y += 12F;
		if (counts.isEmpty()) {
			text(tr("loquat.gui.tags.none"), cx, y, AreaGuiTheme.TEXT_MUTED);
			y += 17F;
		} else {
			float chipH = AreaGuiTheme.SMALL_CONTROL_HEIGHT;
			float chipGap = 4F;
			float chipX = cx;
			float chipY = y;
			for (Map.Entry<String, Integer> e : counts.entrySet()) {
				String tag = e.getKey();
				int count = e.getValue();
				String countText = count > 1 ? "×" + count : "";
				String shownTag = GuiDraw.truncate(font, tag, Math.max(30, Math.round(cw - 40F - font.width(countText))));
				float textW = font.width(shownTag);
				float extra = countText.isEmpty() ? 0F : font.width(countText) + 4F;
				float chipW = Math.min(cw, 6F + textW + extra + 16F + 6F);
				if (chipX > cx && chipX + chipW > cx + cw) {
					chipX = cx;
					chipY += chipH + chipGap;
				}
				String selId = "tags:chip:" + tag;
				String rmId = "tags:rm:" + tag;
				float hover = hover(rmId, chipX, chipY, chipW, chipH, !busy);
				box(chipX, chipY, chipW, chipH, 6F, GuiDraw.mix(AreaGuiTheme.CARD, AreaGuiTheme.CARD_HOVER, hover));
				text(shownTag, chipX + 6F, chipY + (chipH - 9F) / 2F, AreaGuiTheme.TEXT);
				if (!countText.isEmpty()) {
					text(countText, chipX + 6F + textW + 4F, chipY + (chipH - 9F) / 2F, AreaGuiTheme.TEXT_MUTED);
				}
				icon(UiIcon.CLOSE, chipX + chipW - 16F, chipY + (chipH - 12F) / 2F, hover > 0.2F ? AreaGuiTheme.DANGER : AreaGuiTheme.TEXT_MUTED);
				addHot(selId, chipX, chipY, chipW, chipH, true, false, null, List.of(tc("loquat.gui.tags.selectHint")), () -> {
					tagInput.setValue(tag);
					activeInput = tagInput;
					focusedId = "tags:input";
				});
				List<Component> rmTip = busy ? List.of(tc("loquat.gui.reason.pending")) : List.of(tc("loquat.gui.tags.removeTooltip", tag));
				addHot(rmId, chipX + chipW - 18F, chipY, 18F, chipH, !busy, true, null, rmTip, busy ? null : () -> removeTag(tag));
				chipX += chipW + chipGap;
			}
			y = chipY + chipH + 10F;
		}

		drawTextInput("tags:input", cx, y, cw, tagInput, tr("loquat.gui.tags.placeholder"), null, tagEnter);
		y += AreaGuiTheme.CONTROL_HEIGHT + 4F;
		String validation = tagValidation();
		String inline = null;
		int inlineColor = AreaGuiTheme.TEXT_MUTED;
		if (!tagInput.value().isEmpty() && validation != null) {
			inline = validation;
			inlineColor = AreaGuiTheme.DANGER;
		} else if (tagInput.value().isEmpty()) {
			inline = tr("loquat.gui.tags.hint");
		}
		if (inline != null) {
			textTrunc(inline, cx, y, cw, inlineColor);
		}
		y += 13F;

		float gap = 8F;
		float bw = (cw - gap) / 2F;
		boolean addEnabled = validation == null && !busy && !targets.isEmpty();
		String reason = validation != null ? validation : tr("loquat.gui.reason.pending");
		drawButton(
				"tags:add",
				cx,
				y,
				bw,
				AreaGuiTheme.CONTROL_HEIGHT,
				tr("loquat.gui.button.add"),
				UiIcon.PLUS,
				null,
				STYLE_PRIMARY,
				addEnabled,
				false,
				addEnabled ? null : List.of(Component.literal(reason)),
				this::submitAddTag);
		boolean removeEnabled = validation == null && !busy && !targets.isEmpty();
		drawButton(
				"tags:remove",
				cx + bw + gap,
				y,
				bw,
				AreaGuiTheme.CONTROL_HEIGHT,
				tr("loquat.gui.button.remove"),
				UiIcon.MINUS,
				null,
				STYLE_SECONDARY,
				removeEnabled,
				false,
				removeEnabled ? null : List.of(Component.literal(reason)),
				this::submitRemoveTag);
		y += AreaGuiTheme.CONTROL_HEIGHT + 4F;

		// The footer's single primary button mirrors Add so Enter/Apply stay consistent.
		formSubmitLabel = "loquat.gui.button.addTag";
		if (validation != null && !tagInput.value().trim().isEmpty()) {
			formError = validation;
		} else if (targets.isEmpty()) {
			formError = tr("loquat.gui.reason.noSelection");
		} else if (validation == null) {
			formSubmitAction = this::submitAddTag;
		}
		formSubmitEnabled = formError == null && validation == null && !busy && formSubmitAction != null;
		finishFormFooter();
		return y;
	}

	private float renderPlaceForm(float cx, float cw, float y) {
		beginFormFooter();
		boolean busy = AreaGuiStore.showsBusy();
		if (state == null) {
			return y;
		}
		if (selectedProgram != null && !state.programs().contains(selectedProgram)) {
			selectedProgram = null;
		}
		textTrunc(tr("loquat.gui.place.select"), cx, y, cw, AreaGuiTheme.TEXT_MUTED);
		y += 14F;
		if (state.programs().isEmpty()) {
			y = drawWrapped(tr("loquat.gui.place.empty"), cx, y, cw, AreaGuiTheme.TEXT_SECONDARY) + 6F;
			formError = tr("loquat.gui.reason.noPrograms");
		} else {
			for (int i = 0; i < state.programs().size(); i++) {
				Identifier program = state.programs().get(i);
				y = drawSelectRow("place:row:" + i, program.toString(), selectedProgram != null && selectedProgram.equals(program), cx, y, cw, true, () -> selectedProgram = program);
				y += 4F;
			}
			if (selectedProgram == null) {
				formStatus = tr("loquat.gui.reason.selectProgram");
				formStatusDanger = false;
			}
		}
		y += 4F;
		formSubmitLabel = "loquat.gui.button.next";
		if (formError == null) {
			formSubmitAction = () -> {
				if (selectedProgram != null) {
					openConfirmFromForm(OpKind.PLACE);
				}
			};
		}
		formSubmitEnabled = formError == null && !busy && selectedProgram != null;
		finishFormFooter();
		return y;
	}

	private float drawSelectRow(String id, String label, boolean selected, float cx, float y, float cw, boolean enabled, Runnable onSelect) {
		float h = 26F;
		float hover = hover(id, cx, y, cw, h, enabled);
		float selectedAmount = toggle("select:" + id, selected);
		int idleBg = GuiDraw.mix(AreaGuiTheme.CARD, AreaGuiTheme.CARD_HOVER, hover);
		int selectedBg = GuiDraw.mix(
				GuiDraw.mix(AreaGuiTheme.CONTROL, AreaGuiTheme.ACCENT, 0.2F),
				GuiDraw.mix(AreaGuiTheme.CONTROL_HOVER, AreaGuiTheme.ACCENT, 0.3F),
				hover);
		int bg = GuiDraw.mix(idleBg, selectedBg, selectedAmount);
		box(cx, y, cw, h, AreaGuiTheme.CARD_RADIUS, bg);
		if (selectedAmount > 0.01F) {
			icon(UiIcon.CHECK, cx + 6F, y + (h - 12F) / 2F, GuiDraw.withAlpha(AreaGuiTheme.ACCENT, selectedAmount));
		}
		textTrunc(
				label,
				cx + 22F,
				y + (h - 9F) / 2F,
				cw - 28F,
				GuiDraw.mix(AreaGuiTheme.TEXT_SECONDARY, AreaGuiTheme.TEXT, selectedAmount));
		if (isFocused(id) && enabled) {
			focusRing(cx - 1F, y - 1F, cw + 2F, h + 2F);
		}
		addHot(id, cx, y, cw, h, enabled, true, null, null, enabled ? () -> {
			onSelect.run();
			focusedId = "left:footer:submit";
		} : null);
		return y + h;
	}

	private float renderRestrictionsForm(float cx, float cw, float y) {
		beginFormFooter();
		boolean busy = AreaGuiStore.showsBusy();
		AreaGuiState.AreaEntry entry = singleTargetEntry();
		String target = restrictInput.value().trim();
		if (entry != null && !Objects.equals(lastRestrictionTarget, target)) {
			lastRestrictionTarget = target;
			if ("*".equals(target)) {
				restrictionFlags = entry.globalRestrictions();
			} else {
				restrictionFlags = entry.playerRestrictions().getOrDefault(target, 0);
			}
			restrictionFlags &= 0xF;
		}
		boolean valid = entry != null && !target.isEmpty();
		Runnable restrictionEnter = valid && !busy ? this::submitRestrictions : null;

		if (entry == null) {
			y = drawWrapped(tr("loquat.gui.reason.singleOnly"), cx, y, cw, AreaGuiTheme.WARNING) + 6F;
		}

		text(tr("loquat.gui.restrictions.target"), cx, y, AreaGuiTheme.TEXT_MUTED);
		y += 11F;
		drawTextInput("restriction:target", cx, y, cw, restrictInput, tr("loquat.gui.restrictions.targetPlaceholder"), null, restrictionEnter);
		y += AreaGuiTheme.CONTROL_HEIGHT + 4F;
		if (target.isEmpty()) {
			textTrunc(tr("loquat.gui.restrictions.targetRequired"), cx, y, cw, AreaGuiTheme.DANGER);
			y += 12F;
		}
		// Clickable target chips: "*" plus online players.
		List<String> chipNames = new ArrayList<>();
		chipNames.add("*");
		if (state != null) {
			for (String name : state.onlinePlayers()) {
				if (!chipNames.contains(name)) {
					chipNames.add(name);
				}
			}
		}
		float chipH = AreaGuiTheme.SMALL_CONTROL_HEIGHT;
		float chipGap = 4F;
		float chipX = cx;
		float chipY = y;
		for (int i = 0; i < chipNames.size(); i++) {
			String name = chipNames.get(i);
			String shown = "*".equals(name) ? tr("loquat.gui.restrictions.globalTarget") : name;
			float chipW = Math.min(cw, font.width(shown) + 16F);
			if (chipX > cx && chipX + chipW > cx + cw) {
				chipX = cx;
				chipY += chipH + chipGap;
			}
			String chipId = "restriction:chip:" + i;
			boolean selected = name.equals(target);
			float hover = hover(chipId, chipX, chipY, chipW, chipH, true);
			int bg = selected ? GuiDraw.mix(GuiDraw.mix(AreaGuiTheme.CONTROL, AreaGuiTheme.ACCENT, 0.25F), AreaGuiTheme.ACCENT_SOFT_HOVER, hover)
					: GuiDraw.mix(AreaGuiTheme.CARD, AreaGuiTheme.CARD_HOVER, hover);
			box(chipX, chipY, chipW, chipH, 6F, bg);
			text(shown, chipX + 8F, chipY + (chipH - 9F) / 2F, selected ? AreaGuiTheme.TEXT : AreaGuiTheme.TEXT_SECONDARY);
			if (isFocused(chipId)) {
				focusRing(chipX - 1F, chipY - 1F, chipW + 2F, chipH + 2F);
			}
			addHot(chipId, chipX, chipY, chipW, chipH, true, true, null, null, () -> {
				restrictInput.setValue(name);
				activeInput = restrictInput;
				focusedId = "restriction:target";
			});
			chipX += chipW + chipGap;
		}
		y = chipY + chipH + 10F;

		text(tr("loquat.gui.restrictions.behaviors"), cx, y, AreaGuiTheme.TEXT_MUTED);
		y += 12F;
		RestrictInstance.RestrictBehavior[] behaviors = RestrictInstance.RestrictBehavior.VALUES;
		for (int i = 0; i < behaviors.length; i++) {
			RestrictInstance.RestrictBehavior behavior = behaviors[i];
			int bit = 1 << behavior.ordinal();
			boolean on = (restrictionFlags & bit) != 0;
			boolean enabled = entry != null && !busy;
			String rowId = "restriction:flag:" + i;
			String offId = rowId + ":off";
			String onId = rowId + ":on";
			float rowH = AreaGuiTheme.SMALL_CONTROL_HEIGHT;
			float cellW = 20F;
			float cellH = 16F;
			float cellGap = 2F;
			float groupPad = 2F;
			float groupW = groupPad * 2F + cellW * 2F + cellGap;
			float groupH = cellH + 2F;
			float groupX = cx + cw - 8F - groupW;
			float groupY = y + (rowH - groupH) / 2F;
			float cellY = groupY + 1F;
			float offX = groupX + groupPad;
			float onX = offX + cellW + cellGap;
			float hoverOff = hover(offId, offX, cellY, cellW, cellH, enabled);
			float hoverOn = hover(onId, onX, cellY, cellW, cellH, enabled);
			float hover = Math.max(hoverOff, hoverOn);
			float onAmount = toggle("switch:" + rowId, on);
			int bg = enabled
					? GuiDraw.mix(
							GuiDraw.mix(AreaGuiTheme.CARD, AreaGuiTheme.CARD_HOVER, hover * 0.7F),
							AreaGuiTheme.DANGER,
							onAmount * 0.14F)
					: AreaGuiTheme.CARD_DISABLED;
			box(cx, y, cw, rowH, AreaGuiTheme.CARD_RADIUS, bg);
			text(
					Component.translatable("loquat.restrict.behavior." + behavior.name).getString(),
					cx + 9F,
					y + (rowH - 9F) / 2F,
					enabled ? AreaGuiTheme.TEXT : AreaGuiTheme.TEXT_DISABLED);
			box(groupX, groupY, groupW, groupH, 5F, AreaGuiTheme.PANEL_INSET);
			float offSelected = 1F - onAmount;
			int offBg = enabled
					? GuiDraw.mix(
							GuiDraw.mix(AreaGuiTheme.PANEL_INSET, AreaGuiTheme.CONTROL_HOVER, hoverOff),
							GuiDraw.mix(
									GuiDraw.mix(AreaGuiTheme.CONTROL, AreaGuiTheme.SUCCESS, 0.24F),
									GuiDraw.mix(AreaGuiTheme.CONTROL_HOVER, AreaGuiTheme.SUCCESS, 0.32F),
									hoverOff),
							offSelected)
					: GuiDraw.mix(AreaGuiTheme.CONTROL_DISABLED, AreaGuiTheme.SUCCESS, 0.12F * offSelected);
			box(offX, cellY, cellW, cellH, 4F, offBg);
			icon(
					UiIcon.CHECK,
					offX + (cellW - UiIcon.SIZE) / 2F,
					cellY + (cellH - UiIcon.SIZE) / 2F,
					enabled ? GuiDraw.mix(AreaGuiTheme.TEXT_MUTED, AreaGuiTheme.SUCCESS, offSelected) : AreaGuiTheme.TEXT_DISABLED);
			int onBg = enabled
					? GuiDraw.mix(
							GuiDraw.mix(AreaGuiTheme.PANEL_INSET, AreaGuiTheme.CONTROL_HOVER, hoverOn),
							GuiDraw.mix(
									GuiDraw.mix(AreaGuiTheme.CONTROL, AreaGuiTheme.DANGER, 0.24F),
									GuiDraw.mix(AreaGuiTheme.CONTROL_HOVER, AreaGuiTheme.DANGER, 0.32F),
									hoverOn),
							onAmount)
					: GuiDraw.mix(AreaGuiTheme.CONTROL_DISABLED, AreaGuiTheme.DANGER, 0.12F * onAmount);
			box(onX, cellY, cellW, cellH, 4F, onBg);
			icon(
					UiIcon.CLOSE,
					onX + (cellW - UiIcon.SIZE) / 2F,
					cellY + (cellH - UiIcon.SIZE) / 2F,
					enabled ? GuiDraw.mix(AreaGuiTheme.TEXT_MUTED, AreaGuiTheme.DANGER, onAmount) : AreaGuiTheme.TEXT_DISABLED);
			if (isFocused(offId) && enabled) {
				focusRing(offX - 1F, cellY - 1F, cellW + 2F, cellH + 2F);
			}
			if (isFocused(onId) && enabled) {
				focusRing(onX - 1F, cellY - 1F, cellW + 2F, cellH + 2F);
			}
			addHot(
					offId,
					offX,
					cellY,
					cellW,
					cellH,
					enabled,
					true,
					null,
					List.of(tc("loquat.gui.restrictions.allowed")),
					enabled ? () -> restrictionFlags &= ~bit : null);
			addHot(
					onId,
					onX,
					cellY,
					cellW,
					cellH,
					enabled,
					true,
					null,
					List.of(tc("loquat.gui.restrictions.restricted")),
					enabled ? () -> restrictionFlags |= bit : null);
			y += rowH + 4F;
		}
		y += 2F;
		boolean isGlobal = "*".equals(target);
		String caption = tr(isGlobal ? "loquat.gui.restrictions.caption.global" : "loquat.gui.restrictions.caption.player");
		y = drawWrapped(caption, cx, y, cw, AreaGuiTheme.TEXT_MUTED) + 8F;

		boolean canClear = entry != null && !busy;
		drawButton(
				"restriction:clear",
				cx,
				y,
				cw,
				AreaGuiTheme.CONTROL_HEIGHT,
				tr("loquat.gui.action.clearRestrictions"),
				UiIcon.ERASE,
				null,
				STYLE_DANGER,
				canClear,
				false,
				canClear ? List.of(tc("loquat.gui.action.clearRestrictions.desc")) : null,
				() -> openConfirmFromForm(OpKind.CLEAR_RESTRICTIONS));
		y += AreaGuiTheme.CONTROL_HEIGHT + 2F;

		formSubmitLabel = "loquat.gui.button.apply";
		if (entry == null) {
			formError = tr("loquat.gui.reason.singleOnly");
		} else if (target.isEmpty()) {
			formError = tr("loquat.gui.restrictions.targetRequired");
		} else {
			formSubmitAction = this::submitRestrictions;
		}
		formSubmitEnabled = formError == null && !busy && formSubmitAction != null;
		finishFormFooter();
		return y;
	}

	private float renderEventsSpawnForm(AreaGuiState.AreaEntry entry, float cx, float cw, float y) {
		boolean busy = AreaGuiStore.showsBusy();
		if (state == null) {
			return y;
		}
		if (selectedSpawner != null && !state.spawners().contains(selectedSpawner)) {
			selectedSpawner = null;
		}
		if (selectedDifficulty != null && !state.difficulties().contains(selectedDifficulty)) {
			selectedDifficulty = null;
		}

		text(tr("loquat.gui.spawn.spawner"), cx, y, AreaGuiTheme.TEXT_MUTED);
		y += 12F;
		if (!state.spawnAvailable()) {
			y = drawCallout(tr("loquat.gui.reason.spawnUnavailable"), cx, y, cw, false) + 8F;
		}
		if (!state.spawnAvailable() || state.spawners().isEmpty()) {
			text(tr("loquat.gui.spawn.emptySpawners"), cx, y, AreaGuiTheme.TEXT_MUTED);
			y += 16F;
		} else {
			for (int i = 0; i < state.spawners().size(); i++) {
				Identifier spawner = state.spawners().get(i);
				y = drawSelectRow(
						"spawn:spawner:" + i,
						spawner.toString(),
						selectedSpawner != null && selectedSpawner.equals(spawner),
						cx,
						y,
						cw,
						!busy,
						() -> selectedSpawner = spawner);
				y += 4F;
			}
		}
		y += 2F;
		text(tr("loquat.gui.spawn.difficulty"), cx, y, AreaGuiTheme.TEXT_MUTED);
		y += 12F;
		boolean canSelect = !busy && state.spawnAvailable();
		y = drawSelectRow(
				"spawn:difficulty:default",
				tr("loquat.gui.spawn.defaultDifficulty"),
				selectedDifficulty == null,
				cx,
				y,
				cw,
				canSelect,
				() -> selectedDifficulty = null);
		y += 4F;
		for (int i = 0; i < state.difficulties().size(); i++) {
			Identifier difficulty = state.difficulties().get(i);
			y = drawSelectRow(
					"spawn:difficulty:" + i,
					difficulty.toString(),
					selectedDifficulty != null && selectedDifficulty.equals(difficulty),
					cx,
					y,
					cw,
					canSelect,
					() -> selectedDifficulty = difficulty);
			y += 4F;
		}
		y += 6F;
		String reason = null;
		if (!state.spawnAvailable()) {
			reason = tr("loquat.gui.reason.spawnUnavailable");
		} else if (selectedSpawner == null) {
			reason = tr("loquat.gui.reason.selectSpawner");
		}
		if (reason != null) {
			textTrunc(reason, cx + 2F, y, cw - 4F, AreaGuiTheme.TEXT_MUTED);
			y += 14F;
		}
		boolean canNext = !busy && reason == null;
		List<Component> tip = null;
		if (busy) {
			tip = List.of(tc("loquat.gui.reason.pending"));
		} else if (reason != null) {
			tip = List.of(Component.literal(reason));
		}
		drawButton(
				"events:spawn:next",
				cx,
				y + 2F,
				cw,
				AreaGuiTheme.CONTROL_HEIGHT,
				tr("loquat.gui.button.next"),
				null,
				null,
				STYLE_PRIMARY,
				canNext,
				false,
				tip,
				canNext ? this::showSpawnConfirmModal : null);
		return y + 2F + AreaGuiTheme.CONTROL_HEIGHT + 6F;
	}

	private void showSpawnConfirmModal() {
		if (modalMessageKey != null || AreaGuiStore.isBusy() || state == null || commandsArea == null) {
			return;
		}
		if (!state.spawnAvailable() || selectedSpawner == null) {
			return;
		}
		activeInput = null;
		focusedId = "commands:modal:cancel";
		String difficulty = selectedDifficulty == null ? tr("loquat.gui.spawn.defaultDifficulty") :
				selectedDifficulty.toString();
		modalMessageKey = "loquat.gui.events.spawnConfirm";
		modalMessageArgs = new Object[]{selectedSpawner.toString(), difficulty};
		modalDanger = false;
		modalConfirmLabelKey = "loquat.gui.button.confirm";
		modalConfirmAction = () -> {
			if (commandsArea == null || selectedSpawner == null) {
				return;
			}
			submit(new AreaGuiAction.Spawn(commandsArea, selectedSpawner, selectedDifficulty));
		};
		modalCancelAction = null;
	}

	// ---- Confirm body ----------------------------------------------------------------------------

	private float renderConfirmBody(float cx, float cw, float y) {
		OpKind op = confirmKind;
		if (op == null || state == null) {
			return y;
		}
		boolean busy = AreaGuiStore.showsBusy();
		List<UUID> targets = resolveScope();
		boolean danger = confirmDanger(op);
		int accent = danger ? AreaGuiTheme.DANGER : AreaGuiTheme.ACCENT;
		icon(op.icon, cx, y + 1F, danger ? AreaGuiTheme.DANGER : AreaGuiTheme.TEXT_SECONDARY);
		textTrunc(tr(op.titleKey), cx + 18F, y, cw - 18F, AreaGuiTheme.TEXT);
		y += 16F;
		y = drawWrapped(tr(op.descKey), cx, y, cw, AreaGuiTheme.TEXT_SECONDARY) + 8F;

		// Warning / notice callout.
		y = drawCallout(tr(confirmWarningKey(op)), cx, y, cw, danger) + 10F;

		// Scope summary: count plus short ids.
		String scopeLine = targets.size() == 1 ? tr("loquat.gui.scope.single") : tr("loquat.gui.scope.multiple", targets.size());
		text(scopeLine, cx, y, AreaGuiTheme.TEXT_SECONDARY);
		y += 12F;
		StringBuilder ids = new StringBuilder();
		for (UUID uuid : targets) {
			AreaGuiState.AreaEntry entry = findEntry(uuid);
			if (entry == null) {
				continue;
			}
			if (ids.length() > 0) {
				ids.append(", ");
			}
			ids.append('#').append(entry.shortId());
		}
		if (ids.length() == 0) {
			ids.append(tr("loquat.gui.none"));
		}
		y = drawWrapped(ids.toString(), cx, y, cw, AreaGuiTheme.TEXT) + 8F;

		String validation = null;
		if (op == OpKind.PLACE) {
			if (selectedProgram == null) {
				validation = tr("loquat.gui.reason.selectProgram");
			} else {
				y = drawWrapped(tr("loquat.gui.form.program", selectedProgram.toString()), cx, y, cw, AreaGuiTheme.TEXT) + 6F;
			}
		}
		if (validation == null && targets.isEmpty()) {
			validation = tr("loquat.gui.reason.noSelection");
		}
		if (validation == null && buildConfirmAction() == null) {
			validation = tr("loquat.gui.reason.noSelection");
		}
		if (validation != null) {
			y = drawWrapped(validation, cx, y, cw, AreaGuiTheme.WARNING) + 4F;
		}

		formError = validation;
		formSubmitAction = this::submitConfirm;
		formSubmitEnabled = validation == null && !busy;
		formSubmitLabel = "loquat.gui.button.confirm";
		formStatus = validation;
		formStatusDanger = validation != null;
		if (busy) {
			formStatus = tr("loquat.gui.pending");
			formStatusDanger = false;
		}
		return y;
	}

	private static String confirmWarningKey(OpKind op) {
		return switch (op) {
			case DELETE -> "loquat.gui.confirm.delete.warning";
			case EMPTY -> "loquat.gui.confirm.empty.warning";
			case CLEAR_RESTRICTIONS -> "loquat.gui.confirm.clearRestrictions.warning";
			case PLACE -> "loquat.gui.confirm.place.warning";
			default -> "loquat.gui.confirm.generic.warning";
		};
	}

	private float drawCallout(String message, float x, float y, float w, boolean danger) {
		List<FormattedCharSequence> lines = wrapLines(message, Math.max(30F, w - 34F));
		float textH = lines.size() * 10F - 1F;
		float boxH = textH + 14F;
		int bg = danger ? AreaGuiTheme.DANGER_SOFT : GuiDraw.mix(AreaGuiTheme.PANEL_INSET, AreaGuiTheme.INFO, 0.12F);
		box(x, y, w, boxH, AreaGuiTheme.CARD_RADIUS, bg);
		icon(danger ? UiIcon.WARNING : UiIcon.INFO, x + 8F, y + 8F, danger ? AreaGuiTheme.DANGER : AreaGuiTheme.INFO);
		float ty = y + 8F;
		int color = danger ? AreaGuiTheme.TEXT : AreaGuiTheme.TEXT_SECONDARY;
		for (FormattedCharSequence line : lines) {
			g.text(font, line, Math.round(x + 24F), Math.round(ty), a(color), false);
			ty += 10F;
		}
		return y + boxH;
	}

	private void renderFormFooter(float cx, float cw, float contentBottom, LeftMode mode, boolean closing) {
		boolean busy = AreaGuiStore.showsBusy();
		float footerY = contentBottom - AreaGuiTheme.CONTROL_HEIGHT;
		float msgY = footerY - 12F;
		String status = formStatus;
		boolean statusDanger = formStatusDanger;
		if (formError != null) {
			status = formError;
			statusDanger = true;
		}
		if (busy) {
			status = tr("loquat.gui.pending");
			statusDanger = false;
		}
		if (!closing && status != null) {
			textTrunc(status, cx, msgY, cw, statusDanger ? AreaGuiTheme.DANGER : AreaGuiTheme.TEXT_SECONDARY);
		}
		float gap = 8F;
		float bw = (cw - gap) / 2F;
		List<Component> cancelTip = busy ? List.of(tc("loquat.gui.reason.pending")) : null;
		drawButton(
				"left:footer:cancel",
				cx,
				footerY,
				bw,
				AreaGuiTheme.CONTROL_HEIGHT,
				tr("loquat.gui.button.cancel"),
				null,
				null,
				STYLE_SECONDARY,
				!busy && !closing,
				false,
				cancelTip,
				this::goBack);
		boolean danger = mode == LeftMode.CONFIRM && confirmKind != null && confirmDanger(confirmKind);
		String submitLabel = busy ? tr("loquat.gui.pending") : tr(formSubmitLabel);
		String reason = formError != null ? formError : (busy ? tr("loquat.gui.reason.pending") : (status != null ? status : null));
		boolean enabled = formSubmitEnabled && !busy && formSubmitAction != null && !closing;
		drawButton(
				"left:footer:submit",
				cx + bw + gap,
				footerY,
				bw,
				AreaGuiTheme.CONTROL_HEIGHT,
				submitLabel,
				null,
				null,
				danger ? STYLE_DANGER : STYLE_PRIMARY,
				enabled,
				busy,
				reason != null ? List.of(Component.literal(reason)) : null,
				formSubmitAction);

		if (!closing && activeInput == null && focusedId == null && formSubmitEnabled && !busy && formSubmitAction != null) {
			defaultEnterAction = formSubmitAction;
		}
	}

	private void renderDetailsFooter(float cx, float cw, float contentBottom, boolean closing) {
		AreaGuiState.AreaEntry entry = findEntry(focusedArea);
		if (entry == null) {
			return;
		}
		boolean busy = AreaGuiStore.showsBusy();
		boolean selected = entry.selected();
		float footerY = contentBottom - AreaGuiTheme.CONTROL_HEIGHT;
		List<Component> pendingTip = List.of(tc("loquat.gui.reason.pending"));
		drawButton(
				"details:unselect",
				cx,
				footerY,
				cw,
				AreaGuiTheme.CONTROL_HEIGHT,
				tr(selected ? "loquat.gui.button.removeFromSelection" : "loquat.gui.button.addToSelection"),
				selected ? UiIcon.MINUS : UiIcon.PLUS,
				null,
				STYLE_SECONDARY,
				!busy && !closing,
				false,
				busy ? pendingTip : null,
				selected ? () -> unselect(entry.uuid()) : () -> select(entry.uuid()));
	}

	// ---- Utilities -------------------------------------------------------------------------------

	private static String fmt(double value) {
		double rounded = Math.rint(value);
		if (Math.abs(value - rounded) < 1e-6) {
			return String.valueOf((long) rounded);
		}
		String s = String.format(Locale.ROOT, "%.2f", value);
		while (s.endsWith("0")) {
			s = s.substring(0, s.length() - 1);
		}
		if (s.endsWith(".")) {
			s = s.substring(0, s.length() - 1);
		}
		return s;
	}

	private static String joinBehaviorNames(int flags) {
		int masked = flags & 0xF;
		if (masked == 0) {
			return tr("loquat.gui.none");
		}
		StringBuilder sb = new StringBuilder();
		for (RestrictInstance.RestrictBehavior behavior : RestrictInstance.RestrictBehavior.VALUES) {
			if ((masked & (1 << behavior.ordinal())) == 0) {
				continue;
			}
			if (sb.length() > 0) {
				sb.append(", ");
			}
			sb.append(Component.translatable("loquat.restrict.behavior." + behavior.name).getString());
		}
		return sb.toString();
	}

	private static Component tc(String key, Object... args) {
		return Component.translatable(key, args);
	}

	private static String tr(String key, Object... args) {
		return tc(key, args).getString();
	}
}
