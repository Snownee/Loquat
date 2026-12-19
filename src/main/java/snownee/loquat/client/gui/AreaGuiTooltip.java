package snownee.loquat.client.gui;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import snownee.loquat.client.LoquatClientConfig;

/**
 * Workbench-native tooltip renderer. Every tooltip is anchored to the hovered control's rectangle instead of
 * following the cursor: it opens below the control when there is room, otherwise above, then to either side.
 * When space allows, the tooltip's left edge lines up with the control's left edge. Open and close use a short
 * fade, and the tooltip is kept on screen without covering the control it describes.
 */
final class AreaGuiTooltip {
	@Nullable
	private String shownId;
	@Nullable
	private List<Component> shownText;
	private float anchorX;
	private float anchorY;
	private float anchorW;
	private float anchorH;
	private float alpha;

	void render(
			GuiGraphicsExtractor graphics,
			Font font,
			@Nullable String hoveredId,
			@Nullable List<Component> hoveredText,
			float hoveredX,
			float hoveredY,
			float hoveredW,
			float hoveredH,
			int screenW,
			int screenH,
			float dt
	) {
		boolean hovering = hoveredId != null && hoveredText != null;
		boolean instant = LoquatClientConfig.reducedMotion;
		if (shownId == null) {
			if (!hovering) {
				return;
			}
			show(hoveredId, hoveredText, hoveredX, hoveredY, hoveredW, hoveredH);
		} else if (hovering && hoveredId.equals(shownId)) {
			shownText = hoveredText;
			anchorX = hoveredX;
			anchorY = hoveredY;
			anchorW = hoveredW;
			anchorH = hoveredH;
		}
		float target = shownId.equals(hoveredId) ? 1F : 0F;
		if (instant) {
			alpha = target;
		} else {
			float step = dt * 1000F / AreaGuiTheme.TOOLTIP_FADE;
			alpha = target > alpha ? Math.min(target, alpha + step) : Math.max(target, alpha - step);
		}
		if (alpha <= 0F) {
			clear();
			return;
		}
		paint(graphics, font, screenW, screenH);
	}

	private void show(
			String id,
			List<Component> text,
			float x,
			float y,
			float w,
			float h
	) {
		shownId = id;
		shownText = text;
		anchorX = x;
		anchorY = y;
		anchorW = w;
		anchorH = h;
		alpha = 0F;
	}

	private void clear() {
		shownId = null;
		shownText = null;
		alpha = 0F;
	}

	private void paint(GuiGraphicsExtractor graphics, Font font, int screenW, int screenH) {
		int paddingX = AreaGuiTheme.TOOLTIP_PADDING_X;
		int paddingY = AreaGuiTheme.TOOLTIP_PADDING_Y;
		int textLimit = Math.max(16, AreaGuiTheme.TOOLTIP_MAX_WIDTH - paddingX * 2);
		List<FormattedCharSequence> lines = new ArrayList<>();
		for (Component component : shownText) {
			lines.addAll(font.split(component, textLimit));
		}
		if (lines.isEmpty()) {
			return;
		}
		int lineGap = AreaGuiTheme.TOOLTIP_LINE_GAP;
		int textWidth = 0;
		for (FormattedCharSequence line : lines) {
			textWidth = Math.max(textWidth, font.width(line));
		}
		int width = textWidth + paddingX * 2;
		int height = lines.size() * font.lineHeight + (lines.size() - 1) * lineGap + paddingY * 2;

		int ax = Math.round(anchorX);
		int ay = Math.round(anchorY);
		int aw = Math.round(anchorW);
		int ah = Math.round(anchorH);
		int gap = AreaGuiTheme.TOOLTIP_GAP;
		int margin = AreaGuiTheme.TOOLTIP_MARGIN;
		int minX = margin;
		int minY = margin;
		int maxX = Math.max(minX, screenW - margin - width);
		int maxY = Math.max(minY, screenH - margin - height);
		int centerY = ay + ah / 2;

		int belowY = ay + ah + gap;
		int aboveY = ay - gap - height;
		int rightX = ax + aw + gap;
		int leftX = ax - gap - width;
		boolean horizontalFits = width <= screenW - margin * 2;
		boolean verticalFits = height <= screenH - margin * 2;

		int x;
		int y;
		if (horizontalFits && belowY >= minY && belowY + height <= screenH - margin) {
			x = clamp(ax, minX, maxX);
			y = belowY;
		} else if (horizontalFits && aboveY >= minY && aboveY + height <= screenH - margin) {
			x = clamp(ax, minX, maxX);
			y = aboveY;
		} else if (verticalFits && rightX + width <= screenW - margin) {
			x = rightX;
			y = clamp(centerY - height / 2, minY, maxY);
		} else if (verticalFits && leftX >= minX) {
			x = leftX;
			y = clamp(centerY - height / 2, minY, maxY);
		} else {
			// No side has enough room: pick the roomiest one and keep the box on screen.
			int belowSpace = screenH - margin - belowY;
			int aboveSpace = ay - gap - margin;
			int rightSpace = screenW - margin - rightX;
			int leftSpace = ax - gap - margin;
			int best = Math.max(Math.max(belowSpace, aboveSpace), Math.max(rightSpace, leftSpace));
			if (best == belowSpace) {
				x = clamp(ax, minX, maxX);
				y = clamp(belowY, minY, maxY);
			} else if (best == aboveSpace) {
				x = clamp(ax, minX, maxX);
				y = clamp(aboveY, minY, maxY);
			} else if (best == rightSpace) {
				x = clamp(rightX, minX, maxX);
				y = clamp(centerY - height / 2, minY, maxY);
			} else {
				x = clamp(leftX, minX, maxX);
				y = clamp(centerY - height / 2, minY, maxY);
			}
		}

		int radius = AreaGuiTheme.CARD_RADIUS;
		GuiDraw.shadow(graphics, x, y, width, height, radius, alpha, 6);
		GuiDraw.fillRounded(graphics, x - 1, y - 1, width + 2, height + 2, radius + 1, GuiDraw.mulAlpha(AreaGuiTheme.TOOLTIP_BORDER, alpha));
		GuiDraw.fillRounded(graphics, x, y, width, height, radius, GuiDraw.mulAlpha(AreaGuiTheme.TOOLTIP_BACKGROUND, alpha));
		int ty = y + paddingY;
		int textColor = GuiDraw.mulAlpha(AreaGuiTheme.TOOLTIP_TEXT, alpha);
		for (FormattedCharSequence line : lines) {
			graphics.text(font, line, x + paddingX, ty, textColor, false);
			ty += font.lineHeight + lineGap;
		}
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}
}
