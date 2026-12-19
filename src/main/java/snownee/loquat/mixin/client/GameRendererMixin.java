package snownee.loquat.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import snownee.loquat.client.gui.AreaGuiCamera;
import snownee.loquat.client.render.CameraView;

@Mixin(GameRenderer.class)
public class GameRendererMixin {
	@Inject(method = "renderItemInHand(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/Camera;F)V", at = @At("HEAD"), cancellable = true)
	private void loquat$hideHand(PoseStack poseStack, Camera camera, float partialTick, CallbackInfo ci) {
		if (AreaGuiCamera.isActive()) {
			ci.cancel();
		}
	}

	@Inject(method = "shouldRenderBlockOutline()Z", at = @At("HEAD"), cancellable = true)
	private void loquat$hideBlockOutline(CallbackInfoReturnable<Boolean> cir) {
		if (AreaGuiCamera.isActive()) {
			cir.setReturnValue(false);
		}
	}

	@Inject(method = "getFov(Lnet/minecraft/client/Camera;FZ)D", at = @At("RETURN"), cancellable = true)
	private void loquat$applyEditorZoom(Camera camera, float partialTick, boolean useFovSetting, CallbackInfoReturnable<Double> cir) {
		double fov = cir.getReturnValue();
		if (AreaGuiCamera.isActive()) {
			fov = AreaGuiCamera.applyZoomFov((float) fov);
			cir.setReturnValue(fov);
		}
		if (useFovSetting) {
			CameraView.updateFov((float) fov);
		}
	}
}
