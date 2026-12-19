package snownee.loquat.client.gui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Base screen that adapts the 1.21.1 {@link Screen} render hooks to {@link GuiRenderContext}.
 */
public abstract class LoquatScreen extends Screen {
	protected LoquatScreen(Component title) {
		super(title);
	}

	@Override
	public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		renderScreenBackground(new GraphicsGuiRenderContext(graphics), mouseX, mouseY, partialTick);
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		renderBackground(graphics, mouseX, mouseY, partialTick);
		renderScreen(new GraphicsGuiRenderContext(graphics), mouseX, mouseY, partialTick);
	}

	protected void renderScreenBackground(GuiRenderContext graphics, int mouseX, int mouseY, float partialTick) {
	}

	protected abstract void renderScreen(GuiRenderContext graphics, int mouseX, int mouseY, float partialTick);
}
