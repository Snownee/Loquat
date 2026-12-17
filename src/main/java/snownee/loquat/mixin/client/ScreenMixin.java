package snownee.loquat.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.ClickEvent;
import org.jetbrains.annotations.Nullable;
import snownee.loquat.client.ClientHooks;

@Mixin(Screen.class)
public class ScreenMixin {

	@Inject(
			method = "defaultHandleClickEvent",
			at = @At("HEAD"),
			cancellable = true)
	private static void loquat$handleComponentClicked(
			ClickEvent event,
			Minecraft minecraft,
			@Nullable Screen activeScreen,
			CallbackInfo ci) {
		if (event instanceof ClickEvent.CopyToClipboard(String value) && ClientHooks.handleComponentClicked(value)) {
			ci.cancel();
		}
	}

}
