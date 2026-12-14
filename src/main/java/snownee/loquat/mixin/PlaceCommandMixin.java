package snownee.loquat.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.commands.PlaceCommand;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.Structure;
import snownee.loquat.Hooks;

@Mixin(PlaceCommand.class)
public class PlaceCommandMixin {

	@WrapMethod(method = "placeStructure")
	private static int loquat$placeStructure(
			CommandSourceStack commandSourceStack,
			Holder.Reference<Structure> reference,
			BlockPos blockPos,
			Operation<Integer> original) throws CommandSyntaxException {
		try {
			return original.call(commandSourceStack, reference, blockPos);
		} finally {
			// Whatever happens after the tickets below are added (failing checkLoaded, broken piece data, ...),
			// the chunks must not stay pinned in the chunk cache until the server restarts.
			Hooks.postPlaceStructure();
		}
	}

	@Inject(
			method = "placeStructure",
			at =
			@At(
					value = "INVOKE",
					target =
							"Lnet/minecraft/server/commands/PlaceCommand;checkLoaded(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/world/level/ChunkPos;)V"))
	private static void prePlaceStructure(
			CommandSourceStack commandSourceStack,
			Holder.Reference<Structure> reference,
			BlockPos blockPos,
			CallbackInfoReturnable<Integer> cir,
			@Local(type = ServerLevel.class) ServerLevel serverLevel,
			@Local(type = ChunkPos.class, ordinal = 0) ChunkPos min,
			@Local(type = ChunkPos.class, ordinal = 1) ChunkPos max) {
		Hooks.prePlaceStructure(serverLevel, min, max);
	}
}
