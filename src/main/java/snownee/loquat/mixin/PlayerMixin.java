package snownee.loquat.mixin;

import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import snownee.loquat.core.RestrictInstance;
import snownee.loquat.core.select.SelectionManager;
import snownee.loquat.duck.LoquatPlayer;

@Mixin(Player.class)
public class PlayerMixin implements LoquatPlayer {

	@Nullable
	private SelectionManager loquat$selection;

	@Override
	public SelectionManager loquat$getSelectionManager() {
		if (loquat$selection == null) {
		loquat$selection = new SelectionManager(((Entity) (Object) this).level().isClientSide());
		}
		return loquat$selection;
	}

	@ModifyReturnValue(method = "blockActionRestricted", at = @At("RETURN"))
	private boolean loquat$blockActionRestricted(boolean original, Level level, BlockPos pos, GameType gameMode) {
		return original || (!gameMode.isCreative() && RestrictInstance.of((Player) (Object) this).isRestricted(
				pos,
				RestrictInstance.RestrictBehavior.DESTROY));
	}

}
