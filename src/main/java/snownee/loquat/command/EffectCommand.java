package snownee.loquat.command;

import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import snownee.loquat.command.argument.AreaArgument;
import snownee.loquat.network.SOutlineEchoPacket;

public class EffectCommand {
	public static LiteralArgumentBuilder<CommandSourceStack> register() {
		return Commands.literal("effect")
				.then(Commands.argument("areas", AreaArgument.areas())
						.then(Commands.literal("echo")
								.executes(ctx -> play(ctx, SOutlineEchoPacket.DEFAULT_DURATION))
								.then(Commands.argument("duration", FloatArgumentType.floatArg(0.1F, 60F))
										.executes(ctx -> play(ctx, FloatArgumentType.getFloat(ctx, "duration")))
								)
						)
				);
	}

	private static int play(CommandContext<CommandSourceStack> ctx, float duration) throws CommandSyntaxException {
		var source = ctx.getSource();
		var areas = AreaArgument.getAreas(ctx, "areas");
		SOutlineEchoPacket.play(source.getLevel(), areas, duration);
		source.sendSuccess(() -> Component.translatable(
				"loquat.command.effect.echo.success",
				areas.size()), true);
		return areas.size();
	}

}
