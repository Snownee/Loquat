package snownee.loquat.util;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import snownee.loquat.Loquat;
import snownee.loquat.client.LoquatClient;

@Mod(value = Loquat.ID, dist = Dist.CLIENT)
public class ClientProxy {
	public ClientProxy(IEventBus modEventBus) {
		NeoForge.EVENT_BUS.addListener((RenderLevelStageEvent event) -> {
			if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) {
				return;
			}
			PoseStack poseStack = event.getPoseStack();
			Camera camera = event.getCamera();
			Vec3 pos = camera.getPosition().reverse();
			poseStack.pushPose();
			LoquatClient.get().render(poseStack, Minecraft.getInstance().renderBuffers().bufferSource(), pos);
			poseStack.popPose();
		});
		NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
			LoquatClient.get().clearDebugAreas();
		});
	}

	public static void registerDisconnectListener(Runnable runnable) {
		NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
			runnable.run();
		});
	}
}
