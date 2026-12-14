package snownee.loquat.util;

import java.lang.reflect.Type;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

import com.google.common.collect.Maps;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import snownee.kiwi.loader.Platform;
import snownee.kiwi.util.Util;
import snownee.loquat.Loquat;
import snownee.loquat.spawner.Difficulty;
import snownee.lychee.core.contextual.ContextualHolder;
import snownee.lychee.core.post.PostAction;
import snownee.lychee.fragment.Fragments;

public class LoquatDataLoader<T> extends SimpleJsonResourceReloadListener implements IdentifiableResourceReloadListener {
	public static final Gson GSON;

	static {
		GsonBuilder gsonBuilder = new GsonBuilder()
				.setPrettyPrinting()
				.disableHtmlEscaping()
				.setLenient()
				.registerTypeAdapter(ResourceLocation.class, new ResourceLocation.Serializer())
				.registerTypeAdapter(Difficulty.Provider.class, new Difficulty.DifficultyProviderSerializer());
		if (Loquat.hasLychee) {
			gsonBuilder.registerTypeAdapter(PostAction.class, new PostActionSerializer());
			gsonBuilder.registerTypeAdapter(ContextualHolder.class, new ContextualHolderSerializer());
		}
		GSON = gsonBuilder.create();
	}

	private final Map<ResourceLocation, T> objects = Maps.newHashMap();
	private final ResourceLocation id;
	public final SuggestionProvider<CommandSourceStack> suggestionProvider;
	private final Function<JsonElement, T> parser;
	public boolean supportsFragment;

	public LoquatDataLoader(ResourceLocation id, String dir, Function<JsonElement, T> parser) {
		super(GSON, dir);
		this.id = id;
		suggestionProvider = FallbackSuggestionProvider.register(id, this::suggest);
		this.parser = parser;
		if (Platform.isPhysicalClient()) {
			ClientProxy.registerDisconnectListener(this::clear);
		}
	}

	@Override
	public ResourceLocation getFabricId() {
		return id;
	}

	@Override
	protected void apply(Map<ResourceLocation, JsonElement> map, ResourceManager resourceManager, ProfilerFiller profilerFiller) {
		Map<ResourceLocation, T> loaded = Maps.newHashMap();
		map.forEach((id, json) -> {
			try {
				if (supportsFragment) {
					Fragments.INSTANCE.process(json);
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

	public T get(ResourceLocation id) {
		return objects.get(id);
	}

	private CompletableFuture<Suggestions> suggest(CommandContext<SharedSuggestionProvider> context, SuggestionsBuilder builder) {
		String s = builder.getRemaining().toLowerCase(Locale.ROOT);
		SharedSuggestionProvider.filterResources(objects.keySet(), s, Function.identity(), id -> {
			builder.suggest(Util.trimRL(id));
		});
		return builder.buildFuture();
	}

	private static class PostActionSerializer implements JsonDeserializer<PostAction> {
		@Override
		public PostAction deserialize(
				JsonElement jsonElement,
				Type type,
				JsonDeserializationContext jsonDeserializationContext) throws JsonParseException {
			return PostAction.parse(jsonElement.getAsJsonObject());
		}
	}

	private static class ContextualHolderSerializer implements JsonDeserializer<ContextualHolder> {
		@Override
		public ContextualHolder deserialize(
				JsonElement jsonElement,
				Type type,
				JsonDeserializationContext jsonDeserializationContext) throws JsonParseException {
			ContextualHolder holder = new ContextualHolder();
			holder.parseConditions(jsonElement);
			return holder;
		}
	}
}
