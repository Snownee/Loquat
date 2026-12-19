package snownee.loquat.mixin;

import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import snownee.loquat.core.AreaEvent;
import snownee.loquat.duck.LoquatMob;

//TODO: inject to PathfinderMob#getWalkTargetValue?
@Mixin(Mob.class)
public class MobMixin implements LoquatMob {

	@Unique
	@Nullable
	private AreaEvent loquat$restriction;
	@Shadow
	private BlockPos restrictCenter;
	@Shadow
	private float restrictRadius;

	@Override
	public void loquat$setRestriction(AreaEvent event) {
		loquat$restriction = event;
	}

	@ModifyReturnValue(method = "isWithinRestriction(Lnet/minecraft/core/BlockPos;)Z", at = @At("RETURN"))
	private boolean loquat$isWithinRestriction(boolean original, BlockPos pos) {
		return loquat$restriction != null ? loquat$restriction.getArea().contains(pos) : original;
	}

	@ModifyReturnValue(method = "hasRestriction", at = @At("RETURN"))
	private boolean loquat$hasRestriction(boolean original) {
		return original || loquat$restriction != null;
	}

	@Inject(method = "clearRestriction", at = @At("HEAD"))
	private void loquat$clearRestriction(CallbackInfo ci) {
		loquat$restriction = null;
	}

	@ModifyReturnValue(method = "getRestrictCenter", at = @At("RETURN"))
	private BlockPos loquat$getRestrictCenter(BlockPos original) {
		if (loquat$restriction != null && restrictCenter == BlockPos.ZERO) {
			Vec3 center = loquat$restriction.getArea().getCenter();
			restrictCenter = new BlockPos((int) center.x, (int) center.y, (int) center.z);
			return restrictCenter;
		}
		return original;
	}

	@ModifyReturnValue(method = "getRestrictRadius", at = @At("RETURN"))
	private float loquat$getRestrictRadius(float original) {
		if (loquat$restriction != null && restrictRadius == -1.0f) {
			AABB aabb = loquat$restriction.getArea().getRoughAABB();
			restrictRadius = (float) Math.max(aabb.getXsize(), aabb.getZsize()) / 2;
			return restrictRadius;
		}
		return original;
	}
}
