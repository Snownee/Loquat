package snownee.loquat.command;

import java.util.List;
import java.util.Objects;

import org.jetbrains.annotations.Nullable;

import com.google.common.collect.Lists;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import snownee.loquat.command.argument.AreaArgument;
import snownee.loquat.core.AreaManager;
import snownee.loquat.core.area.Area;
import snownee.loquat.util.Color;

public class ColorCommand {
	public static final SimpleCommandExceptionType INVALID_COLOR = new SimpleCommandExceptionType(Component.translatable(
			"loquat.command.invalidColor"));

	public static LiteralArgumentBuilder<CommandSourceStack> register() {
		return Commands.literal("color")
				.then(Commands.argument("areas", AreaArgument.areas())
						.then(Commands.argument("color", StringArgumentType.string())
								.executes(ColorCommand::setColor)
						)
				);
	}

	private static int setColor(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		var source = ctx.getSource();
		Integer color = parseColor(StringArgumentType.getString(ctx, "color"));
		List<Area> changed = Lists.newArrayList();
		for (Area area : AreaArgument.getAreas(ctx, "areas")) {
			if (!Objects.equals(area.getOutlineColor(), color)) {
				area.setOutlineColor(color);
				changed.add(area);
			}
		}
		if (!changed.isEmpty()) {
			AreaManager.of(source.getLevel()).setChanged(changed);
		}
		return LoquatCommand.countedSuccess(ctx, "color", changed.size());
	}

	@Nullable
	private static Integer parseColor(String raw) throws CommandSyntaxException {
		if (raw.equalsIgnoreCase("default") || raw.equalsIgnoreCase("reset")) {
			return null;
		}
		try {
			return Color.valueOf(raw).toInt() & 0xFFFFFF;
		} catch (RuntimeException e) {
			throw INVALID_COLOR.create();
		}
	}
}
