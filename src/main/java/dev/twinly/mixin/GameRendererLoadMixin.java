package dev.twinly.mixin;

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
		SessionLoad.begin(SessionManager.active());
		try {
			original.call();
		} finally {
			SessionLoad.end();
		}
	}
}
