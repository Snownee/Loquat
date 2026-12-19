package snownee.loquat.client.gui;

import org.jetbrains.annotations.Nullable;

import snownee.loquat.client.LoquatKeyMappings;
import snownee.loquat.gui.AreaGuiResult;
import snownee.loquat.gui.AreaGuiState;

/**
 * Client-side entry point of the area workbench. Input listeners and network handlers only talk to this class.
 * The implementation lives in the workbench screen/store and must stay independent from where the GUI was opened.
 */
public final class AreaGuiController {
	private AreaGuiController() {
	}

	/**
	 * Handles the workbench key while no screen is open. Performs the tool/selection checks and opens the workbench.
	 */
	public static void onOpenWorkbenchPressed() {
		AreaGuiStore.onOpenWorkbenchPressed();
	}

	public static void tick() {
		while (LoquatKeyMappings.OPEN_WORKBENCH.consumeClick()) {
			onOpenWorkbenchPressed();
		}
		AreaGuiStore.tick();
	}

	public static void onState(long requestId, AreaGuiState state) {
		AreaGuiStore.onState(requestId, state);
	}

	public static void onResult(long requestId, AreaGuiResult result, AreaGuiState state) {
		AreaGuiStore.onResult(requestId, result, state);
	}

	public static void onDisconnect() {
		AreaGuiStore.onDisconnect();
	}

	@Nullable
	public static AreaGuiState currentState() {
		return AreaGuiStore.currentState();
	}
}
