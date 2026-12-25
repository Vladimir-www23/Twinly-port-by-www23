package dev.twinly.session;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import org.jspecify.annotations.Nullable;

/** Snapshot of visible text only: no hover payload, URL, click event, insertion or command. */
record SavedChat(long at, int session, boolean outgoing, List<Piece> text, @Nullable String typed) {
	private static final int MAX_PARTS = 128;
	private static final int MAX_CHARS = 8192;
	record Piece(int slot, String value, @Nullable Integer color, int flags) {
		static Piece capture(int slot, Style style, String value) {
			TextColor color = style.getColor();
			return new Piece(slot, value, color == null ? null : color.getValue(),
				(style.isBold() ? 1 : 0) | (style.isItalic() ? 2 : 0) | (style.isUnderlined() ? 4 : 0)
					| (style.isStrikethrough() ? 8 : 0) | (style.isObfuscated() ? 16 : 0));
		}

		Component component() {
			Style style = Style.EMPTY.withBold((flags & 1) != 0).withItalic((flags & 2) != 0)
				.withUnderlined((flags & 4) != 0).withStrikethrough((flags & 8) != 0).withObfuscated((flags & 16) != 0);
			if (color != null) style = style.withColor(color);
			return Component.literal(value).setStyle(style);
		}
	}

	static @Nullable SavedChat capture(long at, int session, boolean outgoing, Component line, boolean patched) {
		var pieces = new ArrayList<Piece>();
		// Keep the timestamp / body / repetition counter grouping used by Chat Patches.
		if (patched && line.getSiblings().size() == 3 && line.plainCopy().getString().isEmpty()) {
			for (int i = 0; i < 3; i++) visit(pieces, i, line.getSiblings().get(i), line.getStyle());
		} else visit(pieces, -1, line, Style.EMPTY);
		var row = new SavedChat(at, session, outgoing, List.copyOf(pieces), null);
		return row.valid() ? row : null;
	}

	private static void visit(List<Piece> dest, int slot, Component text, Style inherited) {
		text.visit((style, value) -> {
			if (!value.isEmpty()) dest.add(Piece.capture(slot, style, value));
			return dest.size() > MAX_PARTS ? Optional.of(true) : Optional.empty();
		}, inherited);
	}

	boolean valid() {
		if (at <= 0 || session <= 0 || text == null || text.size() > MAX_PARTS) return false;
		if (typed != null) return text.isEmpty() && ChatPrivacy.recallScope(typed) == ChatPrivacy.Scope.ENDPOINT;
		var raw = new StringBuilder();
		for (Piece p : text) {
			if (p == null || p.slot() < -1 || p.slot() > 2 || p.value() == null || raw.length() + p.value().length() > MAX_CHARS) return false;
			raw.append(p.value());
		}
		return !ChatPrivacy.sensitive(raw.toString());
	}

	Component component() {
		var result = Component.empty();
		if (!text.isEmpty() && text.getFirst().slot() >= 0) {
			for (int slot = 0; slot < 3; slot++) {
				var group = Component.empty();
				for (Piece piece : text) if (piece.slot() == slot) group.append(piece.component());
				result.append(group);
			}
		} else {
			for (Piece piece : text) result.append(piece.component());
		}
		return result;
	}
}
