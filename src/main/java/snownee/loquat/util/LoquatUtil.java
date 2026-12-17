package snownee.loquat.util;

import java.util.function.Supplier;
import java.util.stream.Stream;

import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.CommandSigningContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.Clearable;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

public interface LoquatUtil {

	static int runCommandSilently(ServerLevel world, String command) {
		try {
			return world.getServer().getCommands().getDispatcher().execute(command, silentSource(world));
		} catch (CommandSyntaxException e) {
			return 0;
		}
	}

	static void emptyBlocks(ServerLevel world, Supplier<Stream<BlockPos>> supplier) {
		supplier.get().forEach(pos -> {
			var be0 = world.getBlockEntity(pos);
			if (be0 instanceof Clearable clearable) {
				clearable.clearContent();
			}
			world.setBlock(pos, Blocks.AIR.defaultBlockState(), 34);
		});
		supplier.get().forEach(pos -> world.updateNeighborsAt(pos, Blocks.AIR));
	}

	static boolean isAABBFullyInsideAABB(AABB smaller, AABB larger) {
		return smaller.minX >= larger.minX && smaller.minY >= larger.minY && smaller.minZ >= larger.minZ && smaller.maxX <= larger.maxX &&
				smaller.maxY <= larger.maxY && smaller.maxZ <= larger.maxZ;
	}

	static CommandSourceStack silentSource(ServerLevel world) {
		return new CommandSourceStack(
				world.getServer(),
				Vec3.atLowerCornerOf(world.getRespawnData().globalPos().pos()),
				Vec2.ZERO,
				world,
				PermissionSet.ALL_PERMISSIONS,
				"Server",
				Component.literal("Server"),
				world.getServer(),
				null).withSuppressedOutput();
	}

}
