package dev.twinly.mixin;

import dev.twinly.session.PackReload;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.server.DownloadedPackSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(DownloadedPackSource.class)
public abstract class DownloadedPackSourceMixin {
	/** Server packs are ready: after an account switch Twinly reloads them without the loading screen. */
	@Redirect(method = "startReload", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;reloadResourcePacks()Ljava/util/concurrent/CompletableFuture;"))
	private CompletableFuture<Void> twinly$reload(Minecraft mc) {
		return PackReload.serverPacksChanged(mc);
	}
}
