package snownee.loquat.command;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import snownee.loquat.AreaTypes;
import snownee.loquat.command.argument.AreaArgument;
import snownee.loquat.core.AreaManager;
import snownee.loquat.core.area.AABBArea;
import snownee.loquat.network.SSyncSelectionPacket;

public class ReplaceCommand {

	public static LiteralArgumentBuilder<CommandSourceStack> register() {
		return Commands.literal("replace")
				.requires(CommandSourceStack::isPlayer)
				.then(Commands.argument("area", AreaArgument.area())
						.executes(ctx -> {
							var area = AreaArgument.getArea(ctx, "area");
							if (area.getType() != AreaTypes.BOX) {
								throw LoquatCommand.AREA_MUST_BE_BOX.create();
							}
							var selection = LoquatCommand.getSingleSelectionAndClear(ctx);
							var replacement = new AABBArea(selection.toAABB());
							replacement.setUuid(area.getUuid());
							replacement.getTags().addAll(area.getTags());
							replacement.getZones().putAll(area.getZones());
							if (area.getAttachedData() != null) {
								replacement.setAttachedData(area.getAttachedData().copy());
							}
							replacement.getCommandGroups().addAll(area.getCommandGroups());
							var source = ctx.getSource();
							var areaManager = AreaManager.of(source.getLevel());
							areaManager.remove(area.getUuid());
							areaManager.add(replacement);
							SSyncSelectionPacket.sync(source.getPlayerOrException());
							source.sendSuccess(() -> Component.translatable("loquat.command.replace.success"), true);
							return 1;
						})
				);
	}

}
