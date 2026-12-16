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
 * Adds the collision shapes of restricted Loquat areas to the potential hits of every entity movement query. Only
 * applied when Lithium is absent; {@link LithiumEntityMixin} handles Lithium, which replaces this method's call site.
 * The priority protects the injection from other mods overwriting {@code collideBoundingBox}.
 */
@Mixin(value = Entity.class, priority = 1100)
public class EntityMixin {

	@ModifyVariable(method = "collideBoundingBox", at = @At("HEAD"), argsOnly = true)
	private static List<VoxelShape> loquat$addAreaCollisions(
			List<VoxelShape> shapes,
			@Local @Nullable Entity entity,
			@Local Vec3 vec,
			@Local AABB collisionBox,
			@Local Level level) {
		return Hooks.addAreaCollisions(shapes, entity, collisionBox.expandTowards(vec));
	}

}
