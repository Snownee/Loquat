package snownee.loquat;

import java.util.Objects;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import net.minecraft.SharedConstants;
import net.minecraft.resources.Identifier;
import snownee.kiwi.loader.Platform;
import snownee.kiwi.util.KUtil;
import snownee.loquat.command.argument.AreaSelectorOptions;
import snownee.loquat.program.PlaceProgram;
import snownee.loquat.util.CommonProxy;

public class Loquat {

	public static final String ID = "loquat";
	public static final String NAME = "Loquat";
	public static final Logger LOGGER = LogUtils.getLogger();

	public static boolean hasLychee;

	public static void init() {
		if (LoquatConfig.debug && !Platform.isProduction()) {
			// print command exceptions
			SharedConstants.IS_RUNNING_IN_IDE = true;
		}
		hasLychee = Platform.isModLoaded("lychee");
		AreaSelectorOptions.bootstrap();
		CommonProxy.registerReloadListener(PlaceProgram.LOADER.getId(), PlaceProgram.LOADER);
	}

	public static Identifier id(String s) {
		return Objects.requireNonNull(KUtil.RL(s, ID), "Invalid Identifier: " + s);
	}
}
