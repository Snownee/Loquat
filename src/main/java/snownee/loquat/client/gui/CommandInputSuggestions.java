package snownee.loquat.client.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.SharedSuggestionProvider;

/**
 * Drives command completion for the command editor's active input. It uses the same client command
 * dispatcher and suggestion provider as vanilla chat, so argument suggestions, server-backed
 * suggestion providers and tooltips behave the same way. Candidates are rendered by the screen as a
 * popup; this class only owns the input binding, suggestion requests, selection and hit geometry.
 */
final class CommandInputSuggestions {
	static final int MAX_ROWS = 8;

	private final Minecraft minecraft = Minecraft.getInstance();
	@Nullable
	private TextInput input;
	@Nullable
	private CompletableFuture<Suggestions> pending;
	private String currentText = "";
	private int currentCursor = -1;
	private String suggestionText = "";
	private List<Suggestion> suggestions = List.of();
	private int selected = -1;
	private int offset;
	private boolean dismissed;
	private boolean tabCycles;
	private boolean layoutValid;
	private float popupX;
	private float popupY;
	private float popupW;
	private float popupH;
	private float popupPadding;
	private float popupRowHeight;
	private int popupRows;

	/**
	 * Synchronizes with the active command input. Passing a different input (or {@code null} when no
	 * command input is focused) resets the pending request and hides the candidate list.
	 */
	void update(@Nullable TextInput input, boolean enabled) {
		if (input == null || !enabled) {
			reset();
			return;
		}
		if (this.input != input) {
			reset();
			this.input = input;
		}
		String text = input.value();
		int cursor = input.isSelectAll() ? text.length() : input.cursor();
		if (!text.equals(currentText) || cursor != currentCursor) {
			currentText = text;
			currentCursor = cursor;
			request(text, cursor);
		}
		poll();
	}

	void reset() {
		input = null;
		pending = null;
		currentText = "";
		currentCursor = -1;
		suggestionText = "";
		suggestions = List.of();
		selected = -1;
		offset = 0;
		dismissed = false;
		tabCycles = false;
		invalidateLayout();
	}

	private void request(String text, int cursor) {
		pending = null;
		suggestionText = "";
		suggestions = List.of();
		selected = -1;
		offset = 0;
		dismissed = false;
		tabCycles = false;
		invalidateLayout();
		LocalPlayer player = minecraft.player;
		if (player == null) {
			return;
		}
		ClientPacketListener connection = player.connection;
		CommandDispatcher<SharedSuggestionProvider> dispatcher = connection.getCommands();
		ClientSuggestionProvider source = connection.getSuggestionsProvider();
		StringReader reader = new StringReader(text);
		if (reader.canRead() && reader.peek() == '/') {
			reader.skip();
		}
		ParseResults<SharedSuggestionProvider> parse = dispatcher.parse(reader, source);
		pending = dispatcher.getCompletionSuggestions(parse, cursor);
	}

	private void poll() {
		if (pending == null || !pending.isDone()) {
			return;
		}
		CompletableFuture<Suggestions> future = pending;
		pending = null;
		if (future.isCancelled() || future.isCompletedExceptionally()) {
			return;
		}
		apply(future.join());
	}

	private void apply(Suggestions result) {
		List<Suggestion> list = result.getList();
		suggestionText = currentText;
		if (list.isEmpty()) {
			suggestions = List.of();
			return;
		}
		String before = currentText.substring(0, Math.min(currentCursor, currentText.length()));
		int lastSpace = before.lastIndexOf(' ');
		String token = before.substring(lastSpace + 1).toLowerCase(Locale.ROOT);
		if (lastSpace < 0 && token.startsWith("/")) {
			token = token.substring(1);
		}
		List<Suggestion> matching = new ArrayList<>(list.size());
		List<Suggestion> rest = new ArrayList<>();
		for (Suggestion suggestion : list) {
			if (suggestion.getText().toLowerCase(Locale.ROOT).startsWith(token)) {
				matching.add(suggestion);
			} else {
				rest.add(suggestion);
			}
		}
		matching.addAll(rest);
		suggestions = List.copyOf(matching);
		selected = -1;
		offset = 0;
		dismissed = false;
		tabCycles = false;
		invalidateLayout();
	}

	boolean isOpen() {
		return input != null && !dismissed && !suggestions.isEmpty() &&
				input.value().equals(suggestionText);
	}

	boolean keyPressed(int keyCode, int scanCode, int modifiers) {
		if (!isOpen()) {
			// While an asynchronous (server-backed) request is in flight, consume Tab so it does not
			// fall through to the editor's commit/focus shortcut and save a half-typed command.
			return pending != null && keyCode == GLFW.GLFW_KEY_TAB;
		}
		if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
			dismiss();
			return true;
		}
		if (keyCode == GLFW.GLFW_KEY_UP) {
			moveSelection(-1);
			return true;
		}
		if (keyCode == GLFW.GLFW_KEY_DOWN) {
			moveSelection(1);
			return true;
		}
		if (keyCode == GLFW.GLFW_KEY_TAB) {
			if (tabCycles) {
				moveSelection((modifiers & GLFW.GLFW_MOD_SHIFT) != 0 ? -1 : 1);
			} else if (selected < 0) {
				selected = 0;
			}
			applySelected();
			return true;
		}
		if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && selected >= 0) {
			applySelected();
			return true;
		}
		return false;
	}

	private void dismiss() {
		dismissed = true;
		selected = -1;
		offset = 0;
		tabCycles = false;
		invalidateLayout();
	}

	private void moveSelection(int delta) {
		int size = suggestions.size();
		if (size == 0) {
			return;
		}
		if (selected < 0) {
			selected = delta > 0 ? 0 : size - 1;
		} else {
			selected = Math.floorMod(selected + delta, size);
		}
		tabCycles = false;
		ensureSelectedVisible();
	}

	private void applySelected() {
		if (input == null || selected < 0 || selected >= suggestions.size()) {
			return;
		}
		if (!input.value().equals(suggestionText)) {
			return;
		}
		Suggestion suggestion = suggestions.get(selected);
		input.setValue(suggestion.apply(input.value()));
		input.setCursor(suggestion.getRange().getStart() + suggestion.getText().length());
		tabCycles = true;
	}

	private void ensureSelectedVisible() {
		if (selected < 0) {
			return;
		}
		int rows = popupRows > 0 ? popupRows : MAX_ROWS;
		int maxOffset = Math.max(0, suggestions.size() - rows);
		if (selected < offset) {
			offset = selected;
		} else if (selected >= offset + rows) {
			offset = selected - rows + 1;
		}
		offset = Math.max(0, Math.min(maxOffset, offset));
	}

	List<Suggestion> suggestions() {
		return suggestions;
	}

	int selectedIndex() {
		return selected;
	}

	int offset() {
		return offset;
	}

	void setLayout(float x, float y, float w, float h, float padding, float rowHeight, int rows) {
		popupX = x;
		popupY = y;
		popupW = w;
		popupH = h;
		popupPadding = padding;
		popupRowHeight = rowHeight;
		popupRows = rows;
		layoutValid = rows > 0;
		int maxOffset = Math.max(0, suggestions.size() - rows);
		offset = Math.max(0, Math.min(maxOffset, offset));
		if (selected >= 0) {
			if (selected < offset) {
				offset = selected;
			} else if (selected >= offset + rows) {
				offset = selected - rows + 1;
			}
		}
		offset = Math.max(0, Math.min(maxOffset, offset));
	}

	void invalidateLayout() {
		layoutValid = false;
		popupRows = 0;
	}

	boolean contains(double x, double y) {
		return layoutValid && isOpen() && x >= popupX && x < popupX + popupW &&
				y >= popupY && y < popupY + popupH;
	}

	boolean mouseClicked(double x, double y) {
		if (!contains(x, y)) {
			return false;
		}
		int row = (int) Math.floor((y - popupY - popupPadding) / popupRowHeight);
		if (row >= 0 && row < popupRows) {
			int index = offset + row;
			if (index >= 0 && index < suggestions.size()) {
				selected = index;
				applySelected();
			}
		}
		return true;
	}

	boolean mouseScrolled(double x, double y, double scrollY) {
		if (!contains(x, y)) {
			return false;
		}
		if (scrollY != 0.0D) {
			int maxOffset = Math.max(0, suggestions.size() - popupRows);
			int delta = scrollY > 0.0D ? -1 : 1;
			offset = Math.max(0, Math.min(maxOffset, offset + delta));
		}
		return true;
	}
}
