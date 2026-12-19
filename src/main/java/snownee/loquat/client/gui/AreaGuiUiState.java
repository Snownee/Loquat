package snownee.loquat.client.gui;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.client.Minecraft;
import snownee.loquat.Loquat;

/**
 * Small client-local state kept between workbench sessions: which side panels were open, the focused area, list
 * scrolling, search text, the dismissed first-run tip and the pointer position at the previous close. Transient
 * dialogs (forms/confirmations) are intentionally not restored; closing while one is open restores its stable parent
 * view instead.
 */
final class AreaGuiUiState {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	enum RootMode {
		NONE,
		DETAILS,
		PALETTE
	}

	RootMode rootMode = RootMode.NONE;
	String focusedArea = "";
	String search = "";
	String paletteSearch = "";
	float rightScroll;
	float leftScroll;
	boolean tipDismissed;
	// Logical GUI coordinates of the pointer when the workbench was last closed. Negative means "not recorded yet".
	double mouseX = -1.0;
	double mouseY = -1.0;

	static AreaGuiUiState load() {
		Path path = path();
		if (!Files.isRegularFile(path)) {
			return new AreaGuiUiState();
		}
		try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
			AreaGuiUiState state = GSON.fromJson(reader, AreaGuiUiState.class);
			if (state == null) {
				return new AreaGuiUiState();
			}
			if (state.rootMode == null) {
				state.rootMode = RootMode.NONE;
			}
			if (state.focusedArea == null) {
				state.focusedArea = "";
			}
			if (state.search == null) {
				state.search = "";
			}
			if (state.paletteSearch == null) {
				state.paletteSearch = "";
			}
			return state;
		} catch (Exception e) {
			Loquat.LOGGER.warn("Failed to read workbench UI state from {}", path, e);
			return new AreaGuiUiState();
		}
	}

	void save() {
		Path path = path();
		try {
			Files.createDirectories(path.getParent());
			try (BufferedWriter writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
				GSON.toJson(this, writer);
			}
		} catch (IOException e) {
			Loquat.LOGGER.warn("Failed to save workbench UI state to {}", path, e);
		}
	}

	private static Path path() {
		return Minecraft.getInstance().gameDirectory.toPath().resolve("config").resolve("loquat-workbench.json");
	}
}
