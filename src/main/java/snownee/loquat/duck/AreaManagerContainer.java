package snownee.loquat.duck;

import java.util.Queue;
import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;

import snownee.loquat.core.AreaManager;

public interface AreaManagerContainer {
	@Nullable
	AreaManager loquat$getAreaManager();

	void loquat$setAreaManager(@Nullable AreaManager areaManager);

	/**
	 * Writes handed in by worldgen worker threads. Drained by {@link AreaManager#tick()} on the server thread.
	 */
	Queue<Consumer<AreaManager>> loquat$getPendingAreaWrites();
}
