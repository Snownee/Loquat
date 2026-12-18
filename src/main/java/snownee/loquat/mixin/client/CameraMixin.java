package snownee.loquat.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.client.Camera;
import net.minecraft.world.phys.Vec3;
import snownee.loquat.client.gui.AreaGuiCamera;

@Mixin(Camera.class)
public abstract class CameraMixin {
	@Shadow
	protected abstract void setRotation(float yRot, float xRot, float roll);

	@Shadow
	protected abstract void setPosition(Vec3 position);

	@Shadow
	private boolean detached;

	@Inject(method = "alignWithEntity", at = @At("TAIL"))
	private void loquat$applyEditorCamera(float partialTicks, CallbackInfo ci) {
		if (AreaGuiCamera.isActive()) {
			setRotation(AreaGuiCamera.yaw(), AreaGuiCamera.pitch(), 0.0F);
			setPosition(AreaGuiCamera.renderPosition(partialTicks));
			detached = false;
		}
	}

	@Inject(method = "calculateFov", at = @At("RETURN"), cancellable = true)
	private void loquat$applyEditorZoom(float partialTicks, CallbackInfoReturnable<Float> cir) {
		if (AreaGuiCamera.isActive()) {
			cir.setReturnValue(AreaGuiCamera.applyZoomFov(cir.getReturnValue()));
		}
	}
}
