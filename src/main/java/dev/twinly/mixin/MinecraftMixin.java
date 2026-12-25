package dev.twinly.mixin;

import dev.twinly.diagnostics.SwitchDiagnostics;
import dev.twinly.diagnostics.SwitchDiagnostics.Kind;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.twinly.session.ChunkDeferral;
import dev.twinly.session.LanWorld;
import dev.twinly.session.PackReload;
import dev.twinly.session.SessionLoad;
import dev.twinly.session.SessionDiagnostics;
import dev.twinly.session.SessionManager;
import dev.twinly.session.SwapHandover;
import dev.twinly.session.Session;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keeps background sessions away from the global screen, renderer and world teardown. */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
	@Shadow public @Nullable ClientLevel level;
	@Shadow public @Nullable LocalPlayer player;
	@Shadow public @Nullable MultiPlayerGameMode gameMode;

	@Shadow public abstract @Nullable ClientPacketListener getConnection();

	@Shadow public abstract boolean isRunning();

	// Keep the actual integrated server installed for vanilla saving, ticks and shutdown.
	// Only the remote session should get multiplayer menus, pause behavior and packet handling.
	@Inject(method = {"isLocalServer", "hasSingleplayerServer"}, at = @At("HEAD"), cancellable = true)
	private void twinly$remoteNotLocal(CallbackInfoReturnable<Boolean> cir) {
		if (LanWorld.remoteContext((Minecraft) (Object) this)) cir.setReturnValue(false);
	}

	@Inject(method = "isMultiplayerServer", at = @At("HEAD"), cancellable = true)
	private void twinly$remoteMultiplayer(CallbackInfoReturnable<Boolean> cir) {
		if (LanWorld.remoteContext((Minecraft) (Object) this)) cir.setReturnValue(true);
	}

	@Inject(method = "getSingleplayerServer", at = @At("HEAD"), cancellable = true)
	private void twinly$localOnlyForItsOwnSession(CallbackInfoReturnable<IntegratedServer> cir) {
		if (LanWorld.remoteContext((Minecraft) (Object) this)) cir.setReturnValue(null);
	}

	@Inject(method = "disconnectFromWorld", at = @At("HEAD"), cancellable = true)
	private void twinly$leaveServerOnly(Component reason, CallbackInfo ci) {
		if (SessionManager.leaveRemoteOnly(reason)) ci.cancel();
	}

	@Inject(method = "setLevel", at = @At("HEAD"), cancellable = true)
	private void twinly$setLevel(ClientLevel clientLevel, CallbackInfo ci) {
		if (SessionManager.inBackground()) {
			this.level = clientLevel;
			ci.cancel();
		}
	}

	@Inject(method = "setScreenAndShow", at = @At("HEAD"), cancellable = true)
	private void twinly$setScreenAndShow(Screen screen, CallbackInfo ci) {
		if (SessionManager.inBackground()) {
			SessionManager.onBackgroundScreen(screen);
			ci.cancel();
		}
	}

	@Inject(method = "setCameraEntity", at = @At("HEAD"), cancellable = true)
	private void twinly$setCameraEntity(@Nullable Entity entity, CallbackInfo ci) {
		if (SessionManager.inBackground()) {
			((Minecraft) (Object) this).gameRenderer.mainCamera().entity = entity;
			ci.cancel();
		}
	}

	@Inject(method = "disconnect(Lnet/minecraft/client/gui/screens/Screen;ZZ)V", at = @At("HEAD"), cancellable = true)
	private void twinly$disconnect(Screen screen, boolean keepResourcePacks, boolean stopSound, CallbackInfo ci) {
		if (SessionManager.inBackground()) {
			// A background session must never tear down the world the player is looking at.
			ci.cancel();
			return;
		}
		if (SessionManager.leaveRemoteOnly(ClientLevel.DEFAULT_QUIT_MESSAGE)) {
			ci.cancel();
			return;
		}
		SessionManager.onForegroundDisconnect();
	}

	@Inject(method = "clearClientLevel", at = @At("HEAD"), cancellable = true)
	private void twinly$clearClientLevel(Screen screen, CallbackInfo ci) {
		if (SessionManager.inBackground()) {
			// Server sent a background session back to configuration (e.g. proxy server switch).
			ClientPacketListener listener = this.getConnection();
			if (listener != null) listener.clearLevel();
			dev.twinly.session.ChunkDeferral.onNewWorld();
			this.gameMode = null;
			this.level = null;
			this.player = null;
			((Minecraft) (Object) this).gameRenderer.mainCamera().entity = null;
			ci.cancel();
		}
	}

	@Inject(method = "exitWorldAndClose", at = @At("HEAD"))
	private void twinly$exitWorldAndClose(CallbackInfo ci) {
		SessionManager.shutdown();
		PackReload.shutdown((Minecraft) (Object) this);
	}

	/**
	 * No reload while the game closes (leaving the server pops its packs): font loading on worker
	 * threads would race the FreeType shutdown. And none beside a Twinly background reload.
	 */
	@Inject(method = "reloadResourcePacks(ZLnet/minecraft/client/GameLoadCookie;)Ljava/util/concurrent/CompletableFuture;", at = @At("HEAD"), cancellable = true)
	private void twinly$reloadResourcePacks(CallbackInfoReturnable<CompletableFuture<Void>> cir, @Local(argsOnly = true) boolean recovery) {
		SwitchDiagnostics.mark(Kind.VANILLA_RELOAD_REQUEST);
		if (!isRunning()) cir.setReturnValue(CompletableFuture.completedFuture(null));
		else if (!recovery && PackReload.busy()) cir.setReturnValue(PackReload.queueVanilla());
	}

	@Unique private long twinly$visibilityRetry;

	@Inject(method = "runTick", at = @At("HEAD"))
	private void twinly$frameStart(boolean advance, CallbackInfo ci) {
		if (!SwitchDiagnostics.enabled()) return;
		int foreground = level == null ? 0 : SessionDiagnostics.owner(SessionManager.active());
		Minecraft mc = (Minecraft) (Object) this;
		int state = foreground > 0 && player != null ? 1 : 0;
		if (mc.isWindowActive()) state |= 2;
		if (mc.mouseHandler.isMouseGrabbed()) state |= 4;
		if (mc.isPaused()) state |= 8;
		if (mc.gui.screen() != null) state |= 16;
		if (mc.gui.overlay() != null) state |= 32;
		if (mc.getFramerateLimitTracker().isHeavilyThrottled()) state |= 64;
		if (advance) state |= 128;
		if (!SwitchDiagnostics.frame(foreground, SwitchDiagnostics.focusedPlay(state))) return;
		SwitchDiagnostics.mark(Kind.INPUT_STATE, state, foreground);
		try {
			SessionDiagnostics.sample();
			if (level == null) return;
			if (foreground > 0 && player != null) {
				var center = player.chunkPosition();
				boolean present = level.getChunkSource().hasChunk(center.x(), center.z());
				SwitchDiagnostics.mark(Kind.CENTER_AVAILABLE, present ? 1 : 0, foreground);
			}
		} catch (RuntimeException | LinkageError unsupported) {
			SwitchDiagnostics.mark(Kind.CLIENT_SAMPLE_UNAVAILABLE, 0, foreground);
			return;
		}
		// Sodium overrides this same public counter. Neither count proves that pixels
		// from the new world have reached the monitor or that its meshes are complete.
		long now = System.nanoTime();
		if (twinly$visibilityRetry != 0 && now < twinly$visibilityRetry) {
			SwitchDiagnostics.mark(Kind.VISIBILITY_UNAVAILABLE, 1, foreground);
			return;
		}
		try {
			int visible = mc.levelExtractor.countRenderedSections();
			boolean sodium = net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("sodium");
			SwitchDiagnostics.mark(sodium ? Kind.SODIUM_VISIBLE : Kind.VISIBLE_SECTIONS, visible, foreground);
		} catch (RuntimeException | LinkageError unsupported) {
			twinly$visibilityRetry = now + 1_000_000_000L;
			SwitchDiagnostics.mark(Kind.VISIBILITY_UNAVAILABLE, 0, foreground);
		} finally {
			long elapsed = System.nanoTime() - now;
			if (elapsed >= 2_000_000L) {
				twinly$visibilityRetry = now + 1_000_000_000L;
				SwitchDiagnostics.slowSession(Kind.SLOW_VISIBILITY_SAMPLE, elapsed, foreground);
			}
		}
	}

	@Inject(method = "runTick", at = @At("RETURN"))
	private void twinly$finishHandover(boolean advance, CallbackInfo ci) {
		SwapHandover.frame((Minecraft) (Object) this);
	}

	@Unique private long twinly$phaseStart;

	@Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/network/PacketProcessor;processQueuedPackets()V"))
	private void twinly$beforePackets(boolean advance, CallbackInfo ci) {
		twinly$phaseStart = SwitchDiagnostics.startTimer();
	}

	@Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;runAllTasks()V"))
	private void twinly$beforeTasks(boolean advance, CallbackInfo ci) {
		SwitchDiagnostics.finishSlowTimer(Kind.SLOW_PACKETS, twinly$phaseStart);
		twinly$phaseStart = SwitchDiagnostics.startTimer();
	}

	@Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;runAllTasks()V", shift = At.Shift.AFTER))
	private void twinly$packReload(boolean advance, CallbackInfo ci) {
		Minecraft mc = (Minecraft) (Object) this;
		SwitchDiagnostics.finishSlowTimer(Kind.SLOW_TASKS, twinly$phaseStart);
		PackReload.frame(mc);
		ChunkDeferral.replayFrame(mc);
	}

	@WrapMethod(method = "tick")
	private void twinly$tickSessions(Operation<Void> original) {
		Session session = SessionManager.active();
		long started = System.nanoTime();
		SessionLoad.begin(session);
		try {
			original.call();
		} finally {
			SessionLoad.end();
		}
		SessionManager.recordForegroundTick(session, System.nanoTime() - started);
		SwitchDiagnostics.finishSlowTimer(Kind.SLOW_TICK, started);
		long backgroundStart = SwitchDiagnostics.startTimer();
		SessionManager.tickBackground();
		SwitchDiagnostics.finishSlowTimer(Kind.SLOW_BACKGROUND, backgroundStart);
	}
}
