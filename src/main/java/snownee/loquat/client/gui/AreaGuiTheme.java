package snownee.loquat.client.gui;

/**
 * Single source of truth for the workbench's visual language. Screen, panels and forms must take every
 * colour, size and duration from here instead of introducing local magic numbers.
 */
public final class AreaGuiTheme {
	// Surfaces. Panels are translucent enough to keep the world readable, but opaque enough to hold text.
	public static final int PANEL = 0xEC12161C;
	public static final int PANEL_RAISED = 0xF0171C24;
	public static final int PANEL_INSET = 0xE60C1015;
	public static final int CARD = 0xD91B2129;
	public static final int CARD_HOVER = 0xEB242C37;
	public static final int CARD_FOCUSED = 0xF027313D;
	public static final int CARD_DISABLED = 0x99161B21;
	public static final int CONTROL = 0xE6212832;
	public static final int CONTROL_HOVER = 0xF22A3440;
	public static final int CONTROL_PRESSED = 0xFF323E4C;
	public static final int CONTROL_DISABLED = 0x991A2028;

	// Lines and shadows.
	public static final int BORDER = 0x24FFFFFF;
	public static final int BORDER_STRONG = 0x45FFFFFF;
	public static final int BORDER_FAINT = 0x14FFFFFF;
	public static final int DIVIDER = 0x1FFFFFFF;
	public static final int SHADOW = 0x0C000000;
	public static final int HIGHLIGHT = 0x12FFFFFF;

	// Text.
	public static final int TEXT = 0xFFF3F6F9;
	public static final int TEXT_SECONDARY = 0xFFAEB9C6;
	public static final int TEXT_MUTED = 0xFF7D8997;
	public static final int TEXT_DISABLED = 0xFF59636E;
	public static final int TEXT_ON_ACCENT = 0xFF102314;

	// Semantics. Accent matches the selected outline colour used by the world renderer.
	public static final int ACCENT = 0xFFB4FFB4;
	public static final int ACCENT_STRONG = 0xFF8DEC9C;
	public static final int ACCENT_SOFT = 0x33B4FFB4;
	public static final int ACCENT_SOFT_HOVER = 0x4AB4FFB4;
	// Control borders stay neutral: green is reserved for accent fills, icons and selected-area colours, so a
	// clicked/focused control never grows a green outline. These are deliberately not hue-shifted by ACCENT.
	public static final int ACCENT_BORDER = 0x80E8EEF5;
	public static final int DANGER = 0xFFFF7F76;
	public static final int DANGER_SOFT = 0x33FF7F76;
	public static final int DANGER_SOFT_HOVER = 0x4DFF7F76;
	public static final int DANGER_BORDER = 0x8CFF7F76;
	public static final int SUCCESS = 0xFF86E3A0;
	public static final int WARNING = 0xFFF3C66B;
	public static final int INFO = 0xFF8CC8FF;
	public static final int FOCUS_RING = 0xB3F2F5F8;

	public static final int BLACK = 0xFF000000;
	public static final int WHITE = 0xFFFFFFFF;

	// Layout (logical GUI pixels).
	public static final int OUTER_MARGIN = 12;
	public static final int PANEL_PADDING = 14;
	public static final int RIGHT_PANEL_PADDING = 8;
	public static final int PANEL_GAP = 10;
	public static final int RIGHT_PANEL_WIDTH = 292;
	public static final int LEFT_PANEL_WIDTH = 362;
	public static final int PANEL_RADIUS = 8;
	public static final int CARD_RADIUS = 6;
	public static final int CONTROL_RADIUS = 6;
	public static final int CONTROL_HEIGHT = 28;
	public static final int SMALL_CONTROL_HEIGHT = 22;
	public static final int CARD_HEIGHT = 40;
	public static final int CARD_GAP = 4;
	public static final int HEADER_HEIGHT = 44;
	public static final int FOOTER_HEIGHT = 48;
	public static final int SCROLLBAR_WIDTH = 3;
	public static final int TOOLTIP_MAX_WIDTH = 220;

	// Motion (milliseconds). All motion helpers use real elapsed time, never tick counts.
	public static final long MOTION_FAST = 110L;
	public static final long MOTION_NORMAL = 180L;
	public static final long MOTION_SLOW = 240L;
	public static final float PANEL_SLIDE = 18F;
	public static final float TOAST_LIFETIME = 3400F;
	public static final float TOAST_FADE = 180F;

	private AreaGuiTheme() {
	}
}
