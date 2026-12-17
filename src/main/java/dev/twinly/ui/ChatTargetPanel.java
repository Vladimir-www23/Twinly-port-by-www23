package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.TwinlyConfig;
import dev.twinly.compat.ChatPatchesCompat;
import dev.twinly.session.ChatRecipient;
import dev.twinly.session.Session;
import dev.twinly.session.SessionChat;
import dev.twinly.session.SessionManager;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.common.ServerboundCustomClickActionPacket;
import net.minecraft.util.StringUtil;
import org.jspecify.annotations.Nullable;

/** A chat-only view. Selecting a row never changes the active session, camera, world or voice connection. */
public final class ChatTargetPanel {
	public interface Host {
		ChatTargetPanel twinly$panel();
		boolean twinly$editing(EditBox field);
	}
	private record Row(int x, int y, int w, int h, ChatRecipient recipient) {
		boolean hit(double mx, double my) { return x <= mx && mx < x + w && y <= my && my < y + h; }
	}
	private record Draft(ChatRecipient recipient, String text) {}
	private static final WeakHashMap<Session, Draft> drafts = new WeakHashMap<>();
	private static @Nullable ChatRecipient remembered;
	private static @Nullable ChatComponent view;
	private final List<Row> rows = new ArrayList<>();
	private @Nullable ChatRecipient selected;
	private @Nullable ChatComponent display;
	private boolean opened;
	private float ratio;
	private int start;

	public static boolean visible() {
		return TwinlyConfig.get().showChatAccounts && SessionManager.active() != null
			&& Minecraft.getInstance().gui.screen() instanceof ChatScreen;
	}

	public static ChatComponent projected(ChatComponent original) {
		return view != null && !SessionManager.inBackground() && Minecraft.getInstance().isSameThread() ? view : original;
	}

	/** Scope only synchronous GUI reads (render, scroll, history and search). Packet handlers use the real HUD. */
	public <T> T displaying(Supplier<T> action) {
		ChatComponent previous = view;
		view = display;
		try {
			return action.get();
		} finally {
			view = previous;
		}
	}

	public static void editSearch(Runnable update) {
		if (!ChatPatchesCompat.present() || view != null || Minecraft.getInstance() == null || Minecraft.getInstance().gui == null
				|| !(Minecraft.getInstance().gui.screen() instanceof Host host)) {
			update.run();
			return;
		}
		host.twinly$panel().displaying(() -> { update.run(); return null; });
	}

	public boolean managed() { return selected != null; }
	public @Nullable Session target() { return selected == null ? null : selected.session(); }
	public boolean active() {
		Session session = target();
		return !managed() || session != null && session == SessionManager.active();
	}

	public String open(String initial, String requested, boolean wasDraft) {
		if (opened) return initial; // resize or an explicit row selection
		opened = true;
		Session active = SessionManager.active();
		if (active == null) return initial;
		var config = TwinlyConfig.get();
		if (!config.showChatAccounts || !config.rememberChatAccount) remembered = null;
		selected = remembered != null ? remembered : new ChatRecipient(active);
		Session session = target();
		if (session == null) {
			display = new ChatComponent(Minecraft.getInstance());
			display.getRecentChat().clear(); // unowned vanilla history must not be offered for a closed recipient
			return "";
		}
		bind(session);
		// Chat Patches 8 keeps a single static draft. Never reopen it on another connection.
		if (!config.showChatAccounts && !ChatPatchesCompat.present()) return initial;
		if (requested.equals("/")) return "/";
		if (!wasDraft && !requested.isEmpty() && session == active) return requested;
		return draft(session);
	}

	private void bind(Session session) {
		display = session.chat();
		if (session.history() != null) session.history().prepareRecent();
	}

	private static String draft(Session session) {
		var saved = drafts.get(session);
		return saved != null && saved.recipient().session() == session ? saved.text() : "";
	}

	private void keepDraft(String text) {
		Session s = target();
		if (s == null) return;
		if (text.isBlank() || text.equals("/") || SessionChat.sensitive(text)) drafts.remove(s);
		else drafts.put(s, new Draft(selected, text));
	}

	public void close(EditBox input, boolean discard) {
		if (!managed()) return;
		var config = TwinlyConfig.get();
		remembered = config.showChatAccounts && config.rememberChatAccount ? selected : null;
		String text = input.getValue();
		keepDraft(discard ? "" : text);
		if (!text.isBlank() && SessionChat.sensitive(text)) input.setValue("");
		rows.clear();
	}

	public boolean send(String message, boolean remember) {
		ChatComponent previous = view;
		view = null;
		try {
			return selected != null && selected.send(message, remember);
		} finally {
			view = previous;
		}
	}

	public boolean maySubmit(String text) {
		if (!managed()) return true;
		var session = target();
		if (session == null || session.player() == null) return false;
		var abilities = session.player().chatAbilities();
		return text.stripLeading().startsWith("/") ? abilities.canSendCommands() : abilities.canSendMessages();
	}

	/** Do not allow vanilla's generic event handler to send a background action on the foreground listener. */
	public boolean interceptClick(Style clicked, boolean insertion, ChatScreen screen) {
		if (active()) return false;
		Session session = target();
		if (session == null || session.listener() == null || session.player() == null) return true;
		if (insertion) return false;
		switch (clicked.getClickEvent()) {
			case ClickEvent.RunCommand run -> {
				String command = Commands.trimOptionalPrefix(run.command());
				if (session.player().chatAbilities().canSendCommands() && !command.isBlank() && command.length() <= 256
						&& command.equals(StringUtil.filterText(command))) session.listener().sendUnattendedCommand(command, screen);
				return true;
			}
			case ClickEvent.Custom custom -> {
				if (!custom.id().equals(ChatComponent.GO_TO_RESTRICTIONS_SCREEN) && !custom.id().equals(ChatComponent.QUEUE_EXPAND_ID)) {
					session.listener().send(new ServerboundCustomClickActionPacket(custom.id(), custom.payload()));
				}
				return true;
			}
			case ClickEvent.ShowDialog dialog -> { return true; }
			case null, default -> { return false; }
		}
	}

	public String placeholder() {
		Session session = target();
		return session == null ? L10n.t("twinly.chat.choose_again") : L10n.t("twinly.chat.write_as", session.name());
	}

	public boolean scroll(double x, double y, double amount) {
		if (!visible() || ratio <= 0 || SessionManager.liveCount() <= HudLayout.LIMIT) return false;
		for (var row : rows) if (row.hit(x * ratio, y * ratio)) {
			start = Math.clamp(start - (int) Math.signum(amount), 0, SessionManager.liveCount() - HudLayout.LIMIT);
			return true;
		}
		return false;
	}

	public @Nullable String select(MouseButtonEvent mouse, EditBox input) {
		if (!visible() || ratio <= 0 || mouse.button() != com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) return null;
		// Use the identity rendered in the previous frame. Rows can move between drawing and clicking.
		for (var row : rows) if (row.hit(mouse.x() * ratio, mouse.y() * ratio)) {
			Session target = row.recipient().session();
			if (target == null) return input.getValue();
			keepDraft(input.getValue());
			if (display != null) {
				display.resetChatScroll();
				if (ChatPatchesCompat.present()) display.rescaleChat(); // release a search filter on the old chat
			}
			selected = row.recipient();
			bind(target);
			rows.clear();
			return draft(target);
		}
		return null;
	}

	public void draw(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		rows.clear();
		if (!visible() || !managed()) return;
		var mc = Minecraft.getInstance();
		HudLayout layout = Hud.currentLayout(false);
		float scale = Gfx.hudScale(layout);
		ratio = mc.getWindow().getGuiScale() / scale;
		int previous = Gfx.beginWidget(g, scale);
		try {
			int sw = Gfx.uiWidth(scale), sh = Gfx.uiHeight(scale);
			var bounds = Hud.bounds(sw, sh, layout);
			int live = SessionManager.liveCount();
			int n = Math.min(HudLayout.LIMIT, live);
			start = Math.clamp(start, 0, Math.max(0, live - n));
			int bottom = sh - (int) Math.ceil((ChatPatchesCompat.present() ? 39f : 18f) * ratio);
			int columns = TwinlyConfig.get().hudHorizontal ? Math.max(1, Math.min(n, bounds[2] / 148)) : 1;
			int count = (n + columns - 1) / columns;
			int h = Math.clamp((bottom - 24) / Math.max(1, count), 14, 25);
			int height = HudLayout.HEADER + h * count + 3;
			int width = Math.min(sw - 12, Math.max(bounds[2], 162));
			int x = Math.max(4, Math.min(sw - width - 6, bounds[0]));
			int y = Math.max(4, Math.min(bottom - height, bounds[1]));
			int w = width / columns;
			Gfx.panel(g, x, y, width, height, 5, Theme.PANEL, Theme.PANEL_BORDER);
			var current = target();
			String title = L10n.t(current == null ? "twinly.chat.choose_again" : "twinly.chat.account");
			Gfx.textMid(g, Gfx.ellipsize(title, Gfx.S, 7, width - 36), Gfx.S, 7, x + 8, y + 9, current == null ? Theme.WARN : Theme.TEXT);
			Gfx.textRight(g, live > n ? (start + 1) + "–" + (start + n) : String.valueOf(n), Gfx.S, 7, x + width - 7, y + 9, Theme.TEXT_MUTED);
			Gfx.rect(g, x + 1, y + 18, width - 2, 1f / Gfx.scale(), 0x18FFFFFF);
			int slot = -start;
			for (Session s : SessionManager.sessions()) {
				if (s.closed) continue;
				if (slot >= n) break;
				int index = slot++;
				if (index < 0) continue;
				int left = x + index % columns * w, top = y + HudLayout.HEADER + index / columns * h;
				var row = new Row(left, top, w, h, new ChatRecipient(s));
				rows.add(row);
				boolean selected = s == current;
				boolean hover = row.hit(mouseX * ratio, mouseY * ratio);
				if (selected || hover) Gfx.round(g, left + 2, top + 1, w - 4, h - 1, 3, selected ? Theme.ACCENT_SOFT : Theme.CONTROL_HOVER);
				if (selected) Gfx.rect(g, left + 2, top + 2, 1.5f, h - 3, Theme.ACCENT_HI);
				int mid = top + h / 2;
				Faces.draw(g, Faces.skin(s), left + 7, mid - 5, 10);
				String badge = s.isActive() ? L10n.t("twinly.chat.in_game") : !s.isPlayable() ? "…" : "";
				float labelW = Gfx.width(badge, Gfx.S, 7);
				Gfx.textRight(g, badge, Gfx.S, 7, left + w - 7, mid, Theme.TEXT_DIM);
				float available = w - 33 - labelW;
				String name = s.name(), where = SessionLabel.destination(s);
				if (h < 21) {
					HubScreen.nameAndAddress(g, name, Gfx.S, where, left + 22, left + 22 + (int) available, mid);
				} else {
					Gfx.textMid(g, Gfx.ellipsize(name, Gfx.S, 7, available), Gfx.S, 7, left + 22, mid - 5,
						selected ? Theme.ACCENT_HI : Theme.TEXT);
					Gfx.textMid(g, SessionLabel.fit(where, available), Gfx.S, 7, left + 22, mid + 5, SessionLabel.color());
				}
			}
		} finally {
			Gfx.endWidget(g, previous);
		}
	}
}
