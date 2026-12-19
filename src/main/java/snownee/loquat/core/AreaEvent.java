package snownee.loquat.core;

import java.util.UUID;
import java.util.Objects;
import java.util.stream.Stream;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.RecordBuilder;

import org.jetbrains.annotations.Nullable;

import lombok.Getter;
import lombok.Setter;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import snownee.loquat.LoquatRegistries;
import snownee.loquat.core.area.Area;

public abstract class AreaEvent {

	public static final int DEFAULT_EXPIRE_TICKS = 5 * 60 * 20;
	private static final Codec<AreaEvent.Type<?>> TYPE_CODEC = ResourceLocation.CODEC.comapFlatMap(
			id -> {
				AreaEvent.Type<?> type = LoquatRegistries.AREA_EVENT.get(id);
				return type == null ?
						DataResult.error(() -> "Unknown area event type: " + id) :
						DataResult.success(type);
			},
			type -> Objects.requireNonNull(LoquatRegistries.AREA_EVENT.getKey(type), "Unregistered area event type"));

	@Getter
	private final UUID id = UUID.randomUUID();
	public int ticksExisted;
	@Getter
	@Setter
	private int expireTicks = DEFAULT_EXPIRE_TICKS;
	@Getter
	private int ticksWithoutPlayers;
	@Getter
	@Nullable
	private RemoveReason removeReason;
	@Getter
	protected boolean isFinished;
	@Getter
	protected final Area area;

	protected AreaEvent(Area area) {
		this.area = area;
	}

	public abstract void tick(ServerLevel world);

	public abstract Type<?> getType();

	public void onRemoved() {
	}

	/**
	 * Advances the idle timer. Expiration is disabled when {@link #getExpireTicks()} is not positive.
	 *
	 * @return whether the event has just become expired and must be removed
	 */
	boolean tickExpiration(boolean hasNearbyPlayer) {
		if (expireTicks <= 0) {
			ticksWithoutPlayers = 0;
			return false;
		}
		if (hasNearbyPlayer) {
			ticksWithoutPlayers = 0;
			return false;
		}
		if (ticksWithoutPlayers < expireTicks) {
			ticksWithoutPlayers++;
		}
		return ticksWithoutPlayers >= expireTicks;
	}

	void markRemoved(RemoveReason reason) {
		removeReason = reason;
	}

	public static MapCodec<AreaEvent> mapCodec(AreaManager manager) {
		return new MapCodec<>() {
			@Override
			public <T> Stream<T> keys(DynamicOps<T> ops) {
				return Stream.of(
						ops.createString("Type"),
						ops.createString("Area"),
						ops.createString("Ticks"),
						ops.createString("ExpireTicks"),
						ops.createString("TicksWithoutPlayers"));
			}

			@Override
			public <T> DataResult<AreaEvent> decode(DynamicOps<T> ops, MapLike<T> input) {
				return TYPE_CODEC.fieldOf("Type").decode(ops, input).flatMap(type -> {
					return UUIDUtil.CODEC.fieldOf("Area").decode(ops, input).flatMap(uuid -> {
						Area area = manager.get(uuid);
						if (area == null) {
							return DataResult.error(() -> "Area not found: " + uuid);
						}
						return decodeTyped(type, area, ops, input).flatMap(event -> {
							return Codec.INT.fieldOf("Ticks").orElse(0).decode(ops, input).flatMap(ticks -> {
								return Codec.INT.optionalFieldOf("ExpireTicks", DEFAULT_EXPIRE_TICKS)
										.decode(ops, input)
										.flatMap(expireTicks -> {
											return Codec.INT.optionalFieldOf("TicksWithoutPlayers", 0)
													.decode(ops, input)
													.map(ticksWithoutPlayers -> {
														event.ticksExisted = ticks;
														event.expireTicks = expireTicks;
														event.ticksWithoutPlayers = ticksWithoutPlayers;
														return event;
													});
										});
							});
						});
					});
				});
			}

			@Override
			public <T> RecordBuilder<T> encode(AreaEvent input, DynamicOps<T> ops, RecordBuilder<T> prefix) {
				AreaEvent.Type<?> type = input.getType();
				RecordBuilder<T> builder = encodeTyped(type, input, ops, prefix);
				builder = UUIDUtil.CODEC.fieldOf("Area").encode(input.getArea().getUuid(), ops, builder);
				builder = Codec.INT.fieldOf("Ticks").encode(input.ticksExisted, ops, builder);
				builder = Codec.INT.fieldOf("ExpireTicks").encode(input.expireTicks, ops, builder);
				builder = Codec.INT.fieldOf("TicksWithoutPlayers").encode(input.ticksWithoutPlayers, ops, builder);
				builder = TYPE_CODEC.fieldOf("Type").encode(type, ops, builder);
				return builder;
			}
		};
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	private static <T> DataResult<AreaEvent> decodeTyped(
			AreaEvent.Type<?> type,
			Area area,
			DynamicOps<T> ops,
			MapLike<T> input) {
		return ((MapCodec<AreaEvent>) (MapCodec) type.codec(area)).decode(ops, input);
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	private static <T> RecordBuilder<T> encodeTyped(
			AreaEvent.Type<?> type,
			AreaEvent event,
			DynamicOps<T> ops,
			RecordBuilder<T> prefix) {
		return ((MapCodec<AreaEvent>) (MapCodec) type.codec(event.getArea())).encode(event, ops, prefix);
	}

	public static abstract class Type<T extends AreaEvent> {
		public abstract MapCodec<T> codec(Area area);
	}

	public enum RemoveReason {
		FINISHED,
		EXPIRED,
		CLEARED,
		STOPPED,
		AREA_REMOVED,
		ERROR
	}
}
