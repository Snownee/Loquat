package snownee.loquat.duck;

import java.util.Queue;
import java.util.function.Consumer;

import snownee.loquat.core.AreaManager;

public interface AreaManagerContainer {
	AreaManager loquat$getAreaManager();

	void loquat$setAreaManager(AreaManager areaManager);

	/**
	 * Writes handed in by worldgen worker threads. Drained by {@link AreaManager#tick()} on the server thread.
	 */
	Queue<Consumer<AreaManager>> loquat$getPendingAreaWrites();
}
