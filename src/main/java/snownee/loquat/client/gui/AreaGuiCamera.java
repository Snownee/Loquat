package snownee.loquat.client.gui;

import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Client-only editor camera used while the area workbench is open. It is detached from the player:
 * left-drag rotates the view, middle-drag pans it, and WASD flies freely along the view axes.
 */
public final class AreaGuiCamera {
	private static final double MOVE_SPEED = 15.0D;
	private static final double TICK_SECONDS = 1.0D / 20.0D;
	private static final double PAN_DISTANCE = 16.0D;
	private static final float VANILLA_TURN_FACTOR = 0.15F;
	private static final double ZOOM_STEP = 1.15D;
	private static final double ZOOM_RATE = 12.0D;
	private static final float MIN_ZOOM = 0.5F;
	private static final float MAX_ZOOM = 4.0F;
	private static final float MIN_FOV = 15.0F;
	private static final float MAX_FOV = 120.0F;

	private static boolean active;
	private static boolean capturing;
	private static boolean panning;
	private static Vec3 pos = Vec3.ZERO;
	private static Vec3 prevPos = Vec3.ZERO;
	private static float yaw;
	private static float pitch;
	private static float zoom = 1.0F;
	private static float targetZoom = 1.0F;
	private static float baseFov = 70.0F;
	private static float currentFov = 70.0F;
	private static long lastZoomNanos;
	private static boolean frustumDirty;

	private AreaGuiCamera() {
	}

	public static void start(Minecraft minecraft) {
		Camera camera = minecraft.gameRenderer.getMainCamera();
		active = true;
		capturing = false;
		panning = false;
		pos = prevPos = camera.position();
		yaw = camera.yRot();
		pitch = Mth.clamp(camera.xRot(), -90.0F, 90.0F);
		zoom = targetZoom = 1.0F;
		baseFov = currentFov = 70.0F;
		lastZoomNanos = System.nanoTime();
	}

	public static void stop() {
		cancelDrags();
		active = false;
		if (zoom != 1.0F || targetZoom != 1.0F) {
			frustumDirty = true;
		}
		zoom = targetZoom = 1.0F;
		lastZoomNanos = 0L;
	}

	public static boolean isActive() {
		return active;
	}

	public static boolean isCapturing() {
		return capturing;
	}

	public static boolean isPanning() {
		return panning;
	}

	public static float yaw() {
		return yaw;
	}

	public static float pitch() {
		return pitch;
	}

	public static Vec3 renderPosition(float partialTick) {
		return new Vec3(
				Mth.lerp(partialTick, prevPos.x, pos.x),
				Mth.lerp(partialTick, prevPos.y, pos.y),
				Mth.lerp(partialTick, prevPos.z, pos.z));
	}

	public static void beginCapture() {
		if (capturing || panning) {
			return;
		}
		capturing = true;
	}

	public static void endCapture() {
		if (!capturing) {
			return;
		}
		capturing = false;
	}

	public static void beginPan() {
		if (capturing || panning) {
			return;
		}
		panning = true;
	}

	public static void endPan() {
		panning = false;
	}

	public static void cancelDrags() {
		if (capturing) {
			endCapture();
		}
		panning = false;
	}

	public static void look(double rawDx, double rawDy) {
		if (!capturing || rawDx == 0.0D && rawDy == 0.0D) {
			return;
		}
		Options options = Minecraft.getInstance().options;
		double s = options.sensitivity().get() * 0.6D + 0.2D;
		double scale = s * s * s * 8.0D * VANILLA_TURN_FACTOR;
		double dx = rawDx * scale * (options.invertMouseX().get() ? -1.0D : 1.0D);
		double dy = rawDy * scale * (options.invertMouseY().get() ? -1.0D : 1.0D);
		yaw = Mth.wrapDegrees(yaw + (float) dx);
		pitch = Mth.clamp(pitch + (float) dy, -90.0F, 90.0F);
	}

	public static void pan(double guiDx, double guiDy, float fov, int viewportHeight) {
		if (!panning || guiDx == 0.0D && guiDy == 0.0D) {
			return;
		}
		double fovRadians = Math.toRadians(fov > 0.0F ? fov : 70.0F);
		double worldPerPixel = 2.0D * PAN_DISTANCE * Math.tan(fovRadians / 2.0D) / Math.max(1, viewportHeight);
		Vec3 right = Vec3.directionFromRotation(0.0F, yaw + 90.0F);
		Vec3 up = Vec3.directionFromRotation(pitch - 90.0F, yaw);
		Vec3 delta = right.scale(-guiDx * worldPerPixel).add(up.scale(guiDy * worldPerPixel));
		pos = pos.add(delta);
		prevPos = prevPos.add(delta);
	}

	public static void zoom(double scrollY) {
		if (!active || scrollY == 0.0D) {
			return;
		}
		double next = targetZoom * Math.pow(ZOOM_STEP, scrollY);
		targetZoom = (float) Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, next));
	}

	public static float applyZoomFov(float baseFov) {
		long now = System.nanoTime();
		double dt = Math.min(0.1D, Math.max(0.0D, (now - lastZoomNanos) / 1.0E9D));
		lastZoomNanos = now;
		if (zoom != targetZoom) {
			float oldZoom = zoom;
			zoom = (float) (targetZoom + (zoom - targetZoom) * Math.exp(-ZOOM_RATE * dt));
			if (Math.abs(zoom - targetZoom) < 0.001F) {
				zoom = targetZoom;
			}
			if (zoom != oldZoom) {
				frustumDirty = true;
			}
		}
		AreaGuiCamera.baseFov = baseFov;
		currentFov = Mth.clamp(baseFov / zoom, MIN_FOV, MAX_FOV);
		return currentFov;
	}

	public static boolean consumeFrustumDirty() {
		if (!frustumDirty) {
			return false;
		}
		frustumDirty = false;
		return true;
	}

	public static void tick(Minecraft minecraft, boolean canWalk) {
		if (!active) {
			return;
		}
		if (!minecraft.isWindowActive()) {
			cancelDrags();
			return;
		}
		prevPos = pos;
		if (!canWalk) {
			return;
		}
		Window window = minecraft.getWindow();
		double forwardAmount = (keyDown(window, GLFW.GLFW_KEY_W) ? 1.0D : 0.0D)
				- (keyDown(window, GLFW.GLFW_KEY_S) ? 1.0D : 0.0D);
		double rightAmount = (keyDown(window, GLFW.GLFW_KEY_D) ? 1.0D : 0.0D)
				- (keyDown(window, GLFW.GLFW_KEY_A) ? 1.0D : 0.0D);
		if (forwardAmount == 0.0D && rightAmount == 0.0D) {
			return;
		}
		Vec3 forward = Vec3.directionFromRotation(pitch, yaw);
		Vec3 right = Vec3.directionFromRotation(0.0F, yaw + 90.0F);
		Vec3 move = forward.scale(forwardAmount).add(right.scale(rightAmount));
		double length = move.length();
		if (length > 1.0E-6D) {
			move = move.scale(1.0D / length);
		}
		// Scale movement with the displayed FOV so zooming keeps the same apparent movement speed.
		double fovScale = Math.tan(Math.toRadians(currentFov) / 2.0D)
				/ Math.tan(Math.toRadians(baseFov) / 2.0D);
		pos = pos.add(move.scale(MOVE_SPEED * TICK_SECONDS * fovScale));
	}

	private static boolean keyDown(Window window, int key) {
		return InputConstants.isKeyDown(window, key);
	}
}
