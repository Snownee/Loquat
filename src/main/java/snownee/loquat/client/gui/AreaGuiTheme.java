package snownee.loquat.client.gui;

/**
 * Single source of truth for the workbench's visual language. Screen, panels and forms must take every
 * colour, size and duration from here instead of introducing local magic numbers.
 */
public final class AreaGuiTheme {
	// Surfaces. A deep slate palette: each layer is separated by value and a soft shadow instead of an outline.
	// Panels stay translucent enough to keep the world readable, but opaque enough to hold text.
	public static final int PANEL = 0xF2182433;
	public static final int PANEL_RAISED = 0xFA202E40;
	public static final int PANEL_INSET = 0xEB0F1824;
	public static final int CARD = 0xEB212E3F;
	public static final int CARD_HOVER = 0xF82B3A4E;
	public static final int CARD_FOCUSED = 0xFC2D3E54;
	public static final int CARD_DISABLED = 0x99192330;
	public static final int CONTROL = 0xF2283749;
	public static final int CONTROL_HOVER = 0xFC32445A;
	public static final int CONTROL_PRESSED = 0xFF3A4E67;
	public static final int CONTROL_DISABLED = 0x991B2635;

	// Shadows and quiet tonal accents.
	public static final int SHADOW = 0xFF000000;
	public static final int SCROLL_TRACK = 0x14FFFFFF;

	// Text.
	public static final int TEXT = 0xFFF1F5F9;
	public static final int TEXT_SECONDARY = 0xFFB3C1D1;
	public static final int TEXT_MUTED = 0xFF8192A6;
	public static final int TEXT_DISABLED = 0xFF546377;
	public static final int TEXT_ON_ACCENT = 0xFF152231;
	public static final int TOOLTIP_BACKGROUND = 0xFC162231;
	public static final int TOOLTIP_BORDER = 0x40D8E5F3;
	public static final int TOOLTIP_TEXT = TEXT;

	// Semantics. The cool frost accent carries selection and primary emphasis; per-area outline colours stay
	// on their own cards and swatches so the interface itself reads as one restrained blue-grey palette.
	public static final int ACCENT = 0xFFD8E5F3;
	public static final int ACCENT_STRONG = 0xFFF4F8FD;
	public static final int ACCENT_SOFT = 0x33D8E5F3;
	public static final int ACCENT_SOFT_HOVER = 0x52D8E5F3;
	public static final int DANGER = 0xFFFF8B82;
	public static final int DANGER_SOFT = 0x3DFF8B82;
	public static final int DANGER_SOFT_HOVER = 0x52FF8B82;
	public static final int SUCCESS = 0xFF8EDBA7;
	public static final int WARNING = 0xFFF2C879;
	public static final int INFO = 0xFF8DC5F4;
	public static final int FOCUS_RING = 0xFFE6EEF8;

	public static final int BLACK = 0xFF000000;
	public static final int WHITE = 0xFFFFFFFF;

	// Layout (logical GUI pixels).
	public static final int OUTER_MARGIN = 12;
	public static final int PANEL_PADDING = 14;
	public static final int RIGHT_PANEL_PADDING = 8;
	public static final int PANEL_GAP = 10;
	public static final int RIGHT_PANEL_WIDTH = 240;
	public static final int LEFT_PANEL_WIDTH = 362;
	public static final int PANEL_RADIUS = 8;
	public static final int CARD_RADIUS = 6;
	public static final int CONTROL_RADIUS = 6;
	public static final int CONTROL_HEIGHT = 28;
	public static final int SMALL_CONTROL_HEIGHT = 22;
	public static final int CARD_HEIGHT = 42;
	public static final int CARD_GAP = 6;
	public static final int HEADER_HEIGHT = 44;
	public static final int FOOTER_HEIGHT = 36;
	public static final int SCROLLBAR_WIDTH = 3;
	public static final int SCROLL_FADE = 24;
	public static final int TOOLTIP_MAX_WIDTH = 220;
	public static final int TOOLTIP_PADDING_X = 8;
	public static final int TOOLTIP_PADDING_Y = 6;
	public static final int TOOLTIP_LINE_GAP = 2;
	public static final int TOOLTIP_GAP = 6;
	public static final int TOOLTIP_MARGIN = 4;

	// Motion (milliseconds). All motion helpers use real elapsed time, never tick counts.
	public static final long MOTION_FAST = 110L;
	public static final long MOTION_NORMAL = 180L;
	public static final long MOTION_SLOW = 240L;
	public static final long MOTION_EXIT = 160L;
	public static final long TOOLTIP_FADE = 90L;
	public static final float PANEL_SLIDE = 18F;
	public static final float TOAST_LIFETIME = 3400F;
	public static final float TOAST_FADE = 180F;
	public static final float TOAST_WIDTH = 220F;
	public static final float TOAST_HEIGHT = 26F;
	public static final float TOAST_GAP = 4F;

	private AreaGuiTheme() {
	}
}
