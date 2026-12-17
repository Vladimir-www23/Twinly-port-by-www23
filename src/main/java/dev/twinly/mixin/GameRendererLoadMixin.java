package dev.twinly.mixin;

import dev.twinly.diagnostics.SwitchDiagnostics;
import dev.twinly.diagnostics.SwitchDiagnostics.Kind;
import dev.twinly.diagnostics.SwitchDiagnostics.Phase;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.twinly.session.SessionLoad;
import dev.twinly.session.SessionManager;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class GameRendererLoadMixin {
	private static final String TWINLY_GUI = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V";
	private static final String TWINLY_GUI_261 = "Lnet/minecraft/client/gui/render/GuiRenderer;render(Lcom/mojang/blaze3d/buffers/GpuBufferSlice;)V";
	@Unique private long twinly$extract, twinly$world, twinly$gui;

	@Inject(method = "extract", at = @At("HEAD"), require = 0)
	private void twinly$beforeExtract(CallbackInfo ci) {
		twinly$extract = SwitchDiagnostics.startTimer();
	}

	@Inject(method = "extract", at = @At("RETURN"), require = 0)
	private void twinly$afterExtract(CallbackInfo ci) {
		SwitchDiagnostics.finishPhase(Phase.EXTRACT, twinly$extract);
	}

	@Inject(method = "renderLevel", at = @At("HEAD"), require = 0)
	private void twinly$beforeWorld(CallbackInfo ci) {
		twinly$world = SwitchDiagnostics.startTimer();
	}

	@Inject(method = "renderLevel", at = @At("RETURN"), require = 0)
	private void twinly$afterWorld(CallbackInfo ci) {
		SwitchDiagnostics.finishPhase(Phase.WORLD, twinly$world);
	}

	@Inject(method = "render", require = 0, at = {
		@At(value = "INVOKE", target = TWINLY_GUI),
		@At(value = "INVOKE", target = TWINLY_GUI_261)})
	private void twinly$beforeGui(CallbackInfo ci) {
		twinly$gui = SwitchDiagnostics.startTimer();
	}

	@Inject(method = "render", require = 0, at = {
		@At(value = "INVOKE", target = TWINLY_GUI, shift = At.Shift.AFTER),
		@At(value = "INVOKE", target = TWINLY_GUI_261, shift = At.Shift.AFTER)})
	private void twinly$afterGui(CallbackInfo ci) {
		SwitchDiagnostics.finishPhase(Phase.GUI, twinly$gui);
	}

	@WrapMethod(method = "render")
	private void twinly$measureForegroundRender(Operation<Void> original) {
		long renderStart = SwitchDiagnostics.startTimer();
		SessionLoad.begin(SessionManager.active());
		try {
			original.call();
		} finally {
			SessionLoad.end();
			SwitchDiagnostics.finishTimer(Kind.GAME_RENDER, renderStart);
		}
	}
}
