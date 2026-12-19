package snownee.loquat.gui;

import java.util.List;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import net.minecraft.network.FriendlyByteBuf;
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

	static AreaGuiAction read(FriendlyByteBuf buf) {
		int type = buf.readVarInt();
		return switch (type) {
			case AreaGuiCodecs.ACTION_SET_COLOR -> new SetColor(
					AreaGuiCodecs.readTargets(buf),
					buf.readVarInt());
			case AreaGuiCodecs.ACTION_ADD_TAG -> new AddTag(
					AreaGuiCodecs.readTargets(buf),
					AreaGuiCodecs.STRING_CODEC.decode(buf));
			case AreaGuiCodecs.ACTION_REMOVE_TAG -> new RemoveTag(
					AreaGuiCodecs.readTargets(buf),
					AreaGuiCodecs.STRING_CODEC.decode(buf));
			case AreaGuiCodecs.ACTION_UNSELECT -> new Unselect(AreaGuiCodecs.readTargets(buf));
			case AreaGuiCodecs.ACTION_SET_OUTLINE_MODE -> new SetOutlineMode(buf.readBoolean());
			case AreaGuiCodecs.ACTION_DELETE -> new Delete(AreaGuiCodecs.readTargets(buf));
			case AreaGuiCodecs.ACTION_EMPTY -> new Empty(AreaGuiCodecs.readTargets(buf));
			case AreaGuiCodecs.ACTION_PLACE -> new Place(
					AreaGuiCodecs.readTargets(buf),
					AreaGuiCodecs.IDENTIFIER_CODEC.decode(buf));
			case AreaGuiCodecs.ACTION_CLEAR_RESTRICTIONS -> new ClearRestrictions(AreaGuiCodecs.readTargets(buf));
			case AreaGuiCodecs.ACTION_SET_RESTRICTIONS -> new SetRestrictions(
					AreaGuiCodecs.readTargets(buf),
					AreaGuiCodecs.STRING_CODEC.decode(buf),
					buf.readVarInt());
			case AreaGuiCodecs.ACTION_SPAWN -> {
				UUID target = AreaGuiCodecs.UUID_CODEC.decode(buf);
				ResourceLocation spawner = AreaGuiCodecs.IDENTIFIER_CODEC.decode(buf);
				ResourceLocation difficulty = buf.readBoolean() ? AreaGuiCodecs.IDENTIFIER_CODEC.decode(buf) : null;
				yield new Spawn(target, spawner, difficulty);
			}
			case AreaGuiCodecs.ACTION_ADD_COMMAND_GROUP -> new AddCommandGroup(
					AreaGuiCodecs.UUID_CODEC.decode(buf),
					buf.readBoolean(),
					AreaGuiCodecs.readVec3(buf),
					AreaGuiCodecs.STRING_CODEC.decode(buf));
			case AreaGuiCodecs.ACTION_REMOVE_COMMAND_GROUP -> new RemoveCommandGroup(
					AreaGuiCodecs.UUID_CODEC.decode(buf),
					buf.readVarInt());
			case AreaGuiCodecs.ACTION_MOVE_COMMAND_GROUP -> new MoveCommandGroup(
					AreaGuiCodecs.UUID_CODEC.decode(buf),
					buf.readVarInt(),
					buf.readVarInt());
			case AreaGuiCodecs.ACTION_SET_COMMAND_GROUP_POS -> new SetCommandGroupPos(
					AreaGuiCodecs.UUID_CODEC.decode(buf),
					buf.readVarInt(),
					AreaGuiCodecs.readVec3(buf));
			case AreaGuiCodecs.ACTION_SET_COMMAND_GROUP_TRIGGER -> new SetCommandGroupTrigger(
					AreaGuiCodecs.UUID_CODEC.decode(buf),
					buf.readVarInt(),
					buf.readBoolean());
			case AreaGuiCodecs.ACTION_ADD_COMMAND -> new AddCommand(
					AreaGuiCodecs.UUID_CODEC.decode(buf),
					buf.readVarInt(),
					AreaGuiCodecs.STRING_CODEC.decode(buf));
			case AreaGuiCodecs.ACTION_SET_COMMAND -> new SetCommand(
					AreaGuiCodecs.UUID_CODEC.decode(buf),
					buf.readVarInt(),
					buf.readVarInt(),
					AreaGuiCodecs.STRING_CODEC.decode(buf));
			case AreaGuiCodecs.ACTION_REMOVE_COMMAND -> new RemoveCommand(
					AreaGuiCodecs.UUID_CODEC.decode(buf),
					buf.readVarInt(),
					buf.readVarInt());
			case AreaGuiCodecs.ACTION_MOVE_COMMAND -> new MoveCommand(
					AreaGuiCodecs.UUID_CODEC.decode(buf),
					buf.readVarInt(),
					buf.readVarInt(),
					buf.readVarInt());
			case AreaGuiCodecs.ACTION_SELECT -> new Select(AreaGuiCodecs.readTargets(buf));
			case AreaGuiCodecs.ACTION_STOP_EVENT -> new StopEvent(AreaGuiCodecs.UUID_CODEC.decode(buf));
			default -> throw new DecoderException("Unknown Area GUI action type: " + type);
		};
	}

	static void write(FriendlyByteBuf buf, AreaGuiAction action) {
		if (action instanceof SetColor a) {
			buf.writeVarInt(AreaGuiCodecs.ACTION_SET_COLOR);
			AreaGuiCodecs.writeTargets(buf, a.targets());
			buf.writeVarInt(a.color());
		} else if (action instanceof AddTag a) {
			buf.writeVarInt(AreaGuiCodecs.ACTION_ADD_TAG);
			AreaGuiCodecs.writeTargets(buf, a.targets());
			AreaGuiCodecs.STRING_CODEC.encode(buf, a.tag());
		} else if (action instanceof RemoveTag a) {
			buf.writeVarInt(AreaGuiCodecs.ACTION_REMOVE_TAG);
			AreaGuiCodecs.writeTargets(buf, a.targets());
			AreaGuiCodecs.STRING_CODEC.encode(buf, a.tag());
		} else if (action instanceof Unselect a) {
			buf.writeVarInt(AreaGuiCodecs.ACTION_UNSELECT);
			AreaGuiCodecs.writeTargets(buf, a.targets());
		} else if (action instanceof Select a) {
			buf.writeVarInt(AreaGuiCodecs.ACTION_SELECT);
			AreaGuiCodecs.writeTargets(buf, a.targets());
		} else if (action instanceof SetOutlineMode a) {
			buf.writeVarInt(AreaGuiCodecs.ACTION_SET_OUTLINE_MODE);
			buf.writeBoolean(a.enabled());
		} else if (action instanceof Delete a) {
			buf.writeVarInt(AreaGuiCodecs.ACTION_DELETE);
			AreaGuiCodecs.writeTargets(buf, a.targets());
		} else if (action instanceof Empty a) {
			buf.writeVarInt(AreaGuiCodecs.ACTION_EMPTY);
			AreaGuiCodecs.writeTargets(buf, a.targets());
		} else if (action instanceof Place a) {
			buf.writeVarInt(AreaGuiCodecs.ACTION_PLACE);
			AreaGuiCodecs.writeTargets(buf, a.targets());
			AreaGuiCodecs.IDENTIFIER_CODEC.encode(buf, a.program());
		} else if (action instanceof ClearRestrictions a) {
			buf.writeVarInt(AreaGuiCodecs.ACTION_CLEAR_RESTRICTIONS);
			AreaGuiCodecs.writeTargets(buf, a.targets());
		} else if (action instanceof SetRestrictions a) {
			buf.writeVarInt(AreaGuiCodecs.ACTION_SET_RESTRICTIONS);
			AreaGuiCodecs.writeTargets(buf, a.targets());
			AreaGuiCodecs.STRING_CODEC.encode(buf, a.player());
			buf.writeVarInt(a.flags());
		} else if (action instanceof Spawn a) {
			buf.writeVarInt(AreaGuiCodecs.ACTION_SPAWN);
			AreaGuiCodecs.UUID_CODEC.encode(buf, a.target());
			AreaGuiCodecs.IDENTIFIER_CODEC.encode(buf, a.spawner());
			boolean hasDifficulty = a.difficulty() != null;
			buf.writeBoolean(hasDifficulty);
			if (hasDifficulty) {
				AreaGuiCodecs.IDENTIFIER_CODEC.encode(buf, a.difficulty());
			}
		} else if (action instanceof StopEvent a) {
			buf.writeVarInt(AreaGuiCodecs.ACTION_STOP_EVENT);
			AreaGuiCodecs.UUID_CODEC.encode(buf, a.event());
		} else if (action instanceof AddCommandGroup a) {
			buf.writeVarInt(AreaGuiCodecs.ACTION_ADD_COMMAND_GROUP);
			AreaGuiCodecs.UUID_CODEC.encode(buf, a.target());
			buf.writeBoolean(a.enter());
			AreaGuiCodecs.writeVec3(buf, a.pos());
			AreaGuiCodecs.STRING_CODEC.encode(buf, a.command());
		} else if (action instanceof RemoveCommandGroup a) {
			buf.writeVarInt(AreaGuiCodecs.ACTION_REMOVE_COMMAND_GROUP);
			AreaGuiCodecs.UUID_CODEC.encode(buf, a.target());
			buf.writeVarInt(a.group());
		} else if (action instanceof MoveCommandGroup a) {
			buf.writeVarInt(AreaGuiCodecs.ACTION_MOVE_COMMAND_GROUP);
			AreaGuiCodecs.UUID_CODEC.encode(buf, a.target());
			buf.writeVarInt(a.from());
			buf.writeVarInt(a.to());
		} else if (action instanceof SetCommandGroupPos a) {
			buf.writeVarInt(AreaGuiCodecs.ACTION_SET_COMMAND_GROUP_POS);
			AreaGuiCodecs.UUID_CODEC.encode(buf, a.target());
			buf.writeVarInt(a.group());
			AreaGuiCodecs.writeVec3(buf, a.pos());
		} else if (action instanceof SetCommandGroupTrigger a) {
			buf.writeVarInt(AreaGuiCodecs.ACTION_SET_COMMAND_GROUP_TRIGGER);
			AreaGuiCodecs.UUID_CODEC.encode(buf, a.target());
			buf.writeVarInt(a.group());
			buf.writeBoolean(a.enter());
		} else if (action instanceof AddCommand a) {
			buf.writeVarInt(AreaGuiCodecs.ACTION_ADD_COMMAND);
			AreaGuiCodecs.UUID_CODEC.encode(buf, a.target());
			buf.writeVarInt(a.group());
			AreaGuiCodecs.STRING_CODEC.encode(buf, a.command());
		} else if (action instanceof SetCommand a) {
			buf.writeVarInt(AreaGuiCodecs.ACTION_SET_COMMAND);
			AreaGuiCodecs.UUID_CODEC.encode(buf, a.target());
			buf.writeVarInt(a.group());
			buf.writeVarInt(a.commandIndex());
			AreaGuiCodecs.STRING_CODEC.encode(buf, a.command());
		} else if (action instanceof RemoveCommand a) {
			buf.writeVarInt(AreaGuiCodecs.ACTION_REMOVE_COMMAND);
			AreaGuiCodecs.UUID_CODEC.encode(buf, a.target());
			buf.writeVarInt(a.group());
			buf.writeVarInt(a.commandIndex());
		} else if (action instanceof MoveCommand a) {
			buf.writeVarInt(AreaGuiCodecs.ACTION_MOVE_COMMAND);
			AreaGuiCodecs.UUID_CODEC.encode(buf, a.target());
			buf.writeVarInt(a.group());
			buf.writeVarInt(a.from());
			buf.writeVarInt(a.to());
		} else {
			throw new EncoderException("Unknown Area GUI action: " + action);
		}
	}
}
