package snownee.loquat.core.area;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * Command groups attached to an area in a single ordered list. Each group carries its own trigger
 * ({@code enter} or {@code leave}). The old split Enter/Leave representation is still readable.
 */
public record AreaCommandConfig(List<AreaCommandGroup> groups) {
	public static final int MAX_GROUPS_PER_TRIGGER = 16;
	public static final int MAX_TOTAL_GROUPS = MAX_GROUPS_PER_TRIGGER * 2;
	public static final int MAX_COMMANDS = 32;
	public static final int MAX_COMMAND_LENGTH = 256;
	public static final AreaCommandConfig EMPTY = new AreaCommandConfig(List.of());
	private static final Codec<AreaCommandGroup> LEGACY_GROUP_CODEC = RecordCodecBuilder.create(instance -> instance.group(
			AreaCommandGroup.POS_CODEC.fieldOf("Pos").forGetter(AreaCommandGroup::pos),
			AreaCommandGroup.COMMAND_CODEC.listOf(0, MAX_COMMANDS).fieldOf("Commands").forGetter(AreaCommandGroup::commands)
	).apply(instance, (pos, commands) -> new AreaCommandGroup(pos, commands, true)));
	private record Data(List<AreaCommandGroup> groups, List<AreaCommandGroup> enter, List<AreaCommandGroup> leave) {
	}
	private static final MapCodec<Data> DATA_MAP_CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
			AreaCommandGroup.CODEC.listOf(0, MAX_TOTAL_GROUPS).optionalFieldOf("Groups", List.of()).forGetter(Data::groups),
			LEGACY_GROUP_CODEC.listOf(0, MAX_GROUPS_PER_TRIGGER).optionalFieldOf("Enter", List.of()).forGetter(Data::enter),
			LEGACY_GROUP_CODEC.listOf(0, MAX_GROUPS_PER_TRIGGER).optionalFieldOf("Leave", List.of()).forGetter(Data::leave)
	).apply(instance, Data::new));
	public static final Codec<AreaCommandConfig> CODEC = DATA_MAP_CODEC.codec().xmap(
			AreaCommandConfig::fromData,
			config -> new Data(config.groups(), List.of(), List.of()));
	public static final StreamCodec<ByteBuf, AreaCommandConfig> STREAM_CODEC = new StreamCodec<>() {
		@Override
		public AreaCommandConfig decode(ByteBuf buf) {
			int size = ByteBufCodecs.VAR_INT.decode(buf);
			if (size < 0 || size > MAX_TOTAL_GROUPS) {
				throw new DecoderException("Command group list size " + size + " is out of bounds");
			}
			List<AreaCommandGroup> groups = new ArrayList<>(size);
			for (int i = 0; i < size; i++) {
				groups.add(AreaCommandGroup.STREAM_CODEC.decode(buf));
			}
			return new AreaCommandConfig(groups);
		}

		@Override
		public void encode(ByteBuf buf, AreaCommandConfig config) {
			if (config.groups().size() > MAX_TOTAL_GROUPS) {
				throw new DecoderException("Command group list size " + config.groups().size() + " is out of bounds");
			}
			ByteBufCodecs.VAR_INT.encode(buf, config.groups().size());
			for (AreaCommandGroup group : config.groups()) {
				AreaCommandGroup.STREAM_CODEC.encode(buf, group);
			}
		}
	};

	public AreaCommandConfig {
		Objects.requireNonNull(groups, "groups");
		groups = List.copyOf(groups);
	}

	private static AreaCommandConfig fromData(Data data) {
		if (!data.groups().isEmpty()) {
			return new AreaCommandConfig(data.groups());
		}
		if (data.enter().isEmpty() && data.leave().isEmpty()) {
			return EMPTY;
		}
		List<AreaCommandGroup> groups = new ArrayList<>(data.enter().size() + data.leave().size());
		data.enter().forEach(group -> groups.add(group.withEnter(true)));
		data.leave().forEach(group -> groups.add(group.withEnter(false)));
		return new AreaCommandConfig(groups);
	}

	public List<AreaCommandGroup> groups(boolean enterTrigger) {
		return groups.stream().filter(group -> group.enter() == enterTrigger).toList();
	}

	public int count(boolean enterTrigger) {
		int count = 0;
		for (AreaCommandGroup group : groups) {
			if (group.enter() == enterTrigger) {
				count++;
			}
		}
		return count;
	}

	public boolean isEmpty() {
		return groups.isEmpty();
	}
}
