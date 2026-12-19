package snownee.loquat.client;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import snownee.loquat.Loquat;

/**
 * Client key mappings. The workbench key defaults to mouse button 4 (the back side button) and can be
 * rebound in the vanilla Controls screen.
 */
public final class LoquatKeyMappings {
	public static final KeyMapping.Category WORKBENCH_CATEGORY = new KeyMapping.Category(Loquat.id("workbench"));
	public static final KeyMapping OPEN_WORKBENCH = new KeyMapping(
			"key.loquat.open_workbench",
			InputConstants.Type.MOUSE,
			InputConstants.MOUSE_BUTTON_4,
			WORKBENCH_CATEGORY);

	private LoquatKeyMappings() {
	}

	public static void register(RegisterKeyMappingsEvent event) {
		event.registerCategory(WORKBENCH_CATEGORY);
		event.register(OPEN_WORKBENCH);
	}
}
