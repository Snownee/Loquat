package snownee.loquat.core.command;

import java.util.List;

import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.context.ContextChain;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import snownee.loquat.Loquat;
import snownee.loquat.core.AreaManager;
import snownee.loquat.core.area.Area;
import snownee.loquat.core.area.AreaCommandGroup;
import snownee.loquat.util.CommonProxy;

/**
 * Executes the command groups configured on areas when players enter or leave them.
 */
public final class AreaCommandRunner {

	private AreaCommandRunner() {
	}

	public static void register() {
		CommonProxy.registerPlayerEnterAreaListener((player, area) -> run(player, area, true));
		CommonProxy.registerPlayerLeaveAreaListener((player, area) -> {
			// Removing an area is not a player leaving it: skip its leave commands in that case.
			if (!AreaManager.of(player.level()).contains(area)) {
				return;
			}
			run(player, area, false);
		});
	}

	public static void run(ServerPlayer player, Area area, boolean enterTrigger) {
		if (player.isSpectator() || area.getCommandGroups().isEmpty()) {
			return;
		}
		String trigger = enterTrigger ? "enter" : "leave";
		ServerLevel level = player.level();
		MinecraftServer server = level.getServer();
		AreaManager manager = AreaManager.of(level);
		List<AreaCommandGroup> groups = area.getCommandGroups();
		boolean executed = false;
		for (int groupIndex = 0; groupIndex < groups.size(); groupIndex++) {
			AreaCommandGroup group = groups.get(groupIndex);
			if (group.enter() != enterTrigger || group.commands().isEmpty()) {
				continue;
			}
			executed = true;
			CommandSourceStack source = createSource(level, player, group.pos());
			for (int commandIndex = 0; commandIndex < group.commands().size(); commandIndex++) {
				String command = group.commands().get(commandIndex);
				try {
					server.getCommands().getDispatcher().execute(command, source);
				} catch (Exception e) {
					// Abort only this group; later groups still run.
					Loquat.LOGGER.error(
							"Failed to execute {} command #{} in group #{} of area {}: /{}",
							trigger,
							commandIndex + 1,
							groupIndex + 1,
							area.getUuid(),
							command,
							e);
					break;
				}
			}
		}
		if (executed) {
			manager.showOutlineEcho(List.of(area));
		}
	}

	/**
	 * Creates a silent server-identity source at {@code pos}. The triggering player is the source entity, so
	 * {@code @s} refers to them while relative coordinates and selectors are anchored at the group position.
	 */
	public static CommandSourceStack createSource(ServerLevel level, ServerPlayer player, Vec3 pos) {
		MinecraftServer server = level.getServer();
		return new CommandSourceStack(
				server,
				pos,
				Vec2.ZERO,
				level,
				PermissionSet.ALL_PERMISSIONS,
				"Server",
				Component.literal("Server"),
				server,
				player).withSuppressedOutput();
	}

	public static String normalize(String raw) {
		String command = raw.trim();
		if (command.startsWith("/")) {
			command = command.substring(1).trim();
		}
		return command;
	}

	public static boolean isValidCommand(ServerLevel level, ServerPlayer player, Vec3 pos, String command) {
		CommandSourceStack source = createSource(level, player, pos);
		ParseResults<CommandSourceStack> parse = level.getServer()
				.getCommands()
				.getDispatcher()
				.parse(command, source);
		if (parse.getReader().canRead()) {
			return false;
		}
		CommandContext<CommandSourceStack> context = parse.getContext().build(command);
		return ContextChain.tryFlatten(context).isPresent();
	}
}
