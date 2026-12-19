package snownee.loquat.command;

import java.util.UUID;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import snownee.loquat.core.AreaManager;
import snownee.loquat.core.area.AABBArea;
import snownee.loquat.core.area.Area;
import snownee.loquat.core.select.PosSelection;
import snownee.loquat.core.select.SelectionManager;
import snownee.loquat.network.SSyncSelectionPacket;

public class CreateCommand {

	public static LiteralArgumentBuilder<CommandSourceStack> register() {
		return Commands.literal("create")
				.requires(CommandSourceStack::isPlayer)
				.executes(ctx -> {
					ServerPlayer player = ctx.getSource().getPlayerOrException();
					var selections = SelectionManager.of(player).getSelections();
					if (selections.isEmpty()) {
						throw LoquatCommand.EMPTY_SELECTION.create();
					}
					AABBArea area;
					try {
						area = new AABBArea(selections.stream().map(PosSelection::toAABB).toList());
					} catch (IllegalArgumentException e) {
						throw LoquatCommand.INVALID_AREA.create();
					}
					selections.clear();
					SSyncSelectionPacket.sync(player);
					return addArea(ctx.getSource(), area);
				})
				.then(Commands.literal("box")
						.then(Commands.argument("begin", Vec3Argument.vec3(false))
								.then(Commands.argument("end", Vec3Argument.vec3(false))
										.executes(ctx -> {
											AABBArea area;
											try {
												var begin = Vec3Argument.getVec3(ctx, "begin");
												var end = Vec3Argument.getVec3(ctx, "end");
												area = AABBArea.of(begin, end);
											} catch (IllegalArgumentException e) {
												throw LoquatCommand.INVALID_AREA.create();
											}
											return addArea(ctx.getSource(), area);
										})
								)
						)
				);
	}

	private static int addArea(CommandSourceStack source, Area area) {
		area.setUuid(UUID.randomUUID());
		var manager = AreaManager.of(source.getLevel());
		if (!manager.add(area)) {
			source.sendFailure(Component.translatable("loquat.command.areaAlreadyExists"));
			return 0;
		}
		source.sendSuccess(() -> Component.translatable("loquat.command.create.success"), true);
		return 1;
	}

}
