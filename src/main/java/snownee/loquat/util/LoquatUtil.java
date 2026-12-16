package snownee.loquat.util;

import java.util.function.Supplier;
import java.util.stream.Stream;

import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.CommandResultCallback;
import net.minecraft.commands.CommandSigningContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.TaskChainer;
import net.minecraft.world.Clearable;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

public interface LoquatUtil {

	static int runCommandSilently(ServerLevel world, String command) {
		try {
			return world.getServer().getCommands().getDispatcher().execute(command, new SilentCommandSourceStack(world));
		} catch (CommandSyntaxException e) {
			return 0;
		}
	}

	static void emptyBlocks(ServerLevel world, Supplier<Stream<BlockPos>> supplier) {
		supplier.get().forEach(pos -> {
			var be0 = world.getBlockEntity(pos);
			if (be0 != null) {
				Clearable.tryClear(be0);
			}
			world.setBlock(pos, Blocks.AIR.defaultBlockState(), 34);
		});
		supplier.get().forEach(pos -> world.blockUpdated(pos, Blocks.AIR));
	}

	static boolean isAABBFullyInsideAABB(AABB smaller, AABB larger) {
		return smaller.minX >= larger.minX && smaller.minY >= larger.minY && smaller.minZ >= larger.minZ && smaller.maxX <= larger.maxX &&
				smaller.maxY <= larger.maxY && smaller.maxZ <= larger.maxZ;
	}

	class SilentCommandSourceStack extends CommandSourceStack {

		public SilentCommandSourceStack(ServerLevel world) {
			super(
					world.getServer(),
					Vec3.atLowerCornerOf(world.getSharedSpawnPos()),
					Vec2.ZERO,
					world,
					4,
					"Server",
					Component.literal("Server"),
					world.getServer(),
					null,
					true,
					CommandResultCallback.EMPTY,
					EntityAnchorArgument.Anchor.FEET,
					CommandSigningContext.ANONYMOUS,
					TaskChainer.immediate(world.getServer()));
		}
	}

}
