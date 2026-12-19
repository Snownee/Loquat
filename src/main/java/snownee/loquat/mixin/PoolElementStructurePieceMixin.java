package snownee.loquat.mixin;

import org.apache.commons.lang3.tuple.Pair;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import snownee.loquat.duck.LoquatStructurePiece;

@Mixin(PoolElementStructurePiece.class)
public class PoolElementStructurePieceMixin implements LoquatStructurePiece {

	@Unique
	@Nullable
	CompoundTag loquat$attachedData;

	@Override
	public void loquat$setAttachedData(CompoundTag tag) {
		loquat$attachedData = tag;
	}

	@Nullable
	@Override
	public CompoundTag loquat$getAttachedData() {
		return loquat$attachedData;
	}

	@Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
	private void loquat$saveAttachedData(StructurePieceSerializationContext context, CompoundTag tag, CallbackInfo ci) {
		if (loquat$attachedData != null && !loquat$attachedData.isEmpty()) {
			tag.put("Loquat", loquat$attachedData.copy());
		}
	}

	@Inject(
			method = "<init>(Lnet/minecraft/world/level/levelgen/structure/pieces/StructurePieceSerializationContext;Lnet/minecraft/nbt/CompoundTag;)V",
			at = @At("TAIL"))
	private void loquat$loadAttachedData(StructurePieceSerializationContext context, CompoundTag tag, CallbackInfo ci) {
		if (tag.contains("Loquat", Tag.TAG_COMPOUND)) {
			loquat$attachedData = tag.getCompound("Loquat").copy();
		}
	}

	@WrapMethod(method = "place")
	private void loquat$place(
			WorldGenLevel level,
			StructureManager structureManager,
			ChunkGenerator generator,
			RandomSource random,
			BoundingBox box,
			BlockPos pos,
			boolean keepJigsaws,
			Operation<Void> original) {
		LoquatStructurePiece.CURRENT.set(Pair.of(this, level.registryAccess()));
		try {
			original.call(level, structureManager, generator, random, box, pos, keepJigsaws);
		} finally {
			// A throwing piece must not leave its data behind for the next piece on this thread.
			LoquatStructurePiece.CURRENT.remove();
		}
	}

}
