package snownee.loquat.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import snownee.loquat.client.gui.AreaGuiCamera;

@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
	@Shadow
	private void applyFrustum(Frustum frustum) {
		throw new AssertionError();
	}

	@Inject(method = "setupRender", at = @At("TAIL"))
	private void loquat$refreshZoomFrustum(Camera camera, Frustum frustum, boolean capturedFrustum, boolean spectator, CallbackInfo ci) {
		if (!capturedFrustum && AreaGuiCamera.consumeFrustumDirty()) {
			applyFrustum((new Frustum(frustum)).offsetToFullyIncludeCameraCube(8));
		}
	}
}
