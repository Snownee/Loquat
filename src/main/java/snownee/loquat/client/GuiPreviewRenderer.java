package snownee.loquat.client;

import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

import com.google.common.collect.Maps;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.util.ARGB;
import net.minecraft.util.Util;
import net.minecraft.world.phys.AABB;
import snownee.loquat.client.gui.AreaGuiPreview;

/**
 * Client-only world-space rendering for the area workbench preview. Draws the snapshot stored in
 * {@link AreaGuiPreview} as gizmos: a soft outline for every selected area and a stronger, gently
 * pulsing outline with a translucent fill for the focused area.
 */
public final class GuiPreviewRenderer {
	private static final float FADE_IN_SECONDS = 0.12F;
	private static final float FADE_OUT_SECONDS = 0.18F;
	private static final float FOCUS_RATE = 16F;
	private static final float FOCUS_EPSILON = 0.001F;
	private static final float PULSE_SPEED = 4.6F;
	private static final float SOFT_STROKE_WIDTH = 2.0F;
	private static final float SOFT_ALPHA = 0.6F;
	private static final float GLOW_STROKE_WIDTH = 5.0F;
	private static final float GLOW_STROKE_PULSE = 1.5F;
	private static final float FOCUS_STROKE_WIDTH = 2.2F;
	private static final float FOCUS_STROKE_PULSE = 0.5F;
	private static final Map<UUID, Float> focusLevels = Maps.newHashMap();
	private static float alpha;
	private static float animationSeconds;
	private static long lastFrameTime = -1;

	private GuiPreviewRenderer() {
	}

	public static void render() {
		AreaGuiPreview.Snapshot snapshot = AreaGuiPreview.snapshot();
		if (snapshot.areas().isEmpty()) {
			resetFade();
			if (!snapshot.active()) {
				AreaGuiPreview.finishFade(snapshot);
			}
			return;
		}
		long now = Util.getMillis();
		float realDt = lastFrameTime < 0 ? 1F / 60F : Math.max(0F, Math.min(0.1F, (now - lastFrameTime) / 1000F));
		lastFrameTime = now;
		float dt = realDt / LoquatClientConfig.animationSlowdownFactor();
		animationSeconds += dt;
		boolean active = snapshot.active();
		if (active) {
			alpha = Math.min(1F, alpha + dt / FADE_IN_SECONDS);
		} else {
			alpha = Math.max(0F, alpha - dt / FADE_OUT_SECONDS);
		}
		if (alpha <= 0F) {
			resetFade();
			if (!active) {
				AreaGuiPreview.finishFade(snapshot);
			}
			return;
		}
		float pulse = 0.5F + 0.5F * (float) Math.sin(animationSeconds * PULSE_SPEED);
		UUID focused = snapshot.focused();
		for (AreaGuiPreview.PreviewArea area : snapshot.areas()) {
			UUID uuid = area.uuid();
			float target = uuid.equals(focused) ? 1F : 0F;
			float focus = focusLevels.getOrDefault(uuid, 0F);
			focus = approach(focus, target, FOCUS_RATE, dt);
			if (focus > FOCUS_EPSILON) {
				focusLevels.put(uuid, focus);
			} else {
				focus = 0F;
				focusLevels.remove(uuid);
			}
			renderArea(area, focus, pulse);
		}
		pruneFocusLevels(snapshot);
	}

	private static void renderArea(AreaGuiPreview.PreviewArea area, float focus, float pulse) {
		int rgb = area.selectedRgb();
		float softAlpha = alpha * SOFT_ALPHA * (1F - 0.45F * focus);
		if (softAlpha > 0.004F) {
			GizmoStyle softStyle = GizmoStyle.stroke(argb(softAlpha, rgb), SOFT_STROKE_WIDTH);
			for (AABB box : area.boxes()) {
				Gizmos.addGizmo(new DoubleSidedCuboidGizmo(box, softStyle));
			}
		}
		if (focus <= FOCUS_EPSILON) {
			return;
		}
		float strength = alpha * focus;
		float glowAlpha = strength * (0.16F + 0.08F * pulse);
		float strokeAlpha = strength * (0.9F + 0.08F * pulse);
		float fillAlpha = strength * (0.07F + 0.04F * pulse);
		GizmoStyle glowStyle = GizmoStyle.stroke(argb(glowAlpha, rgb), GLOW_STROKE_WIDTH + GLOW_STROKE_PULSE * pulse);
		GizmoStyle focusStyle = GizmoStyle.strokeAndFill(
				argb(strokeAlpha, rgb),
				FOCUS_STROKE_WIDTH + FOCUS_STROKE_PULSE * pulse,
				argb(fillAlpha, rgb));
		for (AABB box : area.boxes()) {
			Gizmos.addGizmo(new DoubleSidedCuboidGizmo(box, glowStyle));
			Gizmos.addGizmo(new DoubleSidedCuboidGizmo(box, focusStyle));
		}
	}

	private static void pruneFocusLevels(AreaGuiPreview.Snapshot snapshot) {
		if (focusLevels.isEmpty()) {
			return;
		}
		Iterator<UUID> iterator = focusLevels.keySet().iterator();
		while (iterator.hasNext()) {
			UUID uuid = iterator.next();
			boolean present = false;
			for (AreaGuiPreview.PreviewArea area : snapshot.areas()) {
				if (area.uuid().equals(uuid)) {
					present = true;
					break;
				}
			}
			if (!present) {
				iterator.remove();
			}
		}
	}

	private static void resetFade() {
		alpha = 0F;
		animationSeconds = 0F;
		lastFrameTime = -1;
		focusLevels.clear();
	}

	private static int argb(float alpha, int rgb) {
		int a = Math.round(Math.max(0F, Math.min(1F, alpha)) * 255F);
		return ARGB.color(a, (rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF);
	}

	private static float approach(float current, float target, float rate, float dt) {
		float next = current + (target - current) * (1F - (float) Math.exp(-rate * dt));
		return Math.abs(target - next) < FOCUS_EPSILON ? target : next;
	}
}
