package snownee.loquat.util;

import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.StructureBlockEntity;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import snownee.loquat.core.area.Area;
import snownee.loquat.core.area.Zone;

public interface TransformUtil {

	static BlockPos calculateRelativePosition(StructurePlaceSettings settings, BlockPos offset, BlockPos pos) {
		return StructureTemplate.transform(pos, settings.getMirror(), settings.getRotation(), settings.getRotationPivot()).offset(offset);
	}

	static Vec3 calculateRelativePosition(StructurePlaceSettings settings, BlockPos offset, Vec3 pos) {
		return transform(settings.getMirror(), settings.getRotation(), settings.getRotationPivot(), pos)
				.add(offset.getX(), offset.getY(), offset.getZ());
	}

	/**
	 * Double precision twin of {@link StructureTemplate#transform(BlockPos, Mirror, Rotation, BlockPos)}.
	 * {@link StructureTemplate#transform(Vec3, Mirror, Rotation, BlockPos)} mirrors with {@code 1.0 - c} instead of
	 * {@code -c}, which shifts every mirrored axis by one block. Areas must land on the same grid as the blocks that
	 * {@code StructureTemplate.placeInWorld} writes, so the math has to match the BlockPos overload exactly.
	 */
	static Vec3 transform(Mirror mirror, Rotation rotation, BlockPos pivot, Vec3 pos) {
		double x = pos.x;
		double y = pos.y;
		double z = pos.z;
		boolean mirrored = true;
		switch (mirror) {
			case LEFT_RIGHT -> z = -z;
			case FRONT_BACK -> x = -x;
			default -> mirrored = false;
		}
		int pivotX = pivot.getX();
		int pivotZ = pivot.getZ();
		switch (rotation) {
			case COUNTERCLOCKWISE_90 -> {
				return new Vec3(pivotX - pivotZ + z, y, pivotX + pivotZ - x);
			}
			case CLOCKWISE_90 -> {
				return new Vec3(pivotX + pivotZ - z, y, pivotZ - pivotX + x);
			}
			case CLOCKWISE_180 -> {
				return new Vec3(pivotX + pivotX - x, y, pivotZ + pivotZ - z);
			}
			default -> {
				return mirrored ? new Vec3(x, y, z) : pos;
			}
		}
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
		if (area.getAttachedData() != null) {
			newArea.setAttachedData(area.getAttachedData().copy());
		}
		newArea.setUuid(UUID.randomUUID());
		return newArea;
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
		return new AABB(start, end);
	}

}
