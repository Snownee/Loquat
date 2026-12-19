package snownee.loquat.client.gui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Version-neutral base screen that adapts the current Minecraft screen render hooks to {@link GuiRenderContext}.
 * Ports replace this class with one overriding their version's render/renderBackground methods.
 */
public abstract class LoquatScreen extends Screen {
	protected LoquatScreen(Component title) {
		super(title);
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		renderScreenBackground(new ExtractorGuiRenderContext(graphics), mouseX, mouseY, partialTick);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		renderScreen(new ExtractorGuiRenderContext(graphics), mouseX, mouseY, partialTick);
	}

	protected void renderScreenBackground(GuiRenderContext graphics, int mouseX, int mouseY, float partialTick) {
	}

	protected abstract void renderScreen(GuiRenderContext graphics, int mouseX, int mouseY, float partialTick);
}
