package snownee.loquat.gui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;

import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Bounded codecs shared by the workbench messages. Every collection and string has an upper bound so a malformed
 * packet cannot allocate or read unbounded data.
 */
final class AreaGuiCodecs {
	static final int MAX_AREAS = 4096;
	static final int MAX_TARGETS = 4096;
	static final int MAX_BOXES = 4096;
	static final int MAX_TAGS = 256;
	static final int MAX_ZONES = 256;
	static final int MAX_PLAYER_RESTRICTIONS = 1024;
	static final int MAX_PLAYERS = 1024;
	static final int MAX_IDS = 1024;
	static final int MAX_EVENTS = 1024;
	static final int MAX_ARGS = 16;

	static final int ACTION_SET_COLOR = 0;
	static final int ACTION_ADD_TAG = 1;
	static final int ACTION_REMOVE_TAG = 2;
	static final int ACTION_UNSELECT = 3;
	static final int ACTION_SET_OUTLINE_MODE = 4;
	static final int ACTION_DELETE = 5;
	static final int ACTION_EMPTY = 6;
	static final int ACTION_PLACE = 7;
	static final int ACTION_CLEAR_RESTRICTIONS = 9;
	static final int ACTION_SET_RESTRICTIONS = 10;
	static final int ACTION_SPAWN = 11;
	static final int ACTION_ADD_COMMAND_GROUP = 12;
	static final int ACTION_REMOVE_COMMAND_GROUP = 13;
	static final int ACTION_MOVE_COMMAND_GROUP = 14;
	static final int ACTION_SET_COMMAND_GROUP_POS = 15;
	static final int ACTION_ADD_COMMAND = 16;
	static final int ACTION_SET_COMMAND = 17;
	static final int ACTION_REMOVE_COMMAND = 18;
	static final int ACTION_MOVE_COMMAND = 19;
	static final int ACTION_SET_COMMAND_GROUP_TRIGGER = 20;
	static final int ACTION_SELECT = 21;
	static final int ACTION_STOP_EVENT = 22;

	static final Codec<String> STRING_CODEC = of(buf -> buf.readUtf(512), (buf, value) -> buf.writeUtf(value, 512));
	static final Codec<String> KEY_CODEC = of(buf -> buf.readUtf(256), (buf, value) -> buf.writeUtf(value, 256));
	static final Codec<String> PLAYER_NAME_CODEC = of(buf -> buf.readUtf(64), (buf, value) -> buf.writeUtf(value, 64));
	static final Codec<ResourceLocation> IDENTIFIER_CODEC = of(
			buf -> new ResourceLocation(buf.readUtf(256)),
			(buf, value) -> buf.writeUtf(value.toString(), 256));
	static final Codec<UUID> UUID_CODEC = of(FriendlyByteBuf::readUUID, FriendlyByteBuf::writeUUID);
	static final Codec<AABB> BOX_CODEC = of(
			buf -> new AABB(
					buf.readDouble(),
					buf.readDouble(),
					buf.readDouble(),
					buf.readDouble(),
					buf.readDouble(),
					buf.readDouble()),
			(buf, box) -> {
				buf.writeDouble(box.minX);
				buf.writeDouble(box.minY);
				buf.writeDouble(box.minZ);
				buf.writeDouble(box.maxX);
				buf.writeDouble(box.maxY);
				buf.writeDouble(box.maxZ);
			});

	private AreaGuiCodecs() {
	}

	static <T> Codec<T> of(Function<FriendlyByteBuf, T> decoder, BiConsumer<FriendlyByteBuf, T> encoder) {
		return new Codec<>() {
			@Override
			public T decode(FriendlyByteBuf buf) {
				return decoder.apply(buf);
			}

			@Override
			public void encode(FriendlyByteBuf buf, T value) {
				encoder.accept(buf, value);
			}
		};
	}

	static Vec3 readVec3(FriendlyByteBuf buf) {
		return new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
	}

	static void writeVec3(FriendlyByteBuf buf, Vec3 pos) {
		buf.writeDouble(pos.x);
		buf.writeDouble(pos.y);
		buf.writeDouble(pos.z);
	}

	static <T> List<T> decodeList(FriendlyByteBuf buf, int max, Codec<T> codec) {
		int size = buf.readVarInt();
		if (size < 0 || size > max) {
			throw new DecoderException("Area GUI list size " + size + " is out of bounds (max " + max + ")");
		}
		List<T> list = new ArrayList<>(Math.min(size, 1024));
		for (int i = 0; i < size; i++) {
			list.add(codec.decode(buf));
		}
		return list;
	}

	static <T> void encodeList(FriendlyByteBuf buf, List<T> list, int max, Codec<T> codec) {
		if (list.size() > max) {
			throw new EncoderException("Area GUI list size " + list.size() + " exceeds limit " + max);
		}
		buf.writeVarInt(list.size());
		for (T value : list) {
			codec.encode(buf, value);
		}
	}

	static List<UUID> readTargets(FriendlyByteBuf buf) {
		return List.copyOf(decodeList(buf, MAX_TARGETS, UUID_CODEC));
	}

	static void writeTargets(FriendlyByteBuf buf, List<UUID> targets) {
		encodeList(buf, targets, MAX_TARGETS, UUID_CODEC);
	}

	static Set<String> decodeStringSet(FriendlyByteBuf buf, int max) {
		int size = buf.readVarInt();
		if (size < 0 || size > max) {
			throw new DecoderException("Area GUI set size " + size + " is out of bounds (max " + max + ")");
		}
		Set<String> set = new LinkedHashSet<>(Math.min(size, 1024));
		for (int i = 0; i < size; i++) {
			set.add(STRING_CODEC.decode(buf));
		}
		return Set.copyOf(set);
	}

	static void encodeStringSet(FriendlyByteBuf buf, Set<String> set, int max) {
		if (set.size() > max) {
			throw new EncoderException("Area GUI set size " + set.size() + " exceeds limit " + max);
		}
		buf.writeVarInt(set.size());
		for (String value : set) {
			STRING_CODEC.encode(buf, value);
		}
	}

	static Map<String, Integer> decodePlayerRestrictions(FriendlyByteBuf buf) {
		int size = buf.readVarInt();
		if (size < 0 || size > MAX_PLAYER_RESTRICTIONS) {
			throw new DecoderException("Area GUI player restriction size " + size + " is out of bounds (max " +
					MAX_PLAYER_RESTRICTIONS + ")");
		}
		Map<String, Integer> map = new LinkedHashMap<>(Math.min(size, 1024));
		for (int i = 0; i < size; i++) {
			String name = PLAYER_NAME_CODEC.decode(buf);
			int flags = buf.readVarInt();
			map.put(name, flags);
		}
		return Map.copyOf(map);
	}

	static void encodePlayerRestrictions(FriendlyByteBuf buf, Map<String, Integer> map) {
		if (map.size() > MAX_PLAYER_RESTRICTIONS) {
			throw new EncoderException("Area GUI player restriction size " + map.size() + " exceeds limit " +
					MAX_PLAYER_RESTRICTIONS);
		}
		buf.writeVarInt(map.size());
		map.forEach((name, flags) -> {
			PLAYER_NAME_CODEC.encode(buf, name);
			buf.writeVarInt(flags);
		});
	}

	interface Codec<T> {
		T decode(FriendlyByteBuf buf);

		void encode(FriendlyByteBuf buf, T value);
	}
}
