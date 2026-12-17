package snownee.loquat.util;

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
		NeoForge.EVENT_BUS.addListener((RenderLevelStageEvent.AfterTranslucentFeatures event) -> {
			LoquatClient.get().render();
		});
		NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
			LoquatClient.get().clearDebugAreas();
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
