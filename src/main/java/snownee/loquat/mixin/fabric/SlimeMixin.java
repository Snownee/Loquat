package snownee.loquat.mixin.fabric;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.sugar.Local;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Slime;
import snownee.loquat.util.CommonProxy;

@Mixin(Slime.class) //TODO Zombie reinforcement
public class SlimeMixin {

	@Inject(
			method = "remove",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"))
	private void onRemove(Entity.RemovalReason reason, CallbackInfo ci, @Local(type = Slime.class) Slime slime) {
		CommonProxy.onSuccessiveSpawn((Entity) (Object) this, slime);
	}

}
