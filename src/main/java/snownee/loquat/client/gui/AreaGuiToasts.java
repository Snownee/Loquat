package snownee.loquat.client.gui;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import snownee.loquat.client.LoquatClientConfig;

/**
 * Top-right notification stack for the workbench. Toasts are independent of the panels and may overlap other
 * controls while visible; each one fades in, stays for its lifetime and fades out on its own schedule.
 */
final class AreaGuiToasts {
	private static final float HOVER_ALPHA = 0.4F;

	private static final class Entry {
		final Component message;
		final boolean error;
		final long start;
		float y = Float.NaN;
		float drawY;
		float drawAlpha;

		Entry(Component message, boolean error, long start) {
			this.message = message;
			this.error = error;
			this.start = start;
		}
	}

	private final List<Entry> entries = new ArrayList<>();

	void push(Component message, boolean error, long now) {
		entries.add(new Entry(message, error, now));
	}

	void clear() {
		entries.clear();
	}

	void render(
			GuiGraphicsExtractor graphics,
			Font font,
			int screenWidth,
			int mouseX,
			int mouseY,
			long now,
			float dt,
			float fade
	) {
		if (entries.isEmpty()) {
			return;
		}
		float width = Math.min(
				AreaGuiTheme.TOAST_WIDTH,
				Math.max(0F, screenWidth - AreaGuiTheme.OUTER_MARGIN * 2F));
		if (width <= 0F) {
			return;
		}
		float x = screenWidth - AreaGuiTheme.OUTER_MARGIN - width;
		float y = AreaGuiTheme.OUTER_MARGIN;
		float height = AreaGuiTheme.TOAST_HEIGHT;
		boolean hovered = false;
		Iterator<Entry> iterator = entries.iterator();
		while (iterator.hasNext()) {
			Entry entry = iterator.next();
			long age = now - entry.start;
			if (age < 0L || age > (long) AreaGuiTheme.TOAST_LIFETIME) {
				iterator.remove();
				continue;
			}
			float alpha = 1F;
			float offsetY = 0F;
			if (!LoquatClientConfig.reducedMotion) {
				float inT = clamp(age / AreaGuiTheme.TOAST_FADE);
				float outT = clamp((AreaGuiTheme.TOAST_LIFETIME - age) / AreaGuiTheme.TOAST_FADE);
				alpha = Math.min(inT, outT);
				offsetY = (1F - GuiDraw.easeOutCubic(inT)) * 6F - (1F - GuiDraw.easeOutCubic(outT)) * 4F;
			}
			if (Float.isNaN(entry.y) || LoquatClientConfig.reducedMotion) {
				entry.y = y;
			} else {
				entry.y = GuiDraw.approach(entry.y, y, 16F, dt);
			}
			entry.drawY = entry.y + offsetY;
			entry.drawAlpha = alpha;
			if (mouseX >= x && mouseX < x + width && mouseY >= entry.drawY && mouseY < entry.drawY + height) {
				hovered = true;
			}
			y += height + AreaGuiTheme.TOAST_GAP;
		}
		float opacity = hovered ? HOVER_ALPHA : 1F;
		for (Entry entry : entries) {
			float yy = entry.drawY;
			float alpha = entry.drawAlpha * opacity * fade;
			int accent = entry.error ? AreaGuiTheme.DANGER : AreaGuiTheme.SUCCESS;
			int bg = GuiDraw.withAlpha(GuiDraw.mix(AreaGuiTheme.PANEL_RAISED, accent, 0.14F), alpha);
			GuiDraw.shadow(graphics, x, yy + 1F, Math.round(width), Math.round(height), AreaGuiTheme.CONTROL_RADIUS, alpha * 0.9F, 5);
			GuiDraw.fillRounded(graphics, x, yy, Math.round(width), Math.round(height), AreaGuiTheme.CONTROL_RADIUS, bg);
			UiIcon icon = entry.error ? UiIcon.WARNING : UiIcon.CHECK;
			icon.draw(graphics, Math.round(x + 8F), Math.round(yy + 7F), GuiDraw.withAlpha(accent, alpha));
			String message = GuiDraw.truncate(font, entry.message.getString(), Math.max(0, Math.round(width - 32F)));
			GuiDraw.text(
					graphics,
					font,
					message,
					Math.round(x + 24F),
					Math.round(yy + 9F),
					GuiDraw.withAlpha(AreaGuiTheme.TEXT, alpha));
		}
	}

	private static float clamp(float value) {
		return Math.max(0F, Math.min(1F, value));
	}
}
