package snownee.loquat;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import snownee.loquat.core.AreaEvent;
import snownee.loquat.core.area.Area;

public interface LoquatEvents {

	@FunctionalInterface
	interface PlayerEnterArea {
		void enterArea(ServerPlayer player, Area area);
	}

	@FunctionalInterface
	interface PlayerLeaveArea {
		void leaveArea(ServerPlayer player, Area area);
	}

	@FunctionalInterface
	interface AreaEventExpired {
		void expired(ServerLevel level, AreaEvent event);
	}

}
