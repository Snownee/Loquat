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
	private BlockPos homePosition;
	@Shadow
	private int homeRadius;

	@Override
	public void loquat$setRestriction(AreaEvent event) {
		loquat$restriction = event;
	}

	@ModifyReturnValue(method = "isWithinHome(Lnet/minecraft/core/BlockPos;)Z", at = @At("RETURN"))
	private boolean loquat$isWithinHome(boolean original, BlockPos pos) {
		return loquat$restriction != null ? loquat$restriction.getArea().contains(pos) : original;
	}

	@ModifyReturnValue(method = "hasHome", at = @At("RETURN"))
	private boolean loquat$hasHome(boolean original) {
		return original || loquat$restriction != null;
	}

	@Inject(method = "clearHome", at = @At("HEAD"))
	private void loquat$clearHome(CallbackInfo ci) {
		loquat$restriction = null;
	}

	@ModifyReturnValue(method = "getHomePosition", at = @At("RETURN"))
	private BlockPos loquat$getHomePosition(BlockPos original) {
		if (loquat$restriction != null && homePosition == BlockPos.ZERO) {
			Vec3 center = loquat$restriction.getArea().getCenter();
			homePosition = new BlockPos((int) center.x, (int) center.y, (int) center.z);
			return homePosition;
		}
		return original;
	}

	@ModifyReturnValue(method = "getHomeRadius", at = @At("RETURN"))
	private int loquat$getHomeRadius(int original) {
		if (loquat$restriction != null && homeRadius == -1) {
			AABB aabb = loquat$restriction.getArea().getRoughAABB();
			homeRadius = (int) (Math.max(aabb.getXsize(), aabb.getZsize()) / 2);
			return homeRadius;
		}
		return original;
	}
}
