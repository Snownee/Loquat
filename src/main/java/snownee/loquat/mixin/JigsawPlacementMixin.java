package snownee.loquat.mixin;

import java.util.Optional;
import java.util.function.Consumer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.pools.DimensionPadding;
import net.minecraft.world.level.levelgen.structure.pools.JigsawPlacement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.pools.alias.PoolAliasLookup;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import snownee.loquat.placement.GenerationContextExtension;
import snownee.loquat.placement.LoquatPlacements;
import snownee.loquat.placement.LoquatPlacer;

/**
 * Replaces the vanilla start stub of a jigsaw structure with a Loquat placer when one is registered for the structure.
 * <p>
 * Wrapping the {@code NEW} of the {@code GenerationStub} only needs the constructor arguments, the method parameters,
 * and the three locals the stub is built from, so it stays stable across changes to the method body.
 */
@Mixin(JigsawPlacement.class)
public class JigsawPlacementMixin {

	@WrapOperation(
			method = "addPieces(Lnet/minecraft/world/level/levelgen/structure/Structure$GenerationContext;Lnet/minecraft/core/Holder;Ljava/util/Optional;ILnet/minecraft/core/BlockPos;ZLjava/util/Optional;Lnet/minecraft/world/level/levelgen/structure/structures/JigsawStructure$MaxDistance;Lnet/minecraft/world/level/levelgen/structure/pools/alias/PoolAliasLookup;Lnet/minecraft/world/level/levelgen/structure/pools/DimensionPadding;Lnet/minecraft/world/level/levelgen/structure/templatesystem/LiquidSettings;)Ljava/util/Optional;",
			at = @At(
					value = "NEW",
					target = "(Lnet/minecraft/core/BlockPos;Ljava/util/function/Consumer;)Lnet/minecraft/world/level/levelgen/structure/Structure$GenerationStub;"))
	private static Structure.GenerationStub loquat$replaceStartStub(
			BlockPos defaultStartPos,
			Consumer<StructurePiecesBuilder> vanillaBuilder,
			Operation<Structure.GenerationStub> original,
			Structure.GenerationContext context,
			Holder<StructureTemplatePool> startPool,
			Optional<Identifier> startJigsawName,
			int size,
			BlockPos pos,
			boolean useExpansionHack,
			Optional<Heightmap.Types> projectStartToHeightmap,
			net.minecraft.world.level.levelgen.structure.structures.JigsawStructure.MaxDistance maxDistanceFromCenter,
			PoolAliasLookup poolAliasLookup,
			DimensionPadding dimensionPadding,
			LiquidSettings liquidSettings,
			@Local(type = Registry.class) Registry<StructureTemplatePool> poolRegistry,
			@Local(type = PoolElementStructurePiece.class) PoolElementStructurePiece defaultStartPiece,
			@Local(type = BoundingBox.class) BoundingBox boundingBox) {
		Identifier structureId = GenerationContextExtension.take(context);
		LoquatPlacer placer = structureId == null ? null : LoquatPlacements.getPlacerFor(structureId);
		if (placer == null) {
			return original.call(defaultStartPos, vanillaBuilder);
		}
		// Mirrors the free space the vanilla stub computes: everything within the structure's max distance, minus the
		// start piece's own box.
		AABB aabb = new AABB(
				defaultStartPos.getX() - maxDistanceFromCenter.horizontal(),
				Math.max(defaultStartPos.getY() - maxDistanceFromCenter.vertical(),
						context.heightAccessor().getMinY() + dimensionPadding.bottom()),
				defaultStartPos.getZ() - maxDistanceFromCenter.horizontal(),
				defaultStartPos.getX() + maxDistanceFromCenter.horizontal() + 1,
				Math.min(defaultStartPos.getY() + maxDistanceFromCenter.vertical() + 1,
						context.heightAccessor().getMaxY() + 1 - dimensionPadding.top()),
				defaultStartPos.getZ() + maxDistanceFromCenter.horizontal() + 1);
		VoxelShape defaultValidSpace = Shapes.join(Shapes.create(aabb), Shapes.create(AABB.of(boundingBox)), BooleanOp.ONLY_FIRST);
		return placer.place(
				structureId,
				context,
				defaultStartPos,
				defaultValidSpace,
				maxDistanceFromCenter.horizontal(),
				poolRegistry,
				defaultStartPiece,
				liquidSettings);
	}

}
