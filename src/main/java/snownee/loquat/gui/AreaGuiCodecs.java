package snownee.loquat.gui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import snownee.loquat.util.AABBSerializer;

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

	static final StreamCodec<ByteBuf, String> STRING_CODEC = ByteBufCodecs.stringUtf8(512);
	static final StreamCodec<ByteBuf, String> KEY_CODEC = ByteBufCodecs.stringUtf8(256);
	static final StreamCodec<ByteBuf, String> PLAYER_NAME_CODEC = ByteBufCodecs.stringUtf8(64);
	static final StreamCodec<ByteBuf, ResourceLocation> IDENTIFIER_CODEC = ByteBufCodecs.stringUtf8(256)
			.map(ResourceLocation::parse, ResourceLocation::toString);
	static final StreamCodec<ByteBuf, UUID> UUID_CODEC = UUIDUtil.STREAM_CODEC;
	static final StreamCodec<ByteBuf, AABB> BOX_CODEC = AABBSerializer.STREAM_CODEC;

	private AreaGuiCodecs() {
	}

	static <T> List<T> decodeList(
			RegistryFriendlyByteBuf buf,
			int max,
			StreamCodec<? super RegistryFriendlyByteBuf, T> codec) {
		int size = ByteBufCodecs.VAR_INT.decode(buf);
		if (size < 0 || size > max) {
			throw new DecoderException("Area GUI list size " + size + " is out of bounds (max " + max + ")");
		}
		List<T> list = new ArrayList<>(Math.min(size, 1024));
		for (int i = 0; i < size; i++) {
			list.add(codec.decode(buf));
		}
		return list;
	}

	static <T> void encodeList(
			RegistryFriendlyByteBuf buf,
			List<T> list,
			int max,
			StreamCodec<? super RegistryFriendlyByteBuf, T> codec) {
		if (list.size() > max) {
			throw new EncoderException("Area GUI list size " + list.size() + " exceeds limit " + max);
		}
		ByteBufCodecs.VAR_INT.encode(buf, list.size());
		for (T value : list) {
			codec.encode(buf, value);
		}
	}

	static List<UUID> readTargets(RegistryFriendlyByteBuf buf) {
		return List.copyOf(decodeList(buf, MAX_TARGETS, UUID_CODEC));
	}

	static void writeTargets(RegistryFriendlyByteBuf buf, List<UUID> targets) {
		encodeList(buf, targets, MAX_TARGETS, UUID_CODEC);
	}

	static Set<String> decodeStringSet(RegistryFriendlyByteBuf buf, int max) {
		int size = ByteBufCodecs.VAR_INT.decode(buf);
		if (size < 0 || size > max) {
			throw new DecoderException("Area GUI set size " + size + " is out of bounds (max " + max + ")");
		}
		Set<String> set = new LinkedHashSet<>(Math.min(size, 1024));
		for (int i = 0; i < size; i++) {
			set.add(STRING_CODEC.decode(buf));
		}
		return Set.copyOf(set);
	}

	static void encodeStringSet(RegistryFriendlyByteBuf buf, Set<String> set, int max) {
		if (set.size() > max) {
			throw new EncoderException("Area GUI set size " + set.size() + " exceeds limit " + max);
		}
		ByteBufCodecs.VAR_INT.encode(buf, set.size());
		for (String value : set) {
			STRING_CODEC.encode(buf, value);
		}
	}

	static Map<String, Integer> decodePlayerRestrictions(RegistryFriendlyByteBuf buf) {
		int size = ByteBufCodecs.VAR_INT.decode(buf);
		if (size < 0 || size > MAX_PLAYER_RESTRICTIONS) {
			throw new DecoderException("Area GUI player restriction size " + size + " is out of bounds (max " +
					MAX_PLAYER_RESTRICTIONS + ")");
		}
		Map<String, Integer> map = new LinkedHashMap<>(Math.min(size, 1024));
		for (int i = 0; i < size; i++) {
			String name = PLAYER_NAME_CODEC.decode(buf);
			int flags = ByteBufCodecs.VAR_INT.decode(buf);
			map.put(name, flags);
		}
		return Map.copyOf(map);
	}

	static void encodePlayerRestrictions(RegistryFriendlyByteBuf buf, Map<String, Integer> map) {
		if (map.size() > MAX_PLAYER_RESTRICTIONS) {
			throw new EncoderException("Area GUI player restriction size " + map.size() + " exceeds limit " +
					MAX_PLAYER_RESTRICTIONS);
		}
		ByteBufCodecs.VAR_INT.encode(buf, map.size());
		map.forEach((name, flags) -> {
			PLAYER_NAME_CODEC.encode(buf, name);
			ByteBufCodecs.VAR_INT.encode(buf, flags);
		});
	}
}
