package snownee.loquat.util;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import snownee.loquat.Loquat;
import snownee.loquat.client.ForcefieldRenderer;
import snownee.loquat.client.LoquatClient;
import snownee.loquat.client.gui.AreaGuiController;
import snownee.loquat.core.select.SelectionManager;

@Mod(value = Loquat.ID, dist = Dist.CLIENT)
public class ClientProxy {
	public ClientProxy(IEventBus modEventBus) {
		NeoForge.EVENT_BUS.addListener((RenderLevelStageEvent.AfterTranslucentFeatures event) -> {
			LoquatClient.get().render();
		});
		NeoForge.EVENT_BUS.addListener((RenderLevelStageEvent.AfterWeather event) -> {
			ForcefieldRenderer.render();
		});
		NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
			AreaGuiController.onDisconnect();
			LoquatClient.get().setOutlineMode(false);
			LoquatClient.get().clearDebugAreas();
		});
		NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> AreaGuiController.tick());
		NeoForge.EVENT_BUS.addListener((InputEvent.Key event) -> {
			int key = event.getKey();
			if (key != InputConstants.KEY_LALT && key != InputConstants.KEY_RALT) {
				return;
			}
			if (event.getAction() != InputConstants.PRESS) {
				return;
			}
			if (Minecraft.getInstance().screen != null) {
				return;
			}
			AreaGuiController.onAltPressed();
		});
		NeoForge.EVENT_BUS.addListener((InputEvent.InteractionKeyMappingTriggered event) -> {
			if (!event.isUseItem() || event.getHand() != InteractionHand.MAIN_HAND) {
				return;
			}
			LocalPlayer player = Minecraft.getInstance().player;
			if (player == null || player.isShiftKeyDown() || !SelectionManager.isHoldingTool(player)) {
				return;
			}
			LoquatClient client = LoquatClient.get();
			if (!client.isOutlineMode()) {
				client.requestOutlineMode();
				event.setCanceled(true);
				event.setSwingHand(false);
				return;
			}
			if (client.beginAimDrag(player)) {
				event.setCanceled(true);
				event.setSwingHand(false);
			}
		});
	}

	public static void registerDisconnectListener(Runnable runnable) {
		NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
			// LoggingOut also fires when a new integrated server (singleplayer world) is being created,
			// with a null connection. Only clear client-side data when actually disconnecting from a server.
			if (event.getConnection() != null) {
				runnable.run();
			}
		});
	}
}
