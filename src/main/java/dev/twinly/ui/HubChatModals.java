package dev.twinly.ui;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.suggestion.Suggestion;
import dev.twinly.L10n;
import dev.twinly.TwinlyClient;
import dev.twinly.session.Session;
import dev.twinly.session.SessionManager;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.util.ARGB;
import org.jspecify.annotations.Nullable;

final class HubChatModals {
	private HubChatModals() {}

	static final class Chat implements HubModal {
		private static final SimpleDateFormat TIME = new SimpleDateFormat("HH:mm");
		private static final int LINE_H = 10;

		private final HubScreen hub;
		private final Session session;
		private final TwinlyScreen.TextField input = new TwinlyScreen.TextField(256, HubScreen::chatChar);
		private List<String[]> rows = List.of();
		private Session.@Nullable ChatLine builtLast;
		private int builtSize = -1;
		private float builtW;
		private int builtHeight;
		private List<Suggestion> completions = List.of();
		private @Nullable ClientPacketListener completionListener;
		private String completionInput = "";
		private int completionIndex;
		private int completionGeneration;
		private boolean completionPending;
		private boolean completionEmpty;

		Chat(HubScreen hub, Session session) {
			this.hub = hub;
			this.session = session;
			input.onEnter = this::send;
			input.onTab = this::complete;
			input.onChange = this::clearCompletions;
		}

		@Override
		public void opened() {
			session.unreadChat = 0;
			hub.focus(input);
			hub.scrollToEnd("chat");
		}

		@Override
		public int width() {
			return 460;
		}

		@Override
		public int height() {
			return 320;
		}

		@Override
		public boolean fitHeight() { return true; }

		@Override
		public void closed() {
			clearCompletions();
		}

		@Override
		public void tick() {
			if (completionListener != null && (session.closed || session.listener() != completionListener)) clearCompletions();
		}

		private void clearCompletions() {
			completionGeneration++;
			completions = List.of();
			completionListener = null;
			completionPending = false;
			completionEmpty = false;
		}

		private void complete() {
			ClientPacketListener listener = session.listener();
			if (!input.value.startsWith("/") || listener == null || !session.isPlayable()) return;
			if (completionListener == listener) {
				if (completionPending) return;
				if (!completions.isEmpty()) {
					selectCompletion((completionIndex + 1) % completions.size());
					return;
				}
			}
			clearCompletions();
			completionListener = listener;
			String text = input.value;
			completionInput = text;
			completionPending = true;
			int generation = completionGeneration;
			try {
				SessionManager.runIn(session, () -> {
					var reader = new StringReader(text);
					reader.skip();
					var dispatcher = listener.getCommands();
					var parsed = dispatcher.parse(reader, listener.getSuggestionsProvider());
					dispatcher.getCompletionSuggestions(parsed).orTimeout(5, TimeUnit.SECONDS).whenComplete((result, error) -> hub.mc().execute(() -> {
						if (generation != completionGeneration || session.closed || session.listener() != listener || !input.value.equals(text)) return;
						completionPending = false;
						completions = error == null && result != null ? result.getList().stream()
							.filter(suggestion -> suggestion.apply(text).length() <= input.maxLength).toList() : List.of();
						completionEmpty = completions.isEmpty();
						if (!completionEmpty) selectCompletion(0);
					}));
				});
			} catch (RuntimeException error) {
				completionPending = false;
				completionEmpty = true;
				TwinlyClient.LOGGER.warn("Could not complete a chat command for session {}", session.id, error);
			}
		}

		private void selectCompletion(int index) {
			if (index >= completions.size() || session.listener() != completionListener) return;
			completionIndex = index;
			input.value = completions.get(index).apply(completionInput);
		}

		private void send() {
			if (!hub.isModal(this) || input.value.isBlank()) return;
			if (session.say(input.value)) {
				input.value = "";
				clearCompletions();
			} else {
				Notifications.push(Notifications.Kind.WARN, L10n.t("twinly.chat.not_online", session.name()), L10n.t("twinly.chat.not_sent"));
			}
		}

		private void rebuild(List<Session.ChatLine> log, float w) {
			List<String[]> out = new ArrayList<>();
			float textW = w - Gfx.width("00:00", Gfx.R, 7) - 8;
			for (Session.ChatLine line : log) {
				List<String> wrapped = Gfx.wrapChat(line.text().getString(), Gfx.R, 7, textW);
				for (int i = 0; i < wrapped.size(); i++) {
					out.add(new String[] {i == 0 ? TIME.format(new Date(line.at())) : "", wrapped.get(i)});
				}
			}
			rows = out;
			builtLast = log.isEmpty() ? null : log.getLast();
			builtSize = log.size();
			builtW = w;
		}

		@Override
		public void draw(GuiGraphicsExtractor g, int x, int y, int w, int h) {
			session.unreadChat = 0;
			hub.modalHeader(g, x, y, w, L10n.t("twinly.chat.title", session.name()));
			int ix = x + 16, iw = w - 32;
			int top = y + 36, bottom = y + h - 39;
			boolean showCompletions = input.value.startsWith("/") && session.isPlayable();
			int visibleCompletions = showCompletions ? Math.min(Math.min(4, completions.size()), Math.max(0, (bottom - top - 30) / 14)) : 0;
			if (showCompletions) bottom -= 12 + visibleCompletions * 14;
			List<Session.ChatLine> log = session.chatLog();
			Session.@Nullable ChatLine last = log.isEmpty() ? null : log.getLast();
			int height = bottom - top;
			boolean contentChanged = last != builtLast || log.size() != builtSize || iw != builtW;
			if (contentChanged || height != builtHeight) {
				boolean follow = hub.atScrollEnd("chat", rows.size() * LINE_H, builtHeight);
				if (contentChanged) rebuild(log, iw);
				builtHeight = height;
				if (follow) hub.scrollToEnd("chat");
			}
			if (rows.isEmpty()) {
				Gfx.textCenter(g, L10n.t("twinly.chat.empty"), Gfx.R, 8, x + w / 2f, (top + bottom) / 2f, Theme.TEXT_DIM);
			} else {
				float timeW = Gfx.width("00:00", Gfx.R, 7) + 8;
				float off = hub.beginScroll(g, "chat", ix, top, iw, bottom - top, rows.size() * LINE_H);
				for (int i = 0; i < rows.size(); i++) {
					float ry = top + i * LINE_H - off;
					if (ry + LINE_H < top || ry > bottom) continue;
					String[] row = rows.get(i);
					if (!row[0].isEmpty()) Gfx.textMid(g, row[0], Gfx.R, 7, ix, ry + LINE_H / 2f, Theme.TEXT_MUTED);
					Gfx.textMid(g, row[1], Gfx.R, 7, ix + timeW, ry + LINE_H / 2f, Theme.TEXT);
				}
				hub.endScroll(g, "chat", ix, top, iw, bottom - top, ix + iw + 6);
			}
			if (showCompletions) {
				String hint = L10n.t(completionPending ? "twinly.chat.completion_wait" : completionEmpty ? "twinly.chat.completion_empty" : "twinly.chat.completion_hint");
				HubScreen.caption(g, hint, ix, bottom + 6);
				int start = Math.clamp(completionIndex - visibleCompletions + 1, 0, Math.max(0, completions.size() - visibleCompletions));
				for (int row = 0; row < visibleCompletions; row++) {
					int index = start + row, ry = bottom + 12 + row * 14;
					boolean selected = index == completionIndex;
					if (selected || hub.hovered(ix, ry, iw, 14)) Gfx.round(g, ix, ry, iw, 14, 4, selected ? Theme.ACCENT_SOFT : Theme.CONTROL_HOVER);
					Gfx.textMid(g, Gfx.ellipsize(completions.get(index).getText(), Gfx.R, 7, iw - 12), Gfx.R, 7, ix + 6, ry + 7, Theme.TEXT);
					hub.hit(ix, ry, iw, 14, () -> {
						selectCompletion(index);
						hub.focus(input);
					});
				}
			}
			boolean online = session.isPlayable() || session.isActive();
			int by = y + h - 30;
			String sendLabel = L10n.t("twinly.btn.send");
			int sw = hub.buttonWidth(sendLabel, Icon.SEND);
			hub.field(g, input, ix, by, iw - sw - 6, 20, L10n.t(online ? "twinly.chat.placeholder" : "twinly.chat.offline_placeholder"));
			hub.button(g, ix + iw - sw, by, sw, 20, sendLabel, Icon.SEND, TwinlyScreen.Style.PRIMARY, online && !input.value.isBlank(), this::send);
		}
	}

	static final class Broadcast implements HubModal {
		private final HubScreen hub;
		private final TwinlyScreen.TextField input = new TwinlyScreen.TextField(256, HubScreen::chatChar);
		private final Set<Session> skipped = Collections.newSetFromMap(new IdentityHashMap<>());

		Broadcast(HubScreen hub) {
			this.hub = hub;
			input.onEnter = this::sendDraft;
		}

		@Override
		public void opened() {
			hub.focus(input);
		}

		private List<Session> targets() {
			List<Session> list = new ArrayList<>();
			for (Session s : SessionManager.sessions()) {
				if (s.isPlayable() || (s.isActive() && !s.closed)) list.add(s);
			}
			return list;
		}

		private int chosen(List<Session> list) {
			int n = 0;
			for (Session s : list) {
				if (!skipped.contains(s)) n++;
			}
			return n;
		}

		@Override
		public int width() {
			return 340;
		}

		@Override
		public int height() {
			return 120 + Math.max(2, Math.min(7, targets().size())) * 22;
		}

		@Override public boolean fitHeight() { return true; }

		int chosenCount() { return chosen(targets()); }

		private void sendDraft() {
			if (hub.isModal(this)) send(input.value);
		}

		void send(String text) {
			if (text.isBlank()) return;
			int sent = 0;
			for (Session s : targets()) {
				if (!skipped.contains(s) && s.say(text)) sent++;
			}
			if (sent == 0) return;
			Notifications.push(Notifications.Kind.OK, L10n.t("twinly.notify.sent"), L10n.accounts(sent) + ": " + text.strip());
			hub.openModal(null);
		}

		@Override
		public void draw(GuiGraphicsExtractor g, int x, int y, int w, int h) {
			hub.modalHeader(g, x, y, w, L10n.t("twinly.broadcast.title"));
			int ix = x + 16, iw = w - 32;
			hub.field(g, input, ix, y + 38, iw, 20, L10n.t("twinly.chat.placeholder"));
			List<Session> list = targets();
			int yy = y + 66;
			HubScreen.caption(g, L10n.t("twinly.col.accounts"), ix, yy + 6);
			yy += 14;
			int listH = y + h - 40 - yy;
			float off = hub.beginScroll(g, "broadcast", ix, yy, iw, listH, list.size() * 22);
			for (int i = 0; i < list.size(); i++) {
				Session s = list.get(i);
				int ry = Math.round(yy + i * 22 - off);
				if (ry + 22 < yy || ry > yy + listH) continue;
				boolean on = !skipped.contains(s);
				boolean hov = hub.hovered(ix, ry, iw, 20);
				float t = hub.anim.to("bc:" + s.id, on ? 1f : hov ? 0.6f : 0f, 16f);
				Gfx.round(g, ix, ry, iw, 20, 5, ARGB.multiplyAlpha(0x12FFFFFF, t));
				hub.checkbox(g, "bc" + s.id, ix + 6, ry + 5, on);
				Faces.draw(g, Faces.skin(s), ix + 22, ry + 3, 14);
				Gfx.textMid(g, Gfx.ellipsize(s.name(), Gfx.R, 8, iw * 0.45f), Gfx.R, 8, ix + 42, ry + 10, Theme.TEXT);
				Gfx.textRight(g, Gfx.ellipsize(s.serverAddress(), Gfx.R, 7, iw * 0.4f), Gfx.R, 7, ix + iw - 8, ry + 10, Theme.TEXT_MUTED);
				hub.hit(ix, ry, iw, 20, () -> {
					if (!skipped.remove(s)) skipped.add(s);
				});
			}
			hub.endScroll(g, "broadcast", ix, yy, iw, listH);
			int n = chosen(list);
			String go = n == list.size() ? L10n.t("twinly.btn.send_all") : L10n.t("twinly.btn.send_count", n);
			int gw = hub.buttonWidth(go, Icon.SEND);
			hub.button(g, ix + iw - gw, y + h - 32, gw, 20, go, Icon.SEND, TwinlyScreen.Style.PRIMARY, n > 0 && !input.value.isBlank(), this::sendDraft);
			String presets = L10n.t("twinly.broadcast.presets");
			int pw = Math.min(hub.buttonWidth(presets, Icon.BOOKMARK), iw - gw - 6);
			hub.button(g, ix, y + h - 32, pw, 20, presets, Icon.BOOKMARK, TwinlyScreen.Style.SECONDARY, true,
				() -> hub.openModal(new HubBroadcastPresets(hub, this, input.value)));
		}
	}
}
