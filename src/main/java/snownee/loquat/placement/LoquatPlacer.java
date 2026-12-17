package snownee.loquat.placement;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;
import net.minecraft.world.phys.shapes.VoxelShape;

public interface LoquatPlacer {
	boolean accept(Identifier structureId);

	Structure.GenerationStub place(
			Identifier structureId,
			Structure.GenerationContext generationContext,
			BlockPos defaultStartPos,
			VoxelShape defaultValidSpace,
			int range,
			Registry<StructureTemplatePool> poolRegistry,
			PoolElementStructurePiece defaultStartPiece,
			LiquidSettings liquidSettings);
}
