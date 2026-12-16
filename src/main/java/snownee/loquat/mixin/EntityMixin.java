package snownee.loquat.mixin;

import java.util.ArrayList;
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
 * Adds the collision shapes of restricted Loquat areas to the potential hits of every entity movement query. Lithium
 * overwrites {@code collideBoundingBox} but keeps the same signature, so both the vanilla and the Lithium path go
 * through this modification as long as this mixin is applied after Lithium's.
 */
@Mixin(value = Entity.class, priority = 900)
public class EntityMixin {

	@ModifyVariable(method = "collideBoundingBox", at = @At("HEAD"), argsOnly = true)
	private static List<VoxelShape> loquat$addAreaCollisions(
			List<VoxelShape> shapes,
			@Local @Nullable Entity entity,
			@Local Vec3 vec,
			@Local AABB collisionBox,
			@Local Level level) {
		List<VoxelShape> extra = new ArrayList<>();
		Hooks.collideWithLoquatAreas(entity, collisionBox.expandTowards(vec), extra::add);
		if (extra.isEmpty()) {
			return shapes;
		}
		List<VoxelShape> result = new ArrayList<>(shapes.size() + extra.size());
		result.addAll(shapes);
		result.addAll(extra);
		return result;
	}

}
