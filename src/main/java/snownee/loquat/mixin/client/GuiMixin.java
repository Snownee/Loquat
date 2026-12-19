package snownee.loquat.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import snownee.loquat.client.gui.AreaGuiScreen;

@Mixin(Gui.class)
public class GuiMixin {
	@Inject(method = "renderCrosshair(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/DeltaTracker;)V", at = @At("HEAD"), cancellable = true)
	private void loquat$hideWorkbenchCrosshair(GuiGraphics graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
		if (Minecraft.getInstance().screen instanceof AreaGuiScreen) {
			ci.cancel();
		}
	}
}
