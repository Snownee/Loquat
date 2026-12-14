package snownee.loquat.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.llamalad7.mixinextras.sugar.Local;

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
			@Local ServerLevel serverLevel,
			@Local(ordinal = 0) ChunkPos chunkPos,
			@Local(ordinal = 1) ChunkPos chunkPos2) {
		Hooks.prePlaceStructure(serverLevel, chunkPos, chunkPos2);
	}

	@Inject(
			method = "placeStructure",
			at =
			@At(
					value = "INVOKE",
					target =
							"Lnet/minecraft/commands/CommandSourceStack;sendSuccess(Ljava/util/function/Supplier;Z)V"))
	private static void postPlaceStructure(
			CommandSourceStack commandSourceStack,
			Holder.Reference<Structure> reference,
			BlockPos blockPos,
			CallbackInfoReturnable<Integer> cir,
			@Local ServerLevel serverLevel,
			@Local(ordinal = 0) ChunkPos chunkPos,
			@Local(ordinal = 1) ChunkPos chunkPos2) {
		Hooks.postPlaceStructure(serverLevel, chunkPos, chunkPos2);
	}
}
