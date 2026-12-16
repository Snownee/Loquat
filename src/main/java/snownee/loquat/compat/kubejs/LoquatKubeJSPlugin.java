package snownee.loquat.compat.kubejs;

import java.util.Objects;

import dev.latvian.mods.kubejs.event.EventGroupRegistry;
import dev.latvian.mods.kubejs.plugin.KubeJSPlugin;
import dev.latvian.mods.kubejs.script.BindingRegistry;
import dev.latvian.mods.kubejs.script.ScriptType;
import snownee.loquat.Loquat;
import snownee.loquat.core.AreaManager;
import snownee.loquat.placement.LoquatPlacements;
import snownee.loquat.placement.tree.TreeNode;
import snownee.loquat.placement.tree.TreeNodePlacer;
import snownee.loquat.util.CommonProxy;

public class LoquatKubeJSPlugin implements KubeJSPlugin {

	@Override
	public void init() {
		Loquat.LOGGER.info("KubeJS detected, loading Loquat KubeJS plugin");
		CommonProxy.registerPlayerEnterAreaListener((player, area) -> {
			if (LoquatKubeJSEvents.AREA_ENTERED.hasListeners()) {
				LoquatKubeJSEvents.AREA_ENTERED.post(
						ScriptType.SERVER,
						Objects.requireNonNull(area.getUuid()).toString(),
						new PlayerAreaEventJS(player, area));
			}
		});
		CommonProxy.registerPlayerLeaveAreaListener((player, area) -> {
			if (LoquatKubeJSEvents.AREA_LEFT.hasListeners()) {
				LoquatKubeJSEvents.AREA_LEFT.post(
						ScriptType.SERVER,
						Objects.requireNonNull(area.getUuid()).toString(),
						new PlayerAreaEventJS(player, area));
			}
		});
	}

	@Override
	public void registerBindings(BindingRegistry bindings) {
		bindings.add("LoquatPlacements", LoquatPlacements.class);
		bindings.add("LoquatTreeNodePlacer", TreeNodePlacer.class);
		bindings.add("LoquatAreaManager", AreaManager.class);
		bindings.add("LoquatTreeNode", TreeNode.class);
	}

	@Override
	public void registerEvents(EventGroupRegistry registry) {
		registry.register(LoquatKubeJSEvents.GROUP);
	}

}
