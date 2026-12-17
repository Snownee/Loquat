package snownee.loquat.command;

import org.jetbrains.annotations.Nullable;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import snownee.loquat.command.argument.AreaArgument;
import snownee.loquat.spawner.LycheeCompat;
import snownee.loquat.spawner.Spawner;

public class SpawnCommand {

	public static LiteralArgumentBuilder<CommandSourceStack> register() {
		return Commands.literal("spawn")
				.then(Commands.argument("area", AreaArgument.area())
						.then(Commands.argument("spawner", IdentifierArgument.id())
								.suggests(LycheeCompat.SPAWNERS.suggestionProvider)
								.executes(ctx -> spawn(ctx, null))
								.then(Commands.argument("difficulty", IdentifierArgument.id())
										.suggests(LycheeCompat.DIFFICULTIES.suggestionProvider)
										.executes(ctx -> spawn(ctx, IdentifierArgument.getId(ctx, "difficulty")))
								)
						)
				);
	}

	private static int spawn(
			CommandContext<CommandSourceStack> ctx,
			@Nullable Identifier difficultyId) throws CommandSyntaxException {
		Identifier spawnerId = IdentifierArgument.getId(ctx, "spawner");
		var source = ctx.getSource();
		var spawner = LycheeCompat.SPAWNERS.get(spawnerId);
		if (spawner == null) {
			source.sendFailure(Component.translatable("loquat.command.spawnerNotExists"));
			return 0;
		}
		if (difficultyId == null) {
			difficultyId = spawner.difficulty;
		}
		if (difficultyId == null || LycheeCompat.DIFFICULTIES.get(difficultyId) == null) {
			source.sendFailure(Component.translatable("loquat.command.difficultyNotExists"));
			return 0;
		}
		Spawner.spawn(spawnerId, difficultyId, source.getLevel(), AreaArgument.getArea(ctx, "area"));
		source.sendSuccess(() -> Component.translatable("loquat.command.spawn.success", spawnerId.toString()), true);
		return 1;
	}

}
