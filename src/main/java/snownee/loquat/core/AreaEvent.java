package snownee.loquat.core;

import java.util.stream.Stream;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.RecordBuilder;

import lombok.Getter;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.level.ServerLevel;
import snownee.loquat.LoquatRegistries;
import snownee.loquat.core.area.Area;

public abstract class AreaEvent {

	private static final Codec<AreaEvent.Type<?>> TYPE_CODEC = Codec.lazyInitialized(() -> LoquatRegistries.AREA_EVENT.byNameCodec());

	public int ticksExisted;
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

	public static MapCodec<AreaEvent> mapCodec(AreaManager manager) {
		return new MapCodec<>() {
			@Override
			public <T> Stream<T> keys(DynamicOps<T> ops) {
				return Stream.of(ops.createString("Type"), ops.createString("Area"), ops.createString("Ticks"));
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
							return Codec.INT.fieldOf("Ticks").orElse(0).decode(ops, input).map(ticks -> {
								event.ticksExisted = ticks;
								return event;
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
}
