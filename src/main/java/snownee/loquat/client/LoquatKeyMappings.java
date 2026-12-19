package snownee.loquat.client;

import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;

/**
 * Client key mappings. The workbench key defaults to mouse button 4 (the back side button) and can be
 * rebound in the vanilla Controls screen.
 */
public final class LoquatKeyMappings {
	public static final KeyMapping OPEN_WORKBENCH = new KeyMapping(
			"key.loquat.open_workbench",
			InputConstants.Type.MOUSE,
			GLFW.GLFW_MOUSE_BUTTON_4,
			"key.category.loquat.workbench");

	private LoquatKeyMappings() {
	}

	public static void register(RegisterKeyMappingsEvent event) {
		event.register(OPEN_WORKBENCH);
	}
}
