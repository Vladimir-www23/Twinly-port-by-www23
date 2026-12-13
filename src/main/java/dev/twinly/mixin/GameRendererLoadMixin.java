package dev.twinly.mixin;

import dev.twinly.diagnostics.SwitchDiagnostics;
import dev.twinly.diagnostics.SwitchDiagnostics.Kind;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.twinly.session.SessionLoad;
import dev.twinly.session.SessionManager;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(GameRenderer.class)
public abstract class GameRendererLoadMixin {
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
