package snownee.loquat.gui;

import java.util.List;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

/**
 * Explicit client-to-server operations. Rules of thumb:
 * <ul>
 *     <li>Every target UUID must still exist when the action arrives.</li>
 *     <li>{@code SetColor} uses {@code -1} for "reset to default".</li>
 *     <li>{@code SetRestrictions} replaces the four restriction bits for {@code player}; {@code "*"} targets the
 *     global fallback, any other value targets that scoreboard name. A cleared player bit falls back to global.</li>
 *     <li>{@code Spawn} only accepts one area.</li>
 * </ul>
 */
public sealed interface AreaGuiAction {
	record SetColor(List<UUID> targets, int color) implements AreaGuiAction {
	}

	record AddTag(List<UUID> targets, String tag) implements AreaGuiAction {
	}

	record RemoveTag(List<UUID> targets, String tag) implements AreaGuiAction {
	}

	record Unselect(List<UUID> targets) implements AreaGuiAction {
	}

	record Select(List<UUID> targets) implements AreaGuiAction {
	}

	record SetOutlineMode(boolean enabled) implements AreaGuiAction {
	}

	record Delete(List<UUID> targets) implements AreaGuiAction {
	}

	record Empty(List<UUID> targets) implements AreaGuiAction {
	}

	record Place(List<UUID> targets, ResourceLocation program) implements AreaGuiAction {
	}

	record ClearRestrictions(List<UUID> targets) implements AreaGuiAction {
	}

	record SetRestrictions(List<UUID> targets, String player, int flags) implements AreaGuiAction {
	}

	record Spawn(UUID target, ResourceLocation spawner, @Nullable ResourceLocation difficulty) implements AreaGuiAction {
	}

	record StopEvent(UUID event) implements AreaGuiAction {
	}

	record AddCommandGroup(UUID target, boolean enter, Vec3 pos, String command) implements AreaGuiAction {
	}

	record RemoveCommandGroup(UUID target, int group) implements AreaGuiAction {
	}

	record MoveCommandGroup(UUID target, int from, int to) implements AreaGuiAction {
	}

	record SetCommandGroupPos(UUID target, int group, Vec3 pos) implements AreaGuiAction {
	}

	record SetCommandGroupTrigger(UUID target, int group, boolean enter) implements AreaGuiAction {
	}

	record AddCommand(UUID target, int group, String command) implements AreaGuiAction {
	}

	record SetCommand(UUID target, int group, int commandIndex, String command)
			implements AreaGuiAction {
	}

	record RemoveCommand(UUID target, int group, int commandIndex) implements AreaGuiAction {
	}

	record MoveCommand(UUID target, int group, int from, int to) implements AreaGuiAction {
	}

	static boolean isCommandEdit(AreaGuiAction action) {
		return action instanceof AddCommandGroup || action instanceof RemoveCommandGroup ||
				action instanceof MoveCommandGroup || action instanceof SetCommandGroupPos ||
				action instanceof SetCommandGroupTrigger || action instanceof AddCommand ||
				action instanceof SetCommand || action instanceof RemoveCommand || action instanceof MoveCommand;
	}

	StreamCodec<RegistryFriendlyByteBuf, AreaGuiAction> STREAM_CODEC = new StreamCodec<>() {
		@Override
		public AreaGuiAction decode(RegistryFriendlyByteBuf buf) {
			int type = ByteBufCodecs.VAR_INT.decode(buf);
			return switch (type) {
				case AreaGuiCodecs.ACTION_SET_COLOR -> new SetColor(
						AreaGuiCodecs.readTargets(buf),
						ByteBufCodecs.VAR_INT.decode(buf));
				case AreaGuiCodecs.ACTION_ADD_TAG -> new AddTag(
						AreaGuiCodecs.readTargets(buf),
						AreaGuiCodecs.STRING_CODEC.decode(buf));
				case AreaGuiCodecs.ACTION_REMOVE_TAG -> new RemoveTag(
						AreaGuiCodecs.readTargets(buf),
						AreaGuiCodecs.STRING_CODEC.decode(buf));
				case AreaGuiCodecs.ACTION_UNSELECT -> new Unselect(AreaGuiCodecs.readTargets(buf));
				case AreaGuiCodecs.ACTION_SET_OUTLINE_MODE -> new SetOutlineMode(ByteBufCodecs.BOOL.decode(buf));
				case AreaGuiCodecs.ACTION_DELETE -> new Delete(AreaGuiCodecs.readTargets(buf));
				case AreaGuiCodecs.ACTION_EMPTY -> new Empty(AreaGuiCodecs.readTargets(buf));
				case AreaGuiCodecs.ACTION_PLACE -> new Place(
						AreaGuiCodecs.readTargets(buf),
						AreaGuiCodecs.IDENTIFIER_CODEC.decode(buf));
				case AreaGuiCodecs.ACTION_CLEAR_RESTRICTIONS -> new ClearRestrictions(AreaGuiCodecs.readTargets(buf));
				case AreaGuiCodecs.ACTION_SET_RESTRICTIONS -> new SetRestrictions(
						AreaGuiCodecs.readTargets(buf),
						AreaGuiCodecs.STRING_CODEC.decode(buf),
						ByteBufCodecs.VAR_INT.decode(buf));
				case AreaGuiCodecs.ACTION_SPAWN -> {
					UUID target = AreaGuiCodecs.UUID_CODEC.decode(buf);
					ResourceLocation spawner = AreaGuiCodecs.IDENTIFIER_CODEC.decode(buf);
					ResourceLocation difficulty = ByteBufCodecs.BOOL.decode(buf) ? AreaGuiCodecs.IDENTIFIER_CODEC.decode(
							buf) : null;
					yield new Spawn(target, spawner, difficulty);
				}
				case AreaGuiCodecs.ACTION_ADD_COMMAND_GROUP -> new AddCommandGroup(
						AreaGuiCodecs.UUID_CODEC.decode(buf),
						ByteBufCodecs.BOOL.decode(buf),
						new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
						AreaGuiCodecs.STRING_CODEC.decode(buf));
				case AreaGuiCodecs.ACTION_REMOVE_COMMAND_GROUP -> new RemoveCommandGroup(
						AreaGuiCodecs.UUID_CODEC.decode(buf),
						ByteBufCodecs.VAR_INT.decode(buf));
				case AreaGuiCodecs.ACTION_MOVE_COMMAND_GROUP -> new MoveCommandGroup(
						AreaGuiCodecs.UUID_CODEC.decode(buf),
						ByteBufCodecs.VAR_INT.decode(buf),
						ByteBufCodecs.VAR_INT.decode(buf));
				case AreaGuiCodecs.ACTION_SET_COMMAND_GROUP_POS -> new SetCommandGroupPos(
						AreaGuiCodecs.UUID_CODEC.decode(buf),
						ByteBufCodecs.VAR_INT.decode(buf),
						new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()));
				case AreaGuiCodecs.ACTION_SET_COMMAND_GROUP_TRIGGER -> new SetCommandGroupTrigger(
						AreaGuiCodecs.UUID_CODEC.decode(buf),
						ByteBufCodecs.VAR_INT.decode(buf),
						ByteBufCodecs.BOOL.decode(buf));
				case AreaGuiCodecs.ACTION_ADD_COMMAND -> new AddCommand(
						AreaGuiCodecs.UUID_CODEC.decode(buf),
						ByteBufCodecs.VAR_INT.decode(buf),
						AreaGuiCodecs.STRING_CODEC.decode(buf));
				case AreaGuiCodecs.ACTION_SET_COMMAND -> new SetCommand(
						AreaGuiCodecs.UUID_CODEC.decode(buf),
						ByteBufCodecs.VAR_INT.decode(buf),
						ByteBufCodecs.VAR_INT.decode(buf),
						AreaGuiCodecs.STRING_CODEC.decode(buf));
				case AreaGuiCodecs.ACTION_REMOVE_COMMAND -> new RemoveCommand(
						AreaGuiCodecs.UUID_CODEC.decode(buf),
						ByteBufCodecs.VAR_INT.decode(buf),
						ByteBufCodecs.VAR_INT.decode(buf));
				case AreaGuiCodecs.ACTION_MOVE_COMMAND -> new MoveCommand(
						AreaGuiCodecs.UUID_CODEC.decode(buf),
						ByteBufCodecs.VAR_INT.decode(buf),
						ByteBufCodecs.VAR_INT.decode(buf),
						ByteBufCodecs.VAR_INT.decode(buf));
				case AreaGuiCodecs.ACTION_SELECT -> new Select(AreaGuiCodecs.readTargets(buf));
				case AreaGuiCodecs.ACTION_STOP_EVENT -> new StopEvent(AreaGuiCodecs.UUID_CODEC.decode(buf));
				default -> throw new DecoderException("Unknown Area GUI action type: " + type);
			};
		}

		@Override
		public void encode(RegistryFriendlyByteBuf buf, AreaGuiAction action) {
			switch (action) {
				case SetColor a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_SET_COLOR);
					AreaGuiCodecs.writeTargets(buf, a.targets());
					ByteBufCodecs.VAR_INT.encode(buf, a.color());
				}
				case AddTag a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_ADD_TAG);
					AreaGuiCodecs.writeTargets(buf, a.targets());
					AreaGuiCodecs.STRING_CODEC.encode(buf, a.tag());
				}
				case RemoveTag a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_REMOVE_TAG);
					AreaGuiCodecs.writeTargets(buf, a.targets());
					AreaGuiCodecs.STRING_CODEC.encode(buf, a.tag());
				}
				case Unselect a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_UNSELECT);
					AreaGuiCodecs.writeTargets(buf, a.targets());
				}
				case Select a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_SELECT);
					AreaGuiCodecs.writeTargets(buf, a.targets());
				}
				case SetOutlineMode a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_SET_OUTLINE_MODE);
					ByteBufCodecs.BOOL.encode(buf, a.enabled());
				}
				case Delete a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_DELETE);
					AreaGuiCodecs.writeTargets(buf, a.targets());
				}
				case Empty a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_EMPTY);
					AreaGuiCodecs.writeTargets(buf, a.targets());
				}
				case Place a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_PLACE);
					AreaGuiCodecs.writeTargets(buf, a.targets());
					AreaGuiCodecs.IDENTIFIER_CODEC.encode(buf, a.program());
				}
				case ClearRestrictions a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_CLEAR_RESTRICTIONS);
					AreaGuiCodecs.writeTargets(buf, a.targets());
				}
				case SetRestrictions a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_SET_RESTRICTIONS);
					AreaGuiCodecs.writeTargets(buf, a.targets());
					AreaGuiCodecs.STRING_CODEC.encode(buf, a.player());
					ByteBufCodecs.VAR_INT.encode(buf, a.flags());
				}
				case Spawn a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_SPAWN);
					AreaGuiCodecs.UUID_CODEC.encode(buf, a.target());
					AreaGuiCodecs.IDENTIFIER_CODEC.encode(buf, a.spawner());
					boolean hasDifficulty = a.difficulty() != null;
					ByteBufCodecs.BOOL.encode(buf, hasDifficulty);
					if (hasDifficulty) {
						AreaGuiCodecs.IDENTIFIER_CODEC.encode(buf, a.difficulty());
					}
				}
				case StopEvent a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_STOP_EVENT);
					AreaGuiCodecs.UUID_CODEC.encode(buf, a.event());
				}
				case AddCommandGroup a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_ADD_COMMAND_GROUP);
					AreaGuiCodecs.UUID_CODEC.encode(buf, a.target());
					ByteBufCodecs.BOOL.encode(buf, a.enter());
					buf.writeDouble(a.pos().x);
					buf.writeDouble(a.pos().y);
					buf.writeDouble(a.pos().z);
					AreaGuiCodecs.STRING_CODEC.encode(buf, a.command());
				}
				case RemoveCommandGroup a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_REMOVE_COMMAND_GROUP);
					AreaGuiCodecs.UUID_CODEC.encode(buf, a.target());
					ByteBufCodecs.VAR_INT.encode(buf, a.group());
				}
				case MoveCommandGroup a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_MOVE_COMMAND_GROUP);
					AreaGuiCodecs.UUID_CODEC.encode(buf, a.target());
					ByteBufCodecs.VAR_INT.encode(buf, a.from());
					ByteBufCodecs.VAR_INT.encode(buf, a.to());
				}
				case SetCommandGroupPos a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_SET_COMMAND_GROUP_POS);
					AreaGuiCodecs.UUID_CODEC.encode(buf, a.target());
					ByteBufCodecs.VAR_INT.encode(buf, a.group());
					buf.writeDouble(a.pos().x);
					buf.writeDouble(a.pos().y);
					buf.writeDouble(a.pos().z);
				}
				case SetCommandGroupTrigger a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_SET_COMMAND_GROUP_TRIGGER);
					AreaGuiCodecs.UUID_CODEC.encode(buf, a.target());
					ByteBufCodecs.VAR_INT.encode(buf, a.group());
					ByteBufCodecs.BOOL.encode(buf, a.enter());
				}
				case AddCommand a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_ADD_COMMAND);
					AreaGuiCodecs.UUID_CODEC.encode(buf, a.target());
					ByteBufCodecs.VAR_INT.encode(buf, a.group());
					AreaGuiCodecs.STRING_CODEC.encode(buf, a.command());
				}
				case SetCommand a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_SET_COMMAND);
					AreaGuiCodecs.UUID_CODEC.encode(buf, a.target());
					ByteBufCodecs.VAR_INT.encode(buf, a.group());
					ByteBufCodecs.VAR_INT.encode(buf, a.commandIndex());
					AreaGuiCodecs.STRING_CODEC.encode(buf, a.command());
				}
				case RemoveCommand a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_REMOVE_COMMAND);
					AreaGuiCodecs.UUID_CODEC.encode(buf, a.target());
					ByteBufCodecs.VAR_INT.encode(buf, a.group());
					ByteBufCodecs.VAR_INT.encode(buf, a.commandIndex());
				}
				case MoveCommand a -> {
					ByteBufCodecs.VAR_INT.encode(buf, AreaGuiCodecs.ACTION_MOVE_COMMAND);
					AreaGuiCodecs.UUID_CODEC.encode(buf, a.target());
					ByteBufCodecs.VAR_INT.encode(buf, a.group());
					ByteBufCodecs.VAR_INT.encode(buf, a.from());
					ByteBufCodecs.VAR_INT.encode(buf, a.to());
				}
			}
		}
	};
}
