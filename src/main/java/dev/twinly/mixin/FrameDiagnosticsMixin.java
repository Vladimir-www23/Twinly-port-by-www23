package dev.twinly.mixin;

import dev.twinly.diagnostics.SwitchDiagnostics;
import dev.twinly.diagnostics.SwitchDiagnostics.Phase;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Time individual calls, not the gaps between hooks. Optional because third-party
 * renderers may replace a call. These string descriptors never link a client to
 * another version's rendering classes: RenderPearl (26.3), Blaze3D (26.2) or
 * the older combined flip (26.1).
 */
@Mixin(Minecraft.class)
public abstract class FrameDiagnosticsMixin {
	private static final String TWINLY_ACQUIRE = "Lcom/mojang/renderpearl/api/device/GpuSurface;acquireNextTexture()V";
	private static final String TWINLY_ACQUIRE_262 = "Lcom/mojang/blaze3d/systems/GpuSurface;acquireNextTexture()V";
	private static final String TWINLY_TASKS = "Lcom/mojang/blaze3d/systems/RenderSystem;executePendingTasks()V";
	private static final String TWINLY_SUBMIT = "Lcom/mojang/renderpearl/api/commands/CommandEncoder;submit()V";
	private static final String TWINLY_SUBMIT_262 = "Lcom/mojang/blaze3d/systems/CommandEncoder;submit()V";
	private static final String TWINLY_PRESENT = "Lcom/mojang/renderpearl/api/device/GpuSurface;present()V";
	private static final String TWINLY_PRESENT_262 = "Lcom/mojang/blaze3d/systems/GpuSurface;present()V";
	private static final String TWINLY_FLIP_261 = "Lcom/mojang/blaze3d/systems/RenderSystem;flipFrame(Lcom/mojang/blaze3d/TracyFrameCapture;)V";
	private static final String TWINLY_LIMIT = "Lnet/minecraft/client/FramerateLimiter;limitDisplayFPS(I)V";

	@Unique private long twinly$acquire, twinly$renderTasks, twinly$submit, twinly$present, twinly$limit;

	@Inject(method = "renderFrame", require = 0, at = {
		@At(value = "INVOKE", target = TWINLY_ACQUIRE),
		@At(value = "INVOKE", target = TWINLY_ACQUIRE_262)})
	private void twinly$beforeAcquire(CallbackInfo ci) {
		twinly$acquire = SwitchDiagnostics.startTimer();
	}

	@Inject(method = "renderFrame", require = 0, at = {
		@At(value = "INVOKE", target = TWINLY_ACQUIRE, shift = At.Shift.AFTER),
		@At(value = "INVOKE", target = TWINLY_ACQUIRE_262, shift = At.Shift.AFTER)})
	private void twinly$afterAcquire(CallbackInfo ci) {
		SwitchDiagnostics.finishPhase(Phase.ACQUIRE, twinly$acquire);
	}

	@Inject(method = "renderFrame", require = 0, at = @At(value = "INVOKE", target = TWINLY_TASKS))
	private void twinly$beforeRenderTasks(CallbackInfo ci) {
		twinly$renderTasks = SwitchDiagnostics.startTimer();
	}

	@Inject(method = "renderFrame", require = 0, at = @At(value = "INVOKE", target = TWINLY_TASKS, shift = At.Shift.AFTER))
	private void twinly$afterRenderTasks(CallbackInfo ci) {
		SwitchDiagnostics.finishPhase(Phase.RENDER_TASKS, twinly$renderTasks);
	}

	@Inject(method = "renderFrame", require = 0, at = {
		@At(value = "INVOKE", target = TWINLY_SUBMIT),
		@At(value = "INVOKE", target = TWINLY_SUBMIT_262)})
	private void twinly$beforeSubmit(CallbackInfo ci) {
		twinly$submit = SwitchDiagnostics.startTimer();
	}

	@Inject(method = "renderFrame", require = 0, at = {
		@At(value = "INVOKE", target = TWINLY_SUBMIT, shift = At.Shift.AFTER),
		@At(value = "INVOKE", target = TWINLY_SUBMIT_262, shift = At.Shift.AFTER)})
	private void twinly$afterSubmit(CallbackInfo ci) {
		SwitchDiagnostics.finishPhase(Phase.SUBMIT, twinly$submit);
	}

	@Inject(method = "renderFrame", require = 0, at = {
		@At(value = "INVOKE", target = TWINLY_PRESENT),
		@At(value = "INVOKE", target = TWINLY_PRESENT_262),
		@At(value = "INVOKE", target = TWINLY_FLIP_261)})
	private void twinly$beforePresent(CallbackInfo ci) {
		twinly$present = SwitchDiagnostics.startTimer();
	}

	@Inject(method = "renderFrame", require = 0, at = {
		@At(value = "INVOKE", target = TWINLY_PRESENT, shift = At.Shift.AFTER),
		@At(value = "INVOKE", target = TWINLY_PRESENT_262, shift = At.Shift.AFTER),
		@At(value = "INVOKE", target = TWINLY_FLIP_261, shift = At.Shift.AFTER)})
	private void twinly$afterPresent(CallbackInfo ci) {
		SwitchDiagnostics.finishPhase(Phase.PRESENT, twinly$present);
	}

	@Inject(method = "renderFrame", require = 0, at = @At(value = "INVOKE", target = TWINLY_LIMIT))
	private void twinly$beforeLimit(CallbackInfo ci) {
		twinly$limit = SwitchDiagnostics.startTimer();
	}

	@Inject(method = "renderFrame", require = 0, at = @At(value = "INVOKE", target = TWINLY_LIMIT, shift = At.Shift.AFTER))
	private void twinly$afterLimit(CallbackInfo ci) {
		SwitchDiagnostics.finishPhase(Phase.LIMIT, twinly$limit);
	}
}
