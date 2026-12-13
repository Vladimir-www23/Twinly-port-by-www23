package dev.twinly.mixin;

import dev.twinly.session.Session;
import dev.twinly.session.SessionManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientHandshakePacketListenerImpl.class)
public abstract class ClientHandshakePacketListenerImplMixin {
	@Shadow @Final private Connection connection;

	/** Runs on an IO thread: authenticate with the session's own account, not the active one. */
	@Redirect(method = "authenticateServer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;getUser()Lnet/minecraft/client/User;"))
	private User twinly$sessionUser(Minecraft minecraft) {
		Session session = SessionManager.byConnection(this.connection);
		return session != null ? session.user : minecraft.getUser();
	}

	@Inject(method = "onDisconnect", at = @At("HEAD"), cancellable = true)
	private void twinly$onDisconnect(DisconnectionDetails details, CallbackInfo ci) {
		if (SessionManager.isRetired(this.connection)) {
			ci.cancel();
			return;
		}
		Session session = SessionManager.byConnection(this.connection);
		if (session != null && session.managed) {
			SessionManager.onDisconnected(session, details.reason());
			ci.cancel();
		}
	}
}
