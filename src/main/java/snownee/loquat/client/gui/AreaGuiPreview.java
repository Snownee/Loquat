package snownee.loquat.client.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import net.minecraft.world.phys.AABB;
import snownee.loquat.client.AreaOutlineColors;
import snownee.loquat.gui.AreaGuiState;

/**
 * Bridges the workbench's selection snapshot to the world-space outline preview.
 * The preview is client-only and never changes the persistent outline mode.
 */
public final class AreaGuiPreview {
	/**
	 * Preview boxes are inflated slightly so they do not z-fight the persistent outlines.
	 */
	public static final double BOX_INFLATE = 0.025;
	private static final Snapshot EMPTY = new Snapshot(List.of(), null, false);
	private static volatile Snapshot current = EMPTY;

	private AreaGuiPreview() {
	}

	public static void set(AreaGuiState state, @Nullable UUID focused) {
		List<PreviewArea> areas = new ArrayList<>();
		for (AreaGuiState.AreaEntry entry : state.areas()) {
			if (!entry.selected() && !entry.uuid().equals(focused)) {
				continue;
			}
			Integer outlineColor = entry.outlineColor() < 0 ? null : entry.outlineColor();
			int selectedRgb = AreaOutlineColors.selected(outlineColor);
			List<AABB> boxes = entry.boxes().stream().map(box -> box.inflate(BOX_INFLATE)).toList();
			areas.add(new PreviewArea(entry.uuid(), selectedRgb, boxes));
		}
		current = new Snapshot(List.copyOf(areas), focused, true);
	}

	/**
	 * Marks the preview inactive. The renderer keeps the snapshot around and fades it out.
	 */
	public static void clear() {
		Snapshot snapshot = current;
		if (snapshot.active()) {
			current = new Snapshot(snapshot.areas(), snapshot.focused(), false);
		}
	}

	/**
	 * Drops the preview immediately, without fading. Used on logout, dimension change and debug resets.
	 */
	public static void reset() {
		current = EMPTY;
	}

	/**
	 * Drops the snapshot only if it is still the inactive one the renderer finished fading.
	 */
	public static void finishFade(Snapshot faded) {
		if (!faded.active() && current == faded) {
			current = EMPTY;
		}
	}

	public static Snapshot snapshot() {
		return current;
	}

	public record PreviewArea(UUID uuid, int selectedRgb, List<AABB> boxes) {
	}

	public record Snapshot(List<PreviewArea> areas, @Nullable UUID focused, boolean active) {
	}
}
