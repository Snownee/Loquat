package snownee.loquat.client.gui;

import java.util.Set;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import snownee.kiwi.network.KPacketSender;
import snownee.loquat.core.select.SelectionManager;
import snownee.loquat.gui.AreaGuiAction;
import snownee.loquat.gui.AreaGuiResult;
import snownee.loquat.gui.AreaGuiState;
import snownee.loquat.network.CAreaGuiActionPacket;
import snownee.loquat.network.CAreaGuiRequestPacket;

/**
 * Request/response state shared by the workbench screen and the input/network entry points.
 * Nothing here is persistent; everything is rebuilt from server snapshots.
 */
final class AreaGuiStore {
	private static final long HINT_THROTTLE_MS = 1400L;
	private static final long STATE_RETRY_MS = 4000L;
	// Fast local/free actions often answer within a frame or two. Showing the pending state for that single
	// frame reads as a flicker, so the UI only switches to busy once the response is actually overdue.
	private static final long BUSY_FEEDBACK_DELAY_MS = 220L;

	private static long nextRequestId = 1L;
	private static long stateRequestId;
	private static long stateRequestSentAt;
	private static long actionRequestId;
	private static long actionSentAt;
	@Nullable
	private static AreaGuiState lastState;
	@Nullable
	private static AreaGuiAction pendingAction;
	@Nullable
	private static AreaGuiScreen pendingActionScreen;
	@Nullable
	private static AreaGuiScreen activeScreen;
	@Nullable
	private static Set<UUID> lastRequestedSelection;
	private static boolean stateInFlight;
	private static boolean pendingOpen;
	private static long lastHintAt;

	private AreaGuiStore() {
	}

	static void onAltPressed() {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.screen != null) {
			return;
		}
		LocalPlayer player = minecraft.player;
		if (player == null) {
			return;
		}
		if (!SelectionManager.isHoldingTool(player)) {
			return;
		}
		Set<UUID> selected = SelectionManager.of(player).getSelectedAreas();
		if (selected.isEmpty()) {
			long now = Util.getMillis();
			if (now - lastHintAt >= HINT_THROTTLE_MS) {
				lastHintAt = now;
				player.sendOverlayMessage(Component.translatable("loquat.gui.hint.selectFirst"));
			}
			return;
		}
		openScreen();
	}

	private static void openScreen() {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.player == null || minecraft.screen instanceof AreaGuiScreen || pendingOpen) {
			return;
		}
		// Request a fresh snapshot first; the screen is only opened once it arrives, so the panel never
		// renders a loading placeholder whose height then jumps when the real area count is known.
		lastState = null;
		lastRequestedSelection = null;
		stateInFlight = false;
		pendingOpen = requestState(true);
	}

	static void tick() {
		if (!pendingOpen) {
			return;
		}
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;
		if (player == null || minecraft.screen != null || !SelectionManager.isHoldingTool(player)) {
			pendingOpen = false;
			stateInFlight = false;
			return;
		}
		Set<UUID> selected = SelectionManager.of(player).getSelectedAreas();
		if (selected.isEmpty()) {
			pendingOpen = false;
			stateInFlight = false;
			return;
		}
		if (!stateInFlight
				|| !selected.equals(lastRequestedSelection)
				|| Util.getMillis() - stateRequestSentAt >= STATE_RETRY_MS) {
			requestState(true);
		}
	}

	static void onState(long requestId, AreaGuiState state) {
		if (!stateInFlight || requestId != stateRequestId || pendingAction != null) {
			return; // stale or unsolicited response
		}
		stateInFlight = false;
		lastState = state;
		AreaGuiScreen screen = activeScreen;
		if (pendingOpen && screen == null) {
			pendingOpen = false;
			Minecraft minecraft = Minecraft.getInstance();
			LocalPlayer player = minecraft.player;
			if (player == null || minecraft.screen != null || !SelectionManager.isHoldingTool(player)) {
				return;
			}
			if (state.areas().isEmpty()) {
				notifyOverlay(Component.translatable("loquat.gui.msg.noAreas"));
				return;
			}
			screen = new AreaGuiScreen();
			activeScreen = screen;
			minecraft.setScreen(screen);
			screen.onSnapshot(state);
			return;
		}
		if (screen == null || Minecraft.getInstance().screen != screen) {
			return;
		}
		if (state.areas().isEmpty()) {
			screen.closeFromStore();
			notifyOverlay(Component.translatable("loquat.gui.msg.noAreas"));
		} else {
			screen.onSnapshot(state);
		}
	}

	static void onResult(long requestId, AreaGuiResult result, AreaGuiState state) {
		if (pendingAction == null || requestId != actionRequestId) {
			return; // stale or duplicate result
		}
		AreaGuiAction finished = pendingAction;
		AreaGuiScreen origin = pendingActionScreen;
		pendingAction = null;
		pendingActionScreen = null;
		lastState = state;
		Component message = Component.translatable(result.messageKey(), result.args().toArray());
		AreaGuiScreen screen = activeScreen;
		if (screen == null || Minecraft.getInstance().screen != screen) {
			notifyOverlay(message);
			return;
		}
		if (screen != origin) {
			// The previous screen session was closed and a new one was opened while the action was in flight.
			// Its result belongs to the old session; refresh the new one instead of applying it to its forms.
			notifyOverlay(message);
			requestState(true);
			return;
		}
		if (state.areas().isEmpty()) {
			screen.closeFromStore();
			notifyOverlay(message);
			return;
		}
		screen.onActionResult(finished, result, state);
	}

	static void onDisconnect() {
		AreaGuiPreview.clear();
		AreaGuiScreen screen = activeScreen;
		activeScreen = null;
		lastState = null;
		pendingAction = null;
		pendingActionScreen = null;
		lastRequestedSelection = null;
		stateInFlight = false;
		pendingOpen = false;
		stateRequestId = 0L;
		actionRequestId = 0L;
		if (screen != null) {
			screen.closeFromDisconnect();
		}
	}

	@Nullable
	static AreaGuiState currentState() {
		return lastState;
	}

	/**
	 * Sends a snapshot request unless another one was sent very recently. When {@code force} is true the new request
	 * supersedes any in-flight request; older responses are ignored by {@link #onState}.
	 */
	static boolean requestState(boolean force) {
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;
		if (player == null) {
			return false;
		}
		long now = Util.getMillis();
		if (!force && stateInFlight) {
			return false;
		}
		stateRequestId = nextRequestId++;
		stateRequestSentAt = now;
		stateInFlight = true;
		lastRequestedSelection = Set.copyOf(SelectionManager.of(player).getSelectedAreas());
		KPacketSender.sendToServer(new CAreaGuiRequestPacket(stateRequestId));
		return true;
	}

	static boolean sendAction(AreaGuiAction action) {
		if (pendingAction != null) {
			return false;
		}
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.player == null) {
			return false;
		}
		// An action result carries a full snapshot. Any state refresh still in flight is older than that
		// result, so invalidate it rather than letting it overwrite the UI after the action completes.
		stateInFlight = false;
		stateRequestId = 0L;
		actionRequestId = nextRequestId++;
		actionSentAt = Util.getMillis();
		pendingAction = action;
		pendingActionScreen = activeScreen;
		KPacketSender.sendToServer(new CAreaGuiActionPacket(actionRequestId, action));
		return true;
	}

	@Nullable
	static AreaGuiAction pendingAction() {
		return pendingAction;
	}

	static boolean isBusy() {
		return pendingAction != null;
	}

	/**
	 * Whether the pending action has been outstanding long enough that the UI should visibly disable itself.
	 * Input is still locked by {@link #isBusy()}; this only delays the disabled styling and spinners.
	 */
	static boolean showsBusy() {
		return pendingAction != null && Util.getMillis() - actionSentAt >= BUSY_FEEDBACK_DELAY_MS;
	}

	@Nullable
	static Set<UUID> lastRequestedSelection() {
		return lastRequestedSelection;
	}

	@Nullable
	static AreaGuiScreen activeScreen() {
		return activeScreen;
	}

	static void screenClosed(AreaGuiScreen screen) {
		if (activeScreen == screen) {
			activeScreen = null;
		}
	}

	static long stateRequestSentAt() {
		return stateRequestSentAt;
	}

	static boolean stateInFlight() {
		return stateInFlight;
	}

	static void notifyOverlay(Component message) {
		LocalPlayer player = Minecraft.getInstance().player;
		if (player != null) {
			player.sendOverlayMessage(message);
		}
	}
}
