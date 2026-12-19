package snownee.loquat.util;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import snownee.loquat.client.ForcefieldRenderer;
import snownee.loquat.client.LoquatClient;
import snownee.loquat.client.LoquatKeyMappings;
import snownee.loquat.client.gui.AreaGuiController;
import snownee.loquat.core.select.SelectionManager;

public class ClientProxy {
	public static void initClient() {
		FMLJavaModLoadingContext.get().getModEventBus()
				.addListener((RegisterKeyMappingsEvent event) -> LoquatKeyMappings.register(event));
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderLevelStageEvent.class, event -> {
			if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
				return;
			}
			LoquatClient.get().render();
			Minecraft.getInstance().renderBuffers().bufferSource().endBatch();
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, RenderLevelStageEvent.class, event -> {
			if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_WEATHER) {
				return;
			}
			ForcefieldRenderer.render();
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, ClientPlayerNetworkEvent.LoggingOut.class, event -> {
			AreaGuiController.onDisconnect();
			LoquatClient.get().setOutlineMode(false);
			LoquatClient.get().clearDebugAreas();
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TickEvent.ClientTickEvent.class, event -> {
			if (event.phase == TickEvent.Phase.END) {
				AreaGuiController.tick();
			}
		});
		MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, InputEvent.InteractionKeyMappingTriggered.class, event -> {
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
		MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
			// LoggingOut also fires when a new integrated server (singleplayer world) is being created,
			// with a null connection. Only clear client-side data when actually disconnecting from a server.
			if (event.getConnection() != null) {
				runnable.run();
			}
		});
	}
}
