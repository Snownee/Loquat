package snownee.loquat.client.render;

import org.joml.Vector3f;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

/**
 * Version-neutral view of the main render camera. On 1.21.1 the camera exposes its direction vectors through
 * {@code getLookVector/getLeftVector/getUpVector}, and the effective FOV lives in {@code GameRenderer#getFov}; the
 * latest main-camera FOV is recorded by {@code GameRendererMixin}.
 */
public final class CameraView {
	private static float lastFov;

	private final Camera camera;

	private CameraView(Camera camera) {
		this.camera = camera;
	}

	public static CameraView current() {
		return new CameraView(Minecraft.getInstance().gameRenderer.getMainCamera());
	}

	public static void updateFov(float fov) {
		lastFov = fov;
	}

	public Vec3 position() {
		return camera.getPosition();
	}

	public float yRot() {
		return camera.getYRot();
	}

	public float xRot() {
		return camera.getXRot();
	}

	public float fov() {
		if (lastFov > 0.0F) {
			return lastFov;
		}
		return Minecraft.getInstance().options.fov().get().floatValue();
	}

	public Vec3 forward() {
		return toVec(camera.getLookVector());
	}

	public Vec3 left() {
		return toVec(camera.getLeftVector());
	}

	public Vec3 up() {
		return toVec(camera.getUpVector());
	}

	private static Vec3 toVec(Vector3f vector) {
		return new Vec3(vector.x(), vector.y(), vector.z());
	}
}
