package dev.twinly.mixin;

import dev.twinly.diagnostics.SwitchDiagnostics;
import dev.twinly.diagnostics.SwitchDiagnostics.Kind;
import dev.twinly.session.Session;
import dev.twinly.session.SessionDiagnostics;
import dev.twinly.session.SessionManager;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientConfigurationPacketListenerImpl;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.configuration.ClientboundFinishConfigurationPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientConfigurationPacketListenerImpl.class)
public abstract class ClientConfigurationPacketListenerImplMixin {
	@Inject(method = "handleRegistryData", at = @At("TAIL"))
	private void twinly$registryHandled(CallbackInfo ci) {
		if (!SwitchDiagnostics.enabled()) return;
		Connection connection = ((ClientCommonPacketListenerImpl) (Object) this).connection;
		SwitchDiagnostics.mark(Kind.REGISTRY_PACKET, 0, SessionDiagnostics.owner(SessionManager.byConnection(connection)));
	}

	@Inject(method = "handleConfigurationFinished", at = @At("TAIL"))
	private void twinly$configurationFinished(ClientboundFinishConfigurationPacket packet, CallbackInfo ci) {
		Connection connection = ((ClientCommonPacketListenerImpl) (Object) this).connection;
		SessionManager.onConfigurationFinished(connection);
	}

	/** Vanilla also drops the server resource packs here, which would hit the active session. */
	@Inject(method = "onDisconnect", at = @At("HEAD"), cancellable = true)
	private void twinly$onDisconnect(DisconnectionDetails details, CallbackInfo ci) {
		var connection = ((ClientCommonPacketListenerImpl) (Object) this).connection;
		if (SessionManager.isRetired(connection)) {
			ci.cancel();
			return;
		}
		Session session = SessionManager.byConnection(connection);
		if (session != null && SessionManager.onDisconnected(session, details.reason())) ci.cancel();
	}
}
