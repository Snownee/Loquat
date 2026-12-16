package snownee.loquat;

import net.minecraft.core.MappedRegistry;
import net.minecraft.resources.ResourceKey;
import net.neoforged.neoforge.registries.NewRegistryEvent;
import net.neoforged.neoforge.registries.RegistryBuilder;
import snownee.loquat.core.AreaEvent;
import snownee.loquat.core.area.Area;
import snownee.loquat.program.PlaceProgram;

public final class LoquatRegistries {

	public static final MappedRegistry<Area.Type<?>> AREA = register("area");
	public static final MappedRegistry<AreaEvent.Type<?>> AREA_EVENT = register("area_event");
	public static final MappedRegistry<PlaceProgram.Type<?>> PLACE_PROGRAM = register("place_program");

	public static void init(NewRegistryEvent event) {
		event.register(AREA);
		event.register(AREA_EVENT);
		event.register(PLACE_PROGRAM);
	}

	@SuppressWarnings("unchecked")
	private static <T> MappedRegistry<T> register(String name) {
		return (MappedRegistry<T>) new RegistryBuilder<>(ResourceKey.<T>createRegistryKey(Loquat.id(name))).sync(true).create();
	}

}
