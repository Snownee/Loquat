package snownee.loquat.core;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import it.unimi.dsi.fastutil.objects.Object2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import lombok.Getter;
import lombok.Setter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import snownee.loquat.client.LoquatClient;
import snownee.loquat.core.area.Area;
import snownee.loquat.duck.LoquatServerPlayer;

public class RestrictInstance {

	@Nullable
	@Setter
	private RestrictInstance fallback;
	@Nullable
	@Getter
	private Object2IntMap<Area> rules;

	public static RestrictInstance of(Player player) {
		if (player instanceof LoquatServerPlayer) {
			return ((LoquatServerPlayer) player).loquat$getRestrictionInstance();
		} else if (player.level().isClientSide()) {
			return LoquatClient.get().restrictionOf(player);
		}
		throw new IllegalArgumentException("Unknown player type: " + player);
	}

	public static RestrictInstance of(ServerLevel level, String player) {
		var manager = AreaManager.of(level);
		if (player.equals("*")) {
			return manager.getFallbackRestriction();
		}
		return manager.getOrCreateRestrictInstance(player);
	}

	public void restrict(Area area, RestrictBehavior behavior, boolean restricted) {
		if (rules == null) {
			rules = new Object2IntLinkedOpenHashMap<>();
		}
		rules.computeInt(area, (k, v) -> {
			int flags = v == null ? 0 : v;
			if (restricted) {
				flags |= 1 << behavior.ordinal();
			} else {
				flags &= ~(1 << behavior.ordinal());
			}
			return flags == 0 ? null : flags;
		});
	}

	private int getFlags(Area area) {
		if (rules == null || !rules.containsKey(area)) {
			return fallback == null ? 0 : fallback.getFlags(area);
		}
		return rules.getInt(area);
	}

	public boolean isRestricted(Area area, RestrictBehavior behavior) {
		return (getFlags(area) & (1 << behavior.ordinal())) != 0;
	}

	public boolean isRestricted(BlockPos pos, RestrictBehavior behavior) {
		return areaStream().anyMatch(area -> {
			return isRestricted(area, behavior) && area.contains(pos);
		});
	}

	public List<Rule> rulesToSerialize() {
		if (rules == null || rules.isEmpty()) {
			return List.of();
		}
		List<Rule> list = new ArrayList<>(rules.size());
		rules.forEach((area, flags) -> list.add(new Rule(area.getUuid(), flags)));
		return list;
	}

	public void applyRules(List<Rule> list, AreaManager manager) {
		if (rules == null) {
			rules = new Object2IntOpenHashMap<>(list.size());
		} else {
			rules.clear();
		}
		for (Rule rule : list) {
			Area area = manager.get(rule.uuid());
			if (area != null) {
				rules.put(area, rule.flags());
			}
		}
	}

	public Stream<Area> areaStream() {
		return Stream.concat(
				rules == null ? Stream.empty() : rules.keySet().stream(),
				fallback == null || fallback.rules == null ? Stream.empty() : fallback.rules.keySet().stream()).distinct();
	}

	public void forEachRules(BiConsumer<Area, Integer> consumer) {
		areaStream().forEach(area -> {
			consumer.accept(area, getFlags(area));
		});
	}

	public void resetForClient() {
		if (rules == null) {
			rules = new Object2IntLinkedOpenHashMap<>();
		} else {
			rules.clear();
		}
	}

	public boolean removeArea(Area area) {
		if (rules == null) {
			return false;
		}
		return rules.removeInt(area) != 0;
	}

	public boolean isEmpty() {
		return (rules == null || rules.isEmpty()) && (fallback == null || fallback.isEmpty());
	}

	public enum RestrictBehavior {
		ENTER("enter"),
		EXIT("exit"),
		DESTROY("destroy"),
		PLACE("place"),
		;

		public static final RestrictBehavior[] VALUES = values();
		public final String name;

		RestrictBehavior(String name) {
			this.name = name;
		}

		public MutableComponent getDisplayName() {
			return Component.translatable("loquat.restrict.behavior." + name);
		}

		public MutableComponent getNotificationMessage() {
			return Component.translatable("loquat.restrict.behavior." + name + ".notification");
		}
	}

	public record Rule(UUID uuid, int flags) {
		public static final Codec<Rule> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				UUIDUtil.CODEC.fieldOf("UUID").forGetter(Rule::uuid),
				Codec.INT.fieldOf("Flags").orElse(0).forGetter(Rule::flags)
		).apply(instance, Rule::new));
		public static final Codec<List<Rule>> LIST_CODEC = CODEC.listOf();
	}
}
