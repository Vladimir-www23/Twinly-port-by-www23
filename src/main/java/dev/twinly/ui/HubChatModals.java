package dev.twinly.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.suggestion.Suggestion;
import dev.twinly.L10n;
import dev.twinly.TwinlyClient;
import dev.twinly.TwinlyConfig;
import dev.twinly.session.ChatRecipient;
import dev.twinly.session.SessionChat;
import dev.twinly.session.Session;
import dev.twinly.session.SessionManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.protocol.common.ServerboundCustomClickActionPacket;
import net.minecraft.util.ARGB;
import net.minecraft.util.StringUtil;
import org.jspecify.annotations.Nullable;

final class HubChatModals {
	private HubChatModals() {}

	static final class Chat implements HubModal {
		private final HubScreen hub;
		private final Session session;
		private final ChatRecipient recipient;
		private List<String> recall;
		private int recallIndex;
		private String typed = "";
		private final TwinlyScreen.TextField input = new TwinlyScreen.TextField(256, HubScreen::chatChar);
		private final StyledChatLog history;
		private final PercentControl.Slider chatScale;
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
			recipient = new ChatRecipient(session);
			history = new StyledChatLog(hub);
			chatScale = new PercentControl.Slider(hub, value -> TwinlyConfig.get().chatScalePercent = value);
			input.onEnter = this::send;
			input.onTab = this::complete;
			input.onChange = () -> { clearCompletions(); recall = null; };
		}

		@Override
		public void opened() {
			hub.focus(input);
			hub.scrollToEnd("chat");
		}

		@Override
		public int width() {
			return Math.max(460, hub.uiW - 32);
		}

		@Override
		public int height() {
			return Math.max(320, hub.uiH - 32);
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
			if (!input.value.startsWith("/") || listener == null || recipient.session() == null || SessionChat.sensitive(input.value)) return;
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
				TwinlyClient.LOGGER.warn("Could not complete a chat command for session {}", session.id);
			}
		}

		private void selectCompletion(int index) {
			if (index >= completions.size() || session.listener() != completionListener) return;
			completionIndex = index;
			input.value = completions.get(index).apply(completionInput);
		}

		private void send() {
			if (!hub.isModal(this) || input.value.isBlank()) return;
			if (recipient.send(input.value, true)) {
				recall = null;
				input.value = "";
				clearCompletions();
			} else {
				Notifications.push(Notifications.Kind.WARN, L10n.t("twinly.chat.not_online", session.name()), L10n.t("twinly.chat.not_sent"));
			}
		}

		private void insert(String text, boolean replace) {
			String clean = StringUtil.filterText(text);
			input.value = StringUtil.trimChatMessage(replace ? clean : input.value + clean);
			clearCompletions();
			hub.focus(input);
		}

		boolean key(net.minecraft.client.input.KeyEvent event) {
			if (hub.focused == input && session.history() != null && (event.key() == InputConstants.KEY_UP || event.key() == InputConstants.KEY_DOWN)) {
				if (recall == null) {
					recall = session.history().recent();
					recallIndex = recall.size();
					typed = input.value;
				}
				recallIndex = Math.clamp(recallIndex + (event.key() == InputConstants.KEY_UP ? -1 : 1), 0, recall.size());
				input.value = recallIndex == recall.size() ? typed : recall.get(recallIndex);
				clearCompletions();
				return true;
			}
			if (event.key() == InputConstants.KEY_M && event.hasControlDown() && session.unreadChat > 0) {
				history.nextMention(session);
				return true;
			}
			return false;
		}

		boolean click(MouseButtonEvent event) {
			if (event.button() != InputConstants.MOUSE_BUTTON_LEFT || hub.dragging(chatScale)
					|| hub.mc().gui.screen() != hub || !hub.isModal(this) || SessionManager.inBackground()) return false;
			var hit = history.find(event);
			if (hit == null) return false;
			var style = hit.style();
			var listener = session.listener();
			var player = session.player();
			if (listener == null || player == null || !hit.line().from(listener) || !session.isPlayable()
					|| session.closed || player.connection != listener || !listener.getConnection().isConnected()
					|| SessionManager.byConnection(listener.getConnection()) != session) return true;

			// A Shift-click inserts text only. It must not fall through to a command.
			if (event.hasShiftDown()) {
				if (style.getInsertion() != null) insert(style.getInsertion(), false);
				return true;
			}
			switch (style.getClickEvent()) {
				case ClickEvent.SuggestCommand suggest -> insert(suggest.command(), true);
				case ClickEvent.RunCommand run -> {
					String command = Commands.trimOptionalPrefix(run.command());
					if (player.chatAbilities().canSendCommands() && !command.isBlank() && command.length() <= 256
							&& command.equals(StringUtil.filterText(command))) {
						// The selected listener owns the command tree, outgoing packet and
						// confirmation callback. Keep the confirmation screen on the visible
						// UI thread; runIn would park that screen in the other account.
						listener.sendUnattendedCommand(command, hub);
					}
				}
				case ClickEvent.OpenUrl link -> {
					String scheme = link.uri().getScheme();
					if ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme)) hub.openChatLink(link.uri());
				}
				case ClickEvent.CopyToClipboard copy -> hub.mc().keyboardHandler.setClipboard(copy.value());
				case ClickEvent.Custom custom -> {
					if (!custom.id().equals(ChatComponent.QUEUE_EXPAND_ID)
							&& !custom.id().equals(ChatComponent.GO_TO_RESTRICTIONS_SCREEN)) {
						listener.send(new ServerboundCustomClickActionPacket(custom.id(), custom.payload()));
					}
				}
				case ClickEvent.ShowDialog dialog -> {
					// A vanilla dialog can submit further actions through the visible player.
					if (session.isActive()) listener.showDialog(dialog.dialog(), hub);
				}
				case null, default -> { /* Never open local files or route a book action to another UI. */ }
			}
			return true;
		}

		private void header(GuiGraphicsExtractor g, int x, int y, int w) {
			int right = x + w - 36;
			int track = Math.clamp(w / 6, 44, 86);
			int left = right - track - 77;
			String label = L10n.t("twinly.hud_edit.scale");
			int labelWidth = Math.round(Gfx.width(label, Gfx.S, 7));
			if (left - labelWidth > x + 128) {
				HubScreen.captionRight(g, label, left - 6, y + 18);
				left -= labelWidth + 6;
			}
			if (session.unreadChat > 0) {
				String count = String.valueOf(session.unreadChat);
				int labelW = (int) Math.ceil(Gfx.width(count, Gfx.S, 8));
				left -= 30 + labelW;
				boolean over = hub.hovered(left, y + 7, labelW + 24, 22);
				Gfx.circle(g, left + 10, y + 18, 10, over ? Theme.ACCENT_HI : Theme.ACCENT);
				Gfx.textCenter(g, "@", Gfx.S, 10, left + 10, y + 18, 0xFFFFFFFF);
				Gfx.textMid(g, count, Gfx.S, 8, left + 23, y + 18, Theme.TEXT);
				if (over) hub.tooltip(L10n.t("twinly.chat.next_mention"));
				hub.hit(left, y + 7, labelW + 24, 22, () -> {
					history.nextMention(session);
					hub.focus(input);
				});
			}
			String title = L10n.t("twinly.chat.title", session.name());
			hub.modalHeader(g, x, y, w, Gfx.ellipsize(title, Gfx.S, 10, Math.max(1, left - x - 24)));
			chatScale.draw(g, right, y + 18, track, TwinlyConfig.get().chatScalePercent);
		}

		@Override
		public void draw(GuiGraphicsExtractor g, int x, int y, int w, int h) {
			header(g, x, y, w);
			int ix = x + 16, iw = w - 32;
			int top = y + 36, bottom = y + h - 39;
			boolean showCompletions = input.value.startsWith("/") && session.isPlayable();
			int visibleCompletions = showCompletions ? Math.min(Math.min(4, completions.size()), Math.max(0, (bottom - top - 30) / 14)) : 0;
			if (showCompletions) bottom -= 12 + visibleCompletions * 14;
			history.draw(g, session, ix, top, iw, bottom - top);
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
			boolean online = recipient.session() != null;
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
			Notifications.push(Notifications.Kind.OK, L10n.t("twinly.notify.sent"), L10n.accounts(sent) + (SessionChat.sensitive(text) ? "" : ": " + text.strip()));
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
				HubScreen.nameAndAddress(g, s.name(), Gfx.R, s.serverAddress(), ix + 42, ix + iw - 8, ry + 10);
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
