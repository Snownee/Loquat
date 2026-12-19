package snownee.loquat.core.area;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;

/**
 * A group of commands sharing one execution position and one trigger (entering or leaving an area).
 * Positions are absolute world coordinates in the area's dimension and are transformed together with the area.
 */
public record AreaCommandGroup(Vec3 pos, List<String> commands, boolean enter) {
	public static final Codec<Vec3> POS_CODEC = boundedList(Codec.DOUBLE, 3, 3).flatXmap(
			list -> {
				Vec3 pos = new Vec3(list.get(0), list.get(1), list.get(2));
				return isFinite(pos) ?
						DataResult.success(pos) :
						DataResult.error(() -> "Position must be three finite numbers");
			},
			pos -> isFinite(pos) ?
					DataResult.success(List.of(pos.x, pos.y, pos.z)) :
					DataResult.error(() -> "Position must be three finite numbers"));
	public static final Codec<String> COMMAND_CODEC = Codec.STRING.flatXmap(
			command -> command.length() <= AreaCommandConfig.MAX_COMMAND_LENGTH ?
					DataResult.success(command) :
					DataResult.error(() -> "Command is longer than " + AreaCommandConfig.MAX_COMMAND_LENGTH + " characters"),
			command -> command.length() <= AreaCommandConfig.MAX_COMMAND_LENGTH ?
					DataResult.success(command) :
					DataResult.error(() -> "Command is longer than " + AreaCommandConfig.MAX_COMMAND_LENGTH + " characters"));
	public static final Codec<AreaCommandGroup> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			POS_CODEC.fieldOf("Pos").forGetter(AreaCommandGroup::pos),
			boundedList(COMMAND_CODEC, 0, AreaCommandConfig.MAX_COMMANDS).fieldOf("Commands").forGetter(AreaCommandGroup::commands),
			Codec.BOOL.optionalFieldOf("Enter", true).forGetter(AreaCommandGroup::enter)
	).apply(instance, AreaCommandGroup::new));

	public static void write(FriendlyByteBuf buf, AreaCommandGroup group) {
		buf.writeDouble(group.pos().x);
		buf.writeDouble(group.pos().y);
		buf.writeDouble(group.pos().z);
		buf.writeVarInt(group.commands().size());
		for (String command : group.commands()) {
			buf.writeUtf(command, AreaCommandConfig.MAX_COMMAND_LENGTH);
		}
		buf.writeBoolean(group.enter());
	}

	public static AreaCommandGroup read(FriendlyByteBuf buf) {
		double x = buf.readDouble();
		double y = buf.readDouble();
		double z = buf.readDouble();
		int size = buf.readVarInt();
		if (size < 0 || size > AreaCommandConfig.MAX_COMMANDS) {
			throw new DecoderException("Command group size " + size + " is out of bounds");
		}
		List<String> commands = new ArrayList<>(size);
		for (int i = 0; i < size; i++) {
			commands.add(buf.readUtf(AreaCommandConfig.MAX_COMMAND_LENGTH));
		}
		boolean enter = buf.readBoolean();
		return new AreaCommandGroup(new Vec3(x, y, z), commands, enter);
	}

	static <T> Codec<List<T>> boundedList(Codec<T> codec, int min, int max) {
		return codec.listOf().flatXmap(
				list -> checkListSize(list, min, max),
				list -> checkListSize(list, min, max));
	}

	private static <T> DataResult<List<T>> checkListSize(List<T> list, int min, int max) {
		if (list.size() < min || list.size() > max) {
			return DataResult.error(() -> "List size " + list.size() + " is out of bounds (" + min + ".." + max + ")");
		}
		return DataResult.success(list);
	}

	public AreaCommandGroup {
		Objects.requireNonNull(pos, "pos");
		commands = List.copyOf(commands);
	}

	public AreaCommandGroup withPos(Vec3 newPos) {
		return new AreaCommandGroup(newPos, commands, enter);
	}

	public AreaCommandGroup withCommands(List<String> newCommands) {
		return new AreaCommandGroup(pos, newCommands, enter);
	}

	public AreaCommandGroup withEnter(boolean newEnter) {
		return new AreaCommandGroup(pos, commands, newEnter);
	}

	private static boolean isFinite(Vec3 pos) {
		return Double.isFinite(pos.x) && Double.isFinite(pos.y) && Double.isFinite(pos.z);
	}
}
