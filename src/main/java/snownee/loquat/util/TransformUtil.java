package snownee.loquat.util;

import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.StructureBlockEntity;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import snownee.loquat.core.area.Area;
import snownee.loquat.core.area.AreaCommandGroup;
import snownee.loquat.core.area.Zone;

public interface TransformUtil {

	static BlockPos calculateRelativePosition(StructurePlaceSettings settings, BlockPos offset, BlockPos pos) {
		return StructureTemplate.transform(pos, settings.getMirror(), settings.getRotation(), settings.getRotationPivot()).offset(offset);
	}

	/**
	 * Transforms a continuous position. AABB corners must use this overload, not the BlockPos one: block positions are
	 * block origins, while an AABB max edge is the far side of the last block. The Vec3 overload is exactly the map
	 * between those continuous coordinates ({@code 1.0 - c} for mirroring, the extra {@code +1} for rotations), so the
	 * transformed box still covers the transformed blocks. Applying the BlockPos formula to box corners shifts every
	 * rotated or mirrored box by one block.
	 */
	static Vec3 calculateRelativePosition(StructurePlaceSettings settings, BlockPos offset, Vec3 pos) {
		return StructureTemplate.transform(pos, settings.getMirror(), settings.getRotation(), settings.getRotationPivot())
				.add(offset.getX(), offset.getY(), offset.getZ());
	}

	static AABB transform(StructurePlaceSettings settings, BlockPos offset, AABB aabb) {
		return new AABB(
				calculateRelativePosition(settings, offset, new Vec3(aabb.minX, aabb.minY, aabb.minZ)),
				calculateRelativePosition(settings, offset, new Vec3(aabb.maxX, aabb.maxY, aabb.maxZ)));
	}

	static Zone transform(StructurePlaceSettings settings, BlockPos offset, Zone zone) {
		return new Zone(zone.aabbs().stream().map(aabb -> transform(settings, offset, aabb)).toList());
	}

	static Area transform(StructurePlaceSettings settings, BlockPos offset, Area area) {
		Area newArea = area.transform(settings, offset);
		newArea.getTags().addAll(area.getTags());
		area.getZones().forEach((key, value) -> newArea.getZones().put(key, transform(settings, offset, value)));
		area.getCommandGroups().forEach(group -> newArea.getCommandGroups().add(transform(settings, offset, group)));
		if (area.getAttachedData() != null) {
			newArea.setAttachedData(area.getAttachedData().copy());
		}
		newArea.setUuid(UUID.randomUUID());
		return newArea;
	}

	static AreaCommandGroup transform(StructurePlaceSettings settings, BlockPos offset, AreaCommandGroup group) {
		return group.withPos(calculateRelativePosition(settings, offset, group.pos()));
	}

	static StructurePlaceSettings getSettings(StructureBlockEntity be) {
		StructurePlaceSettings settings = new StructurePlaceSettings();
		settings.setIgnoreEntities(be.isIgnoreEntities());
		settings.setMirror(be.getMirror());
		settings.setRotation(be.getRotation());
		return settings;
	}

	static AABB getAABB(StructureBlockEntity be) {
		var settings = getSettings(be);
		BlockPos start = be.getBlockPos().offset(be.getStructurePos());
		BlockPos end = calculateRelativePosition(settings, start, new BlockPos(be.getStructureSize()));
		start = calculateRelativePosition(settings, start, BlockPos.ZERO);
		return new AABB(Vec3.atLowerCornerOf(start), Vec3.atLowerCornerOf(end));
	}

}
