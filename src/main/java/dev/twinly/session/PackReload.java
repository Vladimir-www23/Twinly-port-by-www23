package dev.twinly.session;

import dev.twinly.diagnostics.SwitchDiagnostics.Kind;
import dev.twinly.diagnostics.SwitchDiagnostics;
import dev.twinly.mixin.MinecraftAccessor;
import dev.twinly.mixin.SimpleReloadInstanceAccessor;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ResourceLoadStateTracker;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.server.packs.resources.ReloadableResourceManager;
import net.minecraft.server.packs.resources.SimpleReloadInstance;
import net.minecraft.util.Unit;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

/** Background server pack reload without LoadingOverlay. */
public final class PackReload {
	/** How long after a switch a server pack reload counts as part of it (the download comes first). */
	private static final long QUIET_WINDOW_MS = 120_000;
	/** Longest the apply steps may hold the main thread before frames resume. */
	private static final long FREEZE_CAP_MS = 20_000;

	private static long quietUntil;
	private static @Nullable ReloadInstance current;
	private static @Nullable CompletableFuture<Unit> prepared;
	private static boolean applied;
	/** Server packs changed again while reloading. */
	private static boolean again;
	/** A vanilla reload asked for meanwhile; started when this one ends. */
	private static @Nullable CompletableFuture<Void> queued;

	private PackReload() {}

	static void sampleDiagnostics() {
		long remaining = Math.max(0, quietUntil - Util.getMillis());
		int state = remaining > 0 ? 1 : 0;
		if (current != null) {
			state |= 2;
			if (prepared != null && prepared.isDone()) state |= 4;
			if (applied) state |= 8;
		}
		if (again) state |= 16;
		if (queued != null) state |= 32;
		SwitchDiagnostics.mark(Kind.PACK_STATE, state);
		SwitchDiagnostics.mark(Kind.QUIET_REMAINING_MS, (int) Math.min(remaining, QUIET_WINDOW_MS));
	}

	/** The pack stack was swapped for an account switch. */
	static void allowQuiet() {
		quietUntil = Util.getMillis() + QUIET_WINDOW_MS;
	}

	static void onWorldClosed() {
		quietUntil = 0;
	}

	public static boolean busy() {
		return current != null;
	}

	/** DownloadedPackSource has the server packs ready and wants them loaded. */
	public static CompletableFuture<Void> serverPacksChanged(Minecraft mc) {
		if (current != null) {
			again = true;
			return CompletableFuture.completedFuture(null);
		}
		if (mc.level == null || Util.getMillis() > quietUntil || mc.gui.overlay() != null) return mc.reloadResourcePacks();
		start(mc);
		return CompletableFuture.completedFuture(null);
	}

	/** {@code Minecraft.reloadResourcePacks} while a quiet reload runs: wait for it. */
	public static CompletableFuture<Void> queueVanilla() {
		if (queued == null) queued = new CompletableFuture<>();
		return queued;
	}

	private static void start(Minecraft mc) {
		SwitchDiagnostics.mark(Kind.QUIET_RELOAD_BEGIN);
		mc.getResourcePackRepository().reload();
		List<PackResources> packs = mc.getResourcePackRepository().openAllSelected();
		((MinecraftAccessor) mc).twinly$reloadStateTracker().startReload(ResourceLoadStateTracker.ReloadReason.MANUAL, packs);
		ReloadInstance r = ((ReloadableResourceManager) mc.getResourceManager())
			.createReload(Util.backgroundExecutor().forName("resourceLoad"), mc, CompletableFuture.completedFuture(Unit.INSTANCE), packs);
		current = r;
		prepared = r instanceof SimpleReloadInstance<?> s ? ((SimpleReloadInstanceAccessor) s).twinly$allPreparations() : null;
		applied = false;
	}

	/** Main thread, every frame right after the queued tasks ran. */
	public static void frame(Minecraft mc) {
		ReloadInstance r = current;
		if (r == null) return;
		CompletableFuture<Unit> p = prepared;
		if (!applied && !r.isDone() && (p == null || p.isDone())) {
			// Apply steps are queued on the main thread now: run them all before the next frame.
			applied = true;
			SwitchDiagnostics.mark(Kind.QUIET_RELOAD_APPLY);
			long end = Util.getMillis() + FREEZE_CAP_MS;
			long start = SwitchDiagnostics.startTimer();
			mc.managedBlock(() -> r.isDone() || Util.getMillis() > end);
			if (start != 0) SwitchDiagnostics.finishTimer(r.isDone() ? Kind.QUIET_RELOAD_WAIT : Kind.QUIET_RELOAD_WAIT_CAP, start);
		}
		if (r.isDone()) finish(mc, r);
	}

	private static void finish(Minecraft mc, ReloadInstance r) {
		current = null;
		prepared = null;
		try {
			r.checkExceptions();
		} catch (Throwable t) {
			SwitchDiagnostics.mark(Kind.QUIET_RELOAD_FAILURE);
			again = false;
			// As vanilla: drop the selected packs and reload with the loading screen.
			if (mc.getResourcePackRepository().getSelectedIds().size() > 1) mc.clearResourcePacksOnError(t, null, null);
			else Util.throwAsRuntime(t);
			startQueued(mc);
			return;
		}
		mc.levelExtractor.allChanged();
		((MinecraftAccessor) mc).twinly$reloadStateTracker().finishReload();
		mc.getDownloadedPackSource().onReloadSuccess();
		SwitchDiagnostics.mark(Kind.QUIET_RELOAD_SUCCESS);
		if (mc.gui.screen() != null) mc.gui.screen().init(mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
		if (again) {
			again = false;
			start(mc);
			return;
		}
		startQueued(mc);
	}

	private static void startQueued(Minecraft mc) {
		CompletableFuture<Void> q = queued;
		if (q == null) return;
		queued = null;
		mc.reloadResourcePacks().thenRun(() -> q.complete(null));
	}

	/** The game is closing: let a running reload end before resources are freed. */
	public static void shutdown(Minecraft mc) {
		ReloadInstance r = current;
		if (r == null) return;
		long end = Util.getMillis() + 10_000;
		mc.managedBlock(() -> r.isDone() || Util.getMillis() > end);
		current = null;
		prepared = null;
		queued = null;
	}
}
