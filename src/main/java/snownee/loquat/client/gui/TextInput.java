package snownee.loquat.client.gui;

import java.util.function.IntPredicate;

import net.minecraft.client.gui.Font;

/**
 * Small single-line text input model used by the workbench's search fields and forms.
 * The cursor lives at the end by default; backspace/delete/caret movement, Ctrl+A and Ctrl+V are supported
 * without a full selection model. The screen renders it and forwards key/char events.
 */
final class TextInput {
	private final int maxLength;
	private final IntPredicate filter;
	private String value = "";
	private int cursor;
	private boolean selectAll;

	TextInput(int maxLength, IntPredicate filter) {
		this.maxLength = maxLength;
		this.filter = filter;
	}

	/** Any visible, non-control character (letters, digits, punctuation, CJK, ...). */
	static boolean plainChar(int codepoint) {
		return codepoint >= 32 && !Character.isISOControl(codepoint);
	}

	/** Visible character without whitespace, used for identifiers and tags. */
	static boolean noWhitespace(int codepoint) {
		return plainChar(codepoint) && !Character.isWhitespace(codepoint);
	}

	static boolean hexColorChar(int codepoint) {
		return codepoint == '#' || (codepoint >= '0' && codepoint <= '9') || (codepoint >= 'a' && codepoint <= 'f') ||
				(codepoint >= 'A' && codepoint <= 'F');
	}

	String value() {
		return value;
	}

	int cursor() {
		return cursor;
	}

	boolean isSelectAll() {
		return selectAll;
	}

	int maxLength() {
		return maxLength;
	}

	void clear() {
		value = "";
		cursor = 0;
		selectAll = false;
	}

	void setValue(String text) {
		StringBuilder sb = new StringBuilder();
		int count = 0;
		for (int i = 0; i < text.length() && count < maxLength; ) {
			int cp = text.codePointAt(i);
			i += Character.charCount(cp);
			if (filter.test(cp)) {
				sb.appendCodePoint(cp);
				count++;
			}
		}
		value = sb.toString();
		cursor = value.length();
		selectAll = false;
	}

	void setCursor(int cursor) {
		int clamped = Math.max(0, Math.min(cursor, value.length()));
		if (clamped > 0 && clamped < value.length() && Character.isLowSurrogate(value.charAt(clamped))) {
			clamped--;
		}
		this.cursor = clamped;
		selectAll = false;
	}

	boolean charTyped(int codepoint) {
		if (!filter.test(codepoint)) {
			return false;
		}
		if (selectAll) {
			value = "";
			cursor = 0;
			selectAll = false;
		}
		if (value.codePointCount(0, value.length()) >= maxLength) {
			return false;
		}
		String inserted = Character.toString(codepoint);
		if (cursor >= value.length()) {
			value = value + inserted;
		} else {
			value = value.substring(0, cursor) + inserted + value.substring(cursor);
		}
		cursor += inserted.length();
		return true;
	}

	boolean backspace() {
		if (selectAll) {
			value = "";
			cursor = 0;
			selectAll = false;
			return true;
		}
		if (cursor <= 0) {
			return false;
		}
		int start = value.offsetByCodePoints(cursor, -1);
		value = value.substring(0, start) + value.substring(cursor);
		cursor = start;
		return true;
	}

	boolean delete() {
		if (selectAll) {
			value = "";
			cursor = 0;
			selectAll = false;
			return true;
		}
		if (cursor >= value.length()) {
			return false;
		}
		int end = value.offsetByCodePoints(cursor, 1);
		value = value.substring(0, cursor) + value.substring(end);
		return true;
	}

	void moveLeft() {
		if (selectAll) {
			selectAll = false;
			return;
		}
		if (cursor > 0) {
			cursor = value.offsetByCodePoints(cursor, -1);
		}
	}

	void moveRight() {
		if (selectAll) {
			selectAll = false;
			return;
		}
		if (cursor < value.length()) {
			cursor = value.offsetByCodePoints(cursor, 1);
		}
	}

	void moveHome() {
		selectAll = false;
		cursor = 0;
	}

	void moveEnd() {
		selectAll = false;
		cursor = value.length();
	}

	void selectAll() {
		if (!value.isEmpty()) {
			selectAll = true;
		}
	}

	int visibleStart(Font font, float maxWidth) {
		int cursorPos = selectAll ? value.length() : cursor;
		int start = 0;
		if (font.width(value) > maxWidth) {
			while (start < cursorPos) {
				int next = value.offsetByCodePoints(start, 1);
				if (font.width(value.substring(next, cursorPos)) <= maxWidth - 2F) {
					start = next;
				} else {
					break;
				}
			}
		}
		return start;
	}

	void moveCursorFromClick(Font font, float clickX, float maxWidth) {
		selectAll = false;
		if (value.isEmpty()) {
			cursor = 0;
			return;
		}
		int start = visibleStart(font, maxWidth);
		String visible = font.plainSubstrByWidth(value.substring(start), Math.max(0, Math.round(maxWidth)));
		float target = Math.max(0F, clickX);
		int index = 0;
		int width = 0;
		while (index < visible.length()) {
			int next = visible.offsetByCodePoints(index, 1);
			int nextWidth = font.width(visible.substring(0, next));
			if (target < (width + nextWidth) / 2F) {
				break;
			}
			index = next;
			width = nextWidth;
		}
		cursor = start + index;
	}

	boolean paste(String clipboard) {
		if (clipboard == null || clipboard.isEmpty()) {
			selectAll = false;
			return false;
		}
		String before = selectAll ? "" : value.substring(0, cursor);
		String after = selectAll ? "" : value.substring(cursor);
		int used = before.codePointCount(0, before.length()) + after.codePointCount(0, after.length());
		int budget = maxLength - used;
		StringBuilder inserted = new StringBuilder();
		for (int i = 0; i < clipboard.length() && budget > 0; ) {
			int cp = clipboard.codePointAt(i);
			i += Character.charCount(cp);
			if (filter.test(cp)) {
				inserted.appendCodePoint(cp);
				budget--;
			}
		}
		if (inserted.length() == 0) {
			// Paste contained only filtered characters or the field is already full.
			return false;
		}
		value = before + inserted + after;
		cursor = before.length() + inserted.length();
		selectAll = false;
		return true;
	}
}
