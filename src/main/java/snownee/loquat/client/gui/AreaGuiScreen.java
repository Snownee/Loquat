package snownee.loquat.client.gui;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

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
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Util;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import snownee.loquat.client.AreaOutlineColors;
import snownee.loquat.client.LoquatClient;
import snownee.loquat.client.LoquatClientConfig;
import snownee.loquat.core.RestrictInstance;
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
		CONFIRM
	}

	private enum Group {
		APPEARANCE("loquat.gui.group.appearance"),
		CONTENT("loquat.gui.group.content"),
		MANAGE("loquat.gui.group.manage"),
		ACCESS("loquat.gui.group.access"),
		SPAWN("loquat.gui.group.spawn");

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
		DELETE("loquat.gui.action.delete", "loquat.gui.action.delete.desc", UiIcon.TRASH, Group.MANAGE),
		CLEAR_EVENTS("loquat.gui.action.clearEvents", "loquat.gui.action.clearEvents.desc", UiIcon.SPARKLES, Group.MANAGE),
		CLEAR_RESTRICTIONS(
				"loquat.gui.action.clearRestrictions",
				"loquat.gui.action.clearRestrictions.desc",
				UiIcon.SHIELD,
				Group.MANAGE),
		RESTRICTIONS("loquat.gui.action.restrictions", "loquat.gui.action.restrictions.desc", UiIcon.SHIELD, Group.ACCESS),
		SPAWN("loquat.gui.action.spawn", "loquat.gui.action.spawn.desc", UiIcon.CUBE, Group.SPAWN);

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
	private static final int[] COLOR_PRESETS = {0xFFFFFF, 0x55FF7A, 0x4FE8F0, 0x5AA8FF, 0xB98CFF, 0xFFA84F, 0xFF6B6B};
	private static final long ALT_LEFT = 342L;
	private static final long ALT_RIGHT = 346L;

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
	private final Map<String, Float> hoverAmounts = new HashMap<>();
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
		if (closed) {
			return;
		}
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;
		if (player == null) {
			closeGui();
			return;
		}
		if (!player.level().dimension().equals(dimensionKey)) {
			closeGui();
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
				snapshotIds.add(entry.uuid());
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
		if (closed) {
			return;
		}
		onClose();
	}

	private void cleanup() {
		if (closed) {
			return;
		}
		closed = true;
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
		AreaGuiPreview.clear();
		lastPreviewState = null;
		lastPreviewFocus = null;
		AreaGuiStore.screenClosed(this);
	}

	// ---- Callbacks from the store ----------------------------------------------------------------

	void onSnapshot(AreaGuiState newState) {
		if (closed) {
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
			case FORM, CONFIRM -> {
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
		if (closed) {
			return;
		}
		state = newState;
		Component message = Component.translatable(result.messageKey(), result.args().toArray());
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

	private List<UUID> resolveScope() {
		if (state == null) {
			return List.of();
		}
		if (scopeAll) {
			List<UUID> all = new ArrayList<>(state.areas().size());
			for (AreaGuiState.AreaEntry entry : state.areas()) {
				all.add(entry.uuid());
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
			closeLeft();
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
		if (leftMode == LeftMode.FORM && (formKind == OpKind.RESTRICTIONS || formKind == OpKind.SPAWN) && targets.size() != 1) {
			closeLeft();
		} else if (leftMode == LeftMode.CONFIRM && confirmKind == OpKind.SPAWN && targets.size() != 1) {
			closeLeft();
		}
	}

	private void onCardClicked(UUID uuid) {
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
		transitionLeft(LeftMode.NONE);
		focusedArea = null;
		activeInput = null;
		errorBanner = null;
		focusedId = null;
		enterAction = null;
		syncPreview();
	}

	private void goBack() {
		if (leftMode == LeftMode.NONE) {
			return;
		}
		activeInput = null;
		errorBanner = null;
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
			case FORM -> 2;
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
			case SPAWN -> {
				if (selectedSpawner != null && (state == null || !state.spawners().contains(selectedSpawner))) {
					selectedSpawner = null;
				}
				if (selectedDifficulty != null && (state == null || !state.difficulties().contains(selectedDifficulty))) {
					selectedDifficulty = null;
				}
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
			case COLOR, TAGS, PLACE, RESTRICTIONS, SPAWN -> openForm(op);
			case EMPTY, DELETE, CLEAR_EVENTS -> openConfirmFromPalette(op);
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
			case COLOR, TAGS, PLACE, RESTRICTIONS, SPAWN -> openForm(op);
			case EMPTY, DELETE, CLEAR_EVENTS -> openConfirmFromPalette(op);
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

	private void submit(AreaGuiAction action) {
		if (AreaGuiStore.sendAction(action)) {
			errorBanner = null;
		}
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
			case CLEAR_EVENTS -> new AreaGuiAction.ClearEvents(targets);
			case CLEAR_RESTRICTIONS -> new AreaGuiAction.ClearRestrictions(targets);
			case PLACE -> selectedProgram == null ? null : new AreaGuiAction.Place(targets, selectedProgram);
			case SPAWN -> {
				if (targets.size() != 1 || !state.spawnAvailable() || selectedSpawner == null) {
					yield null;
				}
				yield new AreaGuiAction.Spawn(targets.get(0), selectedSpawner, selectedDifficulty);
			}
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
		if (AreaGuiStore.pendingAction() != null) {
			return;
		}
		submit(new AreaGuiAction.Unselect(List.of(uuid)));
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
		int key = event.key();
		if (key == ALT_LEFT || key == ALT_RIGHT) {
			closeGui();
			return true;
		}
		if (AreaGuiCamera.isCapturing() || AreaGuiCamera.isPanning()) {
			if (event.isEscape()) {
				AreaGuiCamera.cancelDrags();
			}
			return true;
		}
		if (event.isEscape()) {
			if (leftMode != LeftMode.NONE) {
				closeLeft();
			} else {
				closeGui();
			}
			return true;
		}
		if (key == 258) { // Tab / Shift+Tab focus cycling
			cycleFocus(event.hasShiftDown());
			return true;
		}
		boolean ctrl = event.hasControlDown();
		if (key == 75 && ctrl) { // Ctrl+K: operations for all selected areas
			if (state != null && AreaGuiStore.pendingAction() == null) {
				playClick();
				openPaletteAll();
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
		if (closed || activeInput == null) {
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
		if (AreaGuiCamera.isCapturing() || AreaGuiCamera.isPanning()) {
			return true;
		}
		lastMouseX = event.x();
		lastMouseY = event.y();
		keyboardFocusVisible = false;
		int button = event.button();
		if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && !isOverUi(event.x(), event.y())) {
			endSelectionDrag();
			activeInput = null;
			focusedId = null;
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
		if (closed || !AreaGuiCamera.isCapturing()) {
			return;
		}
		var mouse = minecraft.mouseHandler;
		AreaGuiCamera.look(mouse.getXVelocity(), mouse.getYVelocity());
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (closed) {
			return false;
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
		if (event.button() == GLFW.GLFW_MOUSE_BUTTON_RIGHT && selecting) {
			endSelectionDrag();
			return true;
		}
		if (AreaGuiCamera.isCapturing()) {
			if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
				AreaGuiCamera.endCapture();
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
		if (AreaGuiCamera.isCapturing()) {
			AreaGuiCamera.zoom(scrollY);
			return true;
		}
		lastMouseX = x;
		lastMouseY = y;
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
		if ((leftMode != LeftMode.NONE || leftProgress > 0.002F) && leftW > 0) {
			float leftEdge = leftX - (1F - leftProgress) * AreaGuiTheme.PANEL_SLIDE;
			if (px >= leftEdge && px < leftEdge + leftW && py >= leftY && py < leftY + leftH) {
				return true;
			}
		}
		if (rightW > 0) {
			float rightEdge = rightX + (1F - introProgress) * AreaGuiTheme.PANEL_SLIDE;
			if (px >= rightEdge && px < rightEdge + rightW && py >= rightY && py < rightY + rightH) {
				return true;
			}
		}
		return false;
	}

	@Nullable
	public Vec3 hoverRayDirection(Camera camera) {
		if (closed || AreaGuiCamera.isCapturing()) {
			return null;
		}
		Minecraft minecraft = Minecraft.getInstance();
		var window = minecraft.getWindow();
		double mouseX = minecraft.mouseHandler.getScaledXPos(window);
		double mouseY = minecraft.mouseHandler.getScaledYPos(window);
		if (isOverUi(mouseX, mouseY)) {
			return null;
		}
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
		mx = captured ? -1 : mouseX;
		my = captured ? -1 : mouseY;
		long realNow = Util.getMillis();
		if (lastFrameAt == 0L) {
			lastFrameAt = realNow - 16L;
		}
		float realDt = Math.min(0.1F, Math.max(0.001F, (realNow - lastFrameAt) / 1000F));
		lastFrameAt = realNow;
		dt = realDt / LoquatClientConfig.animationSlowdownFactor();
		animClock += dt * 1000.0;
		now = Math.round(animClock);
		updateLeftProgress(now);
		updateLeftPage(now);
		updateIntroProgress(now);
		updateScrollOffsets();
		layout();
		hits.clear();
		focusables.clear();
		enterAction = null;
		defaultEnterAction = null;
		hoveredCard = null;
		layerAlpha = 1F;
		suppressHits = false;
		clipX0 = 0F;
		clipY0 = 0F;
		clipX1 = width;
		clipY1 = height;
		if (state != null) {
			syncTransientRefs();
		}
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
		if (!AreaGuiCamera.isCapturing()) {
			lastMouseX = mouseX;
			lastMouseY = mouseY;
		}
		renderFrameSetup(graphics, mouseX, mouseY);
		renderRightPanel();
		if (leftMode != LeftMode.NONE || leftProgress > 0.002F) {
			renderLeftPanel();
		}
		layerAlpha = 1F;
		suppressHits = false;
		toasts.render(graphics, font, width, mx, my, now, dt);
		renderCameraHint();
		syncPreview();
		drawTooltip();
	}

	private void renderCameraHint() {
		if (g == null || AreaGuiCamera.isCapturing() || AreaGuiCamera.isPanning()) {
			return;
		}
		float leftEdge = (leftMode != LeftMode.NONE || leftProgress > 0.002F)
				? leftX - (1F - leftProgress) * AreaGuiTheme.PANEL_SLIDE + leftW
				: 0F;
		float rightEdge = rightW > 0 ? rightX + (1F - introProgress) * AreaGuiTheme.PANEL_SLIDE : width;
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
		GuiDraw.fillRounded(g, x, y, Math.round(pillW), Math.round(pillH), 5F, AreaGuiTheme.PANEL_INSET);
		g.text(font, text, Math.round(centerX - textWidth / 2F), Math.round(y + 3F), AreaGuiTheme.TEXT_MUTED);
	}

	private void drawTooltip() {
		if (g == null) {
			return;
		}
		for (int i = hits.size() - 1; i >= 0; i--) {
			Hot hot = hits.get(i);
			if (hot.tooltip != null && hot.contains(mx, my)) {
				g.setComponentTooltipForNextFrame(font, hot.tooltip, mx, my);
				return;
			}
		}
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
				bg = GuiDraw.mix(AreaGuiTheme.CONTROL_DISABLED, AreaGuiTheme.DANGER, 0.10F);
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
			bg = GuiDraw.mix(
					GuiDraw.mix(AreaGuiTheme.CONTROL, AreaGuiTheme.DANGER, 0.24F),
					GuiDraw.mix(AreaGuiTheme.CONTROL_HOVER, AreaGuiTheme.DANGER, 0.38F),
					hover);
			fg = GuiDraw.mix(AreaGuiTheme.TEXT, AreaGuiTheme.DANGER, 0.28F);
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
		int pad = AreaGuiTheme.RIGHT_PANEL_PADDING;
		float cw = rightW - pad * 2F;
		float intro = introProgress;
		float rx = rightX + (1F - intro) * AreaGuiTheme.PANEL_SLIDE;
		float cx = rx + pad;
		layerAlpha = intro;
		boolean compact = cw < 220F;
		float btn = AreaGuiTheme.SMALL_CONTROL_HEIGHT;
		boolean busy = AreaGuiStore.showsBusy();
		boolean showSearch = state != null && state.areas().size() > 8;
		String query = showSearch ? searchInput.value().trim().toLowerCase(Locale.ROOT) : "";
		List<AreaGuiState.AreaEntry> filtered = null;
		if (state != null) {
			filtered = new ArrayList<>();
			for (AreaGuiState.AreaEntry entry : state.areas()) {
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
		GuiDraw.panel(g, rx, rightY, rightW, rightH, AreaGuiTheme.PANEL, AreaGuiTheme.PANEL_RADIUS, intro);
		float ctop = rightY + pad;
		float cbottom = rightY + rightH - pad;
		float headerY = ctop;

		// Header controls (registered before the cards so the cards never shadow them).
		float closeX = cx + cw - btn;
		drawIconButton("right:close", closeX, headerY, UiIcon.CLOSE, List.of(tc("loquat.gui.button.close")), true, false, false, this::closeGui);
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
			pillText = String.valueOf(state.areas().size());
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
				String emptyKey = state.areas().isEmpty() ? "loquat.gui.msg.noAreas" : "loquat.gui.empty.search";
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
		textCentered(tr("loquat.gui.legend"), cx + cw / 2F, footerTop + 36F, AreaGuiTheme.TEXT_MUTED);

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
		float hover = hover(cardId, x, y, w, h, true);
		boolean over = mx >= x && mx < x + w && my >= y && my < y + h && mx >= clipX0 && mx < clipX1 && my >= clipY0 && my < clipY1;
		if (over) {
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
		if (entry.tags().isEmpty()) {
			tagsText = tr("loquat.gui.card.noTags");
		} else {
			List<String> tags = entry.tags();
			String summary;
			if (tags.size() > 3) {
				summary = String.join(", ", tags.subList(0, 2)) + " +" + (tags.size() - 2);
			} else {
				summary = String.join(", ", tags);
			}
			tagsText = tr("loquat.command.list.more.tags", summary);
		}
		textTrunc("#" + entry.shortId(), textX, drawY + 9F, rightLimit - textX - 2F, AreaGuiTheme.TEXT);
		textTrunc(tagsText, textX, drawY + 24F, rightLimit - textX - 2F, entry.tags().isEmpty() ? AreaGuiTheme.TEXT_MUTED : AreaGuiTheme.TEXT_SECONDARY);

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

	// ---- Left panel ------------------------------------------------------------------------------

	private void renderLeftPanel() {
		if (leftW <= 0 || leftH <= 0) {
			return;
		}
		float slide = (1F - leftProgress) * AreaGuiTheme.PANEL_SLIDE;
		float lx = leftX - slide;
		float ly = leftY;
		float lw = leftW;
		float lh = leftH;
		float progress = leftProgress;
		float page = leftPageProgress;
		float pageShift = (1F - page) * AreaGuiTheme.PANEL_SLIDE * 0.75F * leftPageDir;
		GuiDraw.panel(g, lx, ly, Math.round(lw), Math.round(lh), AreaGuiTheme.PANEL, AreaGuiTheme.PANEL_RADIUS, progress);
		layerAlpha = progress;
		boolean closing = leftMode == LeftMode.NONE;
		suppressHits = closing;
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
			default -> "";
		};
		drawIconButton(
				"left:back",
				cx,
				headerY,
				UiIcon.ARROW_LEFT,
				List.of(tc("loquat.gui.button.back")),
				!closing,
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
				!closing,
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
		if (errorBanner != null && !closing) {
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

		// Scrollable body (forms/confirms reserve a fixed footer under it).
		boolean fixedFooter = (mode == LeftMode.FORM || mode == LeftMode.CONFIRM);
		float bodyBottom = fixedFooter ? contentBottom - AreaGuiTheme.CONTROL_HEIGHT - 24F : contentBottom;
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
				default -> {
				}
			}
			unclip(bodyClip);
			float contentHeight = Math.max(0F, y - contentStart);
			updateScroll(scrollState, contentHeight, viewportH);
			if (!Float.isNaN(pendingLeftScroll)) {
				scrollState.target = clamp(pendingLeftScroll, 0F, scrollState.max);
				scrollState.offset = scrollState.target;
				pendingLeftScroll = Float.NaN;
			}
			drawScrollbar(lx + lw - 7F, bodyTop, viewportH, scrollState, contentHeight, viewportH);
		} else {
			updateScroll(scrollState, 0F, 0F);
			scrollState.scrollable = false;
			if (scrollDrag == scrollState) {
				scrollDrag = null;
			}
			if (fixedFooter) {
				beginFormFooter();
				formSubmitEnabled = false;
				formSubmitAction = null;
			}
		}

		if (fixedFooter) {
			renderFormFooter(cx, cw, contentBottom, mode, closing);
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
			drawDetailsActionTile(actions.get(i), cx + col * (tileW + tileGap), y + row * (tileH + tileGap), tileW, tileH, busy);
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
		y += 20F;

		List<Component> pendingTip = List.of(tc("loquat.gui.reason.pending"));
		drawButton(
				"details:unselect",
				cx,
				y,
				cw,
				AreaGuiTheme.CONTROL_HEIGHT,
				tr("loquat.gui.button.removeFromSelection"),
				UiIcon.MINUS,
				null,
				STYLE_SECONDARY,
				!busy,
				false,
				busy ? pendingTip : null,
				() -> unselect(entry.uuid()));
		y += AreaGuiTheme.CONTROL_HEIGHT;
		return y + 4F;
	}

	private void drawDetailsActionTile(OpKind op, float x, float y, float w, float h, boolean busy) {
		String id = "details:action:" + op.name();
		String reason = paletteReason(op, 1, busy);
		boolean enabled = reason == null;
		float hover = hover(id, x, y, w, h, enabled);
		int bg = !enabled ? AreaGuiTheme.CARD_DISABLED : GuiDraw.mix(AreaGuiTheme.CARD, AreaGuiTheme.CARD_HOVER, hover);
		box(x, y, w, h, AreaGuiTheme.CARD_RADIUS, bg);
		int iconColor;
		if (!enabled) {
			iconColor = AreaGuiTheme.TEXT_DISABLED;
		} else if (op == OpKind.DELETE) {
			iconColor = AreaGuiTheme.DANGER;
		} else {
			iconColor = GuiDraw.mix(AreaGuiTheme.TEXT_SECONDARY, AreaGuiTheme.ACCENT, hover);
		}
		float badge = 20F;
		float badgeX = x + (w - badge) / 2F;
		float badgeY = y + 6F;
		int badgeBg = !enabled ? AreaGuiTheme.CONTROL_DISABLED : GuiDraw.mix(AreaGuiTheme.CONTROL, AreaGuiTheme.CONTROL_HOVER, hover);
		box(badgeX, badgeY, badge, badge, AreaGuiTheme.CARD_RADIUS, badgeBg);
		icon(op.icon, badgeX + (badge - 12F) / 2F, badgeY + (badge - 12F) / 2F, iconColor);
		String label = GuiDraw.truncate(font, tr(op.titleKey), Math.max(0, Math.round(w - 8F)));
		textCentered(label, x + w / 2F, y + 30F, enabled ? AreaGuiTheme.TEXT : AreaGuiTheme.TEXT_DISABLED);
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
			case SPAWN -> {
				if (count != 1) {
					yield tr("loquat.gui.reason.singleOnly");
				}
				yield state.spawnAvailable() ? null : tr("loquat.gui.reason.spawnUnavailable");
			}
			default -> null;
		};
	}

	private float drawPaletteRow(OpKind op, float cx, float cw, float y, int count, boolean busy) {
		float h = 42F;
		String rowId = "palette:" + op.name();
		String reason = paletteReason(op, count, busy);
		boolean enabled = reason == null;
		float hover = hover(rowId, cx, y, cw, h, enabled);
		int bg = !enabled ? AreaGuiTheme.CARD_DISABLED : GuiDraw.mix(AreaGuiTheme.CARD, AreaGuiTheme.CARD_HOVER, hover);
		box(cx, y, cw, h, AreaGuiTheme.CARD_RADIUS, bg);
		int iconColor;
		if (!enabled) {
			iconColor = AreaGuiTheme.TEXT_DISABLED;
		} else if (op == OpKind.DELETE) {
			iconColor = AreaGuiTheme.DANGER;
		} else {
			iconColor = GuiDraw.mix(AreaGuiTheme.TEXT_SECONDARY, AreaGuiTheme.ACCENT, hover);
		}
		float badge = 20F;
		float badgeX = cx + 9F;
		float badgeY = y + (h - badge) / 2F;
		int badgeBg = !enabled ? AreaGuiTheme.CONTROL_DISABLED : GuiDraw.mix(AreaGuiTheme.CONTROL, AreaGuiTheme.CONTROL_HOVER, hover);
		box(badgeX, badgeY, badge, badge, AreaGuiTheme.CARD_RADIUS, badgeBg);
		icon(op.icon, badgeX + (badge - 12F) / 2F, badgeY + (badge - 12F) / 2F, iconColor);
		float textX = cx + 36F;
		textTrunc(tr(op.titleKey), textX, y + 9F, cw - 44F, enabled ? AreaGuiTheme.TEXT : AreaGuiTheme.TEXT_DISABLED);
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

	private float renderFormBody(float cx, float cw, float y) {
		if (formKind == null) {
			return y;
		}
		return switch (formKind) {
			case COLOR -> renderColorForm(cx, cw, y);
			case TAGS -> renderTagsForm(cx, cw, y);
			case PLACE -> renderPlaceForm(cx, cw, y);
			case RESTRICTIONS -> renderRestrictionsForm(cx, cw, y);
			case SPAWN -> renderSpawnForm(cx, cw, y);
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

	private float renderSpawnForm(float cx, float cw, float y) {
		beginFormFooter();
		boolean busy = AreaGuiStore.showsBusy();
		if (state == null) {
			return y;
		}
		AreaGuiState.AreaEntry entry = singleTargetEntry();
		if (selectedSpawner != null && !state.spawners().contains(selectedSpawner)) {
			selectedSpawner = null;
		}
		if (selectedDifficulty != null && !state.difficulties().contains(selectedDifficulty)) {
			selectedDifficulty = null;
		}
		if (entry == null) {
			formError = tr("loquat.gui.reason.singleOnly");
		} else if (!state.spawnAvailable()) {
			formError = tr("loquat.gui.reason.spawnUnavailable");
		}

		text(tr("loquat.gui.spawn.spawner"), cx, y, AreaGuiTheme.TEXT_MUTED);
		y += 12F;
		if (state.spawners().isEmpty()) {
			text(tr("loquat.gui.spawn.emptySpawners"), cx, y, AreaGuiTheme.TEXT_MUTED);
			y += 16F;
		} else {
			for (int i = 0; i < state.spawners().size(); i++) {
				Identifier spawner = state.spawners().get(i);
				y = drawSelectRow("spawn:spawner:" + i, spawner.toString(), selectedSpawner != null && selectedSpawner.equals(spawner), cx, y, cw, true, () -> selectedSpawner = spawner);
				y += 4F;
			}
		}
		y += 2F;
		text(tr("loquat.gui.spawn.difficulty"), cx, y, AreaGuiTheme.TEXT_MUTED);
		y += 12F;
		y = drawSelectRow("spawn:difficulty:default", tr("loquat.gui.spawn.defaultDifficulty"), selectedDifficulty == null, cx, y, cw, true, () -> selectedDifficulty = null);
		y += 4F;
		for (int i = 0; i < state.difficulties().size(); i++) {
			Identifier difficulty = state.difficulties().get(i);
			y = drawSelectRow("spawn:difficulty:" + i, difficulty.toString(), selectedDifficulty != null && selectedDifficulty.equals(difficulty), cx, y, cw, true, () -> selectedDifficulty = difficulty);
			y += 4F;
		}
		y += 4F;

		formSubmitLabel = "loquat.gui.button.next";
		if (formError == null) {
			if (!state.spawnAvailable()) {
				formError = tr("loquat.gui.reason.spawnUnavailable");
			} else if (selectedSpawner == null) {
				formStatus = tr("loquat.gui.reason.selectSpawner");
				formStatusDanger = false;
			}
		}
		if (formError == null && selectedSpawner != null) {
			formSubmitAction = () -> openConfirmFromForm(OpKind.SPAWN);
		}
		formSubmitEnabled = formError == null && !busy && selectedSpawner != null;
		finishFormFooter();
		return y;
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
		} else if (op == OpKind.SPAWN) {
			if (targets.size() != 1) {
				validation = tr("loquat.gui.reason.singleOnly");
			} else if (!state.spawnAvailable()) {
				validation = tr("loquat.gui.reason.spawnUnavailable");
			} else if (selectedSpawner == null) {
				validation = tr("loquat.gui.reason.selectSpawner");
			} else {
				y = drawWrapped(tr("loquat.gui.form.spawner", selectedSpawner.toString()), cx, y, cw, AreaGuiTheme.TEXT) + 4F;
				String difficultyText = selectedDifficulty == null ? tr("loquat.gui.spawn.defaultDifficulty") : selectedDifficulty.toString();
				y = drawWrapped(tr("loquat.gui.form.difficulty", difficultyText), cx, y, cw, AreaGuiTheme.TEXT) + 6F;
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
			case CLEAR_EVENTS -> "loquat.gui.confirm.clearEvents.warning";
			case CLEAR_RESTRICTIONS -> "loquat.gui.confirm.clearRestrictions.warning";
			case PLACE -> "loquat.gui.confirm.place.warning";
			case SPAWN -> "loquat.gui.confirm.spawn.warning";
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
