package snownee.loquat.compat.kubejs;

import dev.latvian.mods.kubejs.event.EventGroup;
import dev.latvian.mods.kubejs.event.EventTargetType;
import dev.latvian.mods.kubejs.event.TargetedEventHandler;

public interface LoquatKubeJSEvents {
	EventGroup GROUP = EventGroup.of("LoquatEvents");

	TargetedEventHandler<String> AREA_ENTERED = GROUP.server("playerEnteredArea", () -> PlayerAreaEventJS.class)
			.supportsTarget(EventTargetType.STRING);
	TargetedEventHandler<String> AREA_LEFT = GROUP.server("playerLeftArea", () -> PlayerAreaEventJS.class)
			.supportsTarget(EventTargetType.STRING);
}
