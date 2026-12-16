package snownee.loquat.mixin;

import java.util.List;
import java.util.Set;

import org.jetbrains.annotations.Nullable;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import net.neoforged.fml.loading.LoadingModList;

public class MixinPlugin implements IMixinConfigPlugin {

	private boolean hasKubeJS;
	private boolean hasLithium;

	private static boolean hasMod(String modid) {
		return LoadingModList.get().getModFileById(modid) != null;
	}

	@Override
	public void onLoad(String mixinPackage) {
		hasKubeJS = hasMod("kubejs");
		hasLithium = hasMod("lithium");
	}

	@Nullable
	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		if (mixinClassName.startsWith("snownee.loquat.mixin.kubejs.")) {
			return hasKubeJS;
		}
		if (mixinClassName.equals("snownee.loquat.mixin.LithiumEntityMixin")) {
			return hasLithium;
		}
		if (mixinClassName.equals("snownee.loquat.mixin.EntityMixin")) {
			return !hasLithium;
		}
		return true;
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
	}

	@Nullable
	@Override
	public List<String> getMixins() {
		return null;
	}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}

	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}

}
