package snownee.loquat.placement;

import org.jetbrains.annotations.Nullable;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.Structure;

/**
 * Carries the structure id from {@code JigsawStructure.findGenerationPoint} to {@code JigsawPlacement.addPieces},
 * which run on the same thread one after the other. A thread local cannot lose the entry the way the previous one
 * second cache could, and the context identity check keeps a value left over from a failed generation (or the
 * {@code /place jigsaw} command path, which never sets one) from being applied to another generation.
 */
public final class GenerationContextExtension {

	private static final ThreadLocal<@Nullable GenerationContextExtension> CURRENT = new ThreadLocal<>();

	private final Structure.GenerationContext context;
	private final ResourceLocation structureId;

	private GenerationContextExtension(Structure.GenerationContext context, ResourceLocation structureId) {
		this.context = context;
		this.structureId = structureId;
	}

	public static void set(Structure.GenerationContext context, @Nullable ResourceLocation structureId) {
		if (structureId == null) {
			CURRENT.remove();
		} else {
			CURRENT.set(new GenerationContextExtension(context, structureId));
		}
	}

	@Nullable
	public static ResourceLocation take(Structure.GenerationContext context) {
		GenerationContextExtension extension = CURRENT.get();
		CURRENT.remove();
		return extension != null && extension.context == context ? extension.structureId : null;
	}

}
