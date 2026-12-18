package snownee.loquat.util;

import java.lang.reflect.Type;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

import org.jetbrains.annotations.Nullable;

import com.google.common.collect.Maps;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializationContext;
import com.google.gson.JsonSerializer;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.util.profiling.ProfilerFiller;
import snownee.kiwi.loader.Platform;
import snownee.kiwi.util.KUtil;
import snownee.loquat.Loquat;
import snownee.loquat.spawner.Difficulty;
import snownee.lychee.util.json.JsonFragmentManager;

public class LoquatDataLoader<T> extends SimpleJsonResourceReloadListener<JsonElement> {
	public static final Gson GSON;

	static {
		GsonBuilder gsonBuilder = new GsonBuilder()
				.setPrettyPrinting()
				.disableHtmlEscaping()
				.setLenient()
				.registerTypeAdapter(Identifier.class, (JsonSerializer<Identifier>) (src, type, ctx) -> new JsonPrimitive(src.toString()))
				.registerTypeAdapter(Identifier.class, (JsonDeserializer<Identifier>) (json, type, ctx) -> Identifier.parse(json.getAsString()))
				.registerTypeAdapter(Difficulty.Provider.class, new Difficulty.DifficultyProviderSerializer());
		GSON = gsonBuilder.create();
	}

	private final Map<Identifier, T> objects = Maps.newHashMap();
	private final Identifier id;
	public final SuggestionProvider<CommandSourceStack> suggestionProvider;
	private final Function<JsonElement, @Nullable T> parser;
	public boolean supportsFragment;

	public LoquatDataLoader(Identifier id, String dir, Function<JsonElement, @Nullable T> parser) {
		super(ExtraCodecs.JSON, FileToIdConverter.json(dir));
		this.id = id;
		suggestionProvider = FallbackSuggestionProvider.register(id, this::suggest);
		this.parser = parser;
		if (Platform.isPhysicalClient()) {
			ClientProxy.registerDisconnectListener(this::clear);
		}
	}

	@Override
	protected void apply(Map<Identifier, JsonElement> map, ResourceManager resourceManager, ProfilerFiller profilerFiller) {
		Map<Identifier, T> loaded = Maps.newHashMap();
		JsonFragmentManager fragmentManager = supportsFragment ? new JsonFragmentManager(resourceManager) : null;
		map.forEach((id, json) -> {
			try {
				if (fragmentManager != null) {
					fragmentManager.process(json);
				}
				T object = parser.apply(json);
				if (object != null) {
					loaded.put(id, object);
				}
			} catch (Exception e) {
				Loquat.LOGGER.error("Failed to load {}", id, e);
			}
		});
		objects.clear();
		objects.putAll(loaded);
	}

	public void clear() {
		objects.clear();
	}

	public Identifier getId() {
		return id;
	}

	@Nullable
	public T get(Identifier id) {
		return objects.get(id);
	}

	public Set<Identifier> ids() {
		return Set.copyOf(objects.keySet());
	}

	private CompletableFuture<Suggestions> suggest(CommandContext<SharedSuggestionProvider> context, SuggestionsBuilder builder) {
		String s = builder.getRemaining().toLowerCase(Locale.ROOT);
		SharedSuggestionProvider.filterResources(objects.keySet(), s, Function.identity(), id -> {
			builder.suggest(KUtil.trimRL(id));
		});
		return builder.buildFuture();
	}
}
