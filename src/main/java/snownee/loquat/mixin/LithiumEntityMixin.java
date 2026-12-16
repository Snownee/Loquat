package snownee.loquat.mixin;

import java.util.List;

import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import com.llamalad7.mixinextras.sugar.Local;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import snownee.loquat.Hooks;

/**
 * Lithium redirects {@code Entity.collide} to its own {@code lithium$CollideMovement} and bypasses
 * {@code collideBoundingBox}, so {@link EntityMixin} would never run while Lithium is installed. Inject the area
 * collision shapes into Lithium's own movement collision list instead. Applied only when Lithium is present; the
 * priority must exceed Lithium's default (1000) so this injector is applied after its merged method.
 */
@Mixin(value = Entity.class, priority = 1100)
public class LithiumEntityMixin {

	@ModifyVariable(method = "lithium$CollideMovement", at = @At("HEAD"), argsOnly = true)
	private static List<VoxelShape> loquat$addAreaCollisions(
			List<VoxelShape> shapes,
			@Local @Nullable Entity entity,
			@Local Vec3 vec,
			@Local AABB collisionBox,
			@Local Level level) {
		return Hooks.addAreaCollisions(shapes, entity, collisionBox.expandTowards(vec));
	}

}
