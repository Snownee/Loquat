package snownee.loquat.client;

import snownee.kiwi.config.KiwiConfig;

@KiwiConfig(type = KiwiConfig.ConfigType.CLIENT)
public class LoquatClientConfig {
	@KiwiConfig.Path("restrict.notification")
	public static boolean restrictNotification = true;

	@KiwiConfig.Path("gui.reducedMotion")
	public static boolean reducedMotion = false;

	@KiwiConfig.Path("gui.sounds")
	public static boolean sounds = true;

	@KiwiConfig.Path("debug.animationSlowdown")
	@KiwiConfig.Range(min = 0.05, max = 20)
	public static float animationSlowdown = 1F;

	public static float animationSlowdownFactor() {
		return Math.max(0.05F, animationSlowdown);
	}
}
