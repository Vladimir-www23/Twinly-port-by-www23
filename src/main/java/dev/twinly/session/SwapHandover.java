package dev.twinly.session;

import dev.twinly.L10n;
import dev.twinly.TwinlyConfig;
import dev.twinly.compat.JourneyMapCompat;
import dev.twinly.diagnostics.SwitchDiagnostics;
import dev.twinly.diagnostics.SwitchDiagnostics.Kind;
import dev.twinly.session.HandoverGate.Result;
import dev.twinly.ui.Notifications;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;

/**
 * A short, opaque, non-pausing screen while vanilla builds the newly activated world. Vanilla
 * keeps ticking/rendering, consumes packets, and replays deferred terrain at its ordinary budget.
 * There is no synchronous fence, extra wait loop or held connection. A real GUI/reload/respawn can
 * interrupt this screen and no stale timer can change the next world.
 */
public final class SwapHandover {
	private SwapHandover() {}

	static boolean begin(Minecraft mc, Session target) {
		if (!TwinlyConfig.get().experimentalSwapHandover || mc.level == null || mc.player == null
				|| target.closed || mc.gui.screen() != null || mc.gui.overlay() != null) return false;
		var screen = new TransitionScreen(target, mc.level, mc.player, System.nanoTime());
		mc.gui.setScreen(screen); // Vanilla releases the mouse and every key; this screen owns no inputs or controls.
		if (mc.gui.screen() != screen) return false;
		SwitchDiagnostics.mark(Kind.HANDOVER_BEGIN, 0, target.id);
		return true;
	}

	public static boolean visible(Minecraft mc) {
		return mc.gui.screen() instanceof TransitionScreen;
	}

	/** Invoked after the ordinary render/tick loop; no work or allocation when the option is off. */
	public static void frame(Minecraft mc) {
		if (!(mc.gui.screen() instanceof TransitionScreen screen)) return;
		long now = System.nanoTime();
		// Only the same foreground world/player may satisfy this gate.
		boolean ownsTarget = TwinlyConfig.get().experimentalSwapHandover && SessionManager.active() == screen.owner
			&& !screen.owner.closed && !screen.owner.reconfiguring && mc.level == screen.level && mc.player == screen.player
			&& mc.gui.overlay() == null;
		Result outcome = screen.gate.frame(now, ownsTarget,
			ownsTarget && !screen.gate.expired(now) && terrainReady(mc, screen.owner));
		if (outcome == Result.WAIT || !mc.isRunning()) return;
		if (mc.gui.screen() != screen) return;
		screen.outcome = outcome;
		KeyMapping.releaseAll();
		// Vanilla restores death/title/chat as appropriate; never reinstate a captured screen.
		mc.gui.setScreen(null);
		if (SessionManager.active() == screen.owner && !screen.owner.closed) Notifications.switched(screen.owner);
	}

	private static boolean terrainReady(Minecraft mc, Session session) {
		if (PackReload.busy() || mc.level == null || mc.player == null
				|| JourneyMapCompat.experimentalHandoverPending()) return false;
		var center = mc.player.chunkPosition();
		if (!mc.level.getChunkSource().hasChunk(center.x(), center.z()) || session.deferred.hasPending(center)) return false;
		try {
			// Same public counter already used by Twinly diagnostics (also overridden by Sodium).
			// A positive count is a heuristic, not proof every final mesh has been uploaded.
			return mc.levelExtractor.countRenderedSections() > 0;
		} catch (RuntimeException | LinkageError unsupported) {
			return false;
		}
	}

	private static final class TransitionScreen extends Screen {
		final Session owner;
		final ClientLevel level;
		final LocalPlayer player;
		final HandoverGate gate;
		Result outcome = Result.INTERRUPTED;

		TransitionScreen(Session owner, ClientLevel level, LocalPlayer player, long now) {
			super(L10n.c("twinly.handover.waiting"));
			this.owner = owner;
			this.level = level;
			this.player = player;
			this.gate = new HandoverGate(now);
		}

		@Override public boolean isPauseScreen() { return false; }
		@Override public boolean shouldCloseOnEsc() { return false; }

		@Override public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float delta) {
			// The target must not become visible before gameplay is enabled. Don't blur (render cost).
			g.fill(0, 0, width, height, 0xFF151820);
		}

		@Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
			var title = getTitle();
			g.text(font, title, (width - font.width(title)) / 2, height / 2 - 5, 0xFFEDEFF3);
		}

		@Override public void removed() {
			SwitchDiagnostics.mark(Kind.HANDOVER_END, outcome.code, owner.id);
			super.removed();
		}
	}
}
