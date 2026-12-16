package snownee.loquat.core.area;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

import com.google.common.collect.Sets;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import snownee.loquat.core.AreaManager;
import snownee.loquat.util.CommonProxy;

/**
 * Tracks the areas a player is currently in. Checks run every player tick, but skip all spatial work while the
 * player's bounding box and the area set are unchanged.
 */
public class PlayerAreaTracker {

	private final Set<Area> areasIn = Sets.newHashSet();
	private final Set<Area> areasInView = Collections.unmodifiableSet(areasIn);
	private final List<Area> candidates = new ArrayList<>();
	private final List<Area> leaving = new ArrayList<>();
	private final Set<Area> seen = Sets.newHashSet();
	@Nullable
	private AABB lastBox;
	private long lastRevision = Long.MIN_VALUE;

	public Set<Area> getAreasIn() {
		return areasInView;
	}

	public void tick(ServerPlayer player, AreaManager manager) {
		AABB box = player.getBoundingBox();
		long revision = manager.getRevision();
		if (lastBox != null && lastRevision == revision && lastBox.equals(box)) {
			return;
		}
		leaving.clear();
		for (Area area : areasIn) {
			if (!manager.contains(area) || !area.contains(box)) {
				leaving.add(area);
			}
		}
		for (int i = 0; i < leaving.size(); i++) {
			Area area = leaving.get(i);
			areasIn.remove(area);
			CommonProxy.postPlayerLeaveArea(player, area);
		}
		leaving.clear();
		manager.collectCandidateAreas(box, candidates, seen);
		for (int i = 0; i < candidates.size(); i++) {
			Area area = candidates.get(i);
			if (!areasIn.contains(area) && area.contains(box)) {
				areasIn.add(area);
				CommonProxy.postPlayerEnterArea(player, area);
			}
		}
		candidates.clear();
		seen.clear();
		lastBox = box;
		// If a listener changed the area set, keep the old revision so the next tick re-evaluates.
		lastRevision = revision;
	}

	public void reset() {
		areasIn.clear();
		candidates.clear();
		leaving.clear();
		seen.clear();
		lastBox = null;
		lastRevision = Long.MIN_VALUE;
	}
}
