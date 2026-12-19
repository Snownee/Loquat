package snownee.loquat.client.render;

import org.joml.Vector3fc;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

/**
 * Version-neutral view of the main render camera. Ports replace this wrapper with one using their Camera accessors.
 */
public final class CameraView {
	private final Camera camera;

	private CameraView(Camera camera) {
		this.camera = camera;
	}

	public static CameraView current() {
		return new CameraView(Minecraft.getInstance().gameRenderer.getMainCamera());
	}

	public Vec3 position() {
		return camera.position();
	}

	public float yRot() {
		return camera.yRot();
	}

	public float xRot() {
		return camera.xRot();
	}

	public float fov() {
		return camera.getFov();
	}

	public Vec3 forward() {
		return toVec(camera.forwardVector());
	}

	public Vec3 left() {
		return toVec(camera.leftVector());
	}

	public Vec3 up() {
		return toVec(camera.upVector());
	}

	private static Vec3 toVec(Vector3fc vector) {
		return new Vec3(vector.x(), vector.y(), vector.z());
	}
}
