package dev.twinly.mixin;

import dev.twinly.compat.JourneyCache;
import dev.twinly.diagnostics.SwitchDiagnostics;
import dev.twinly.diagnostics.SwitchDiagnostics.Kind;
import dev.twinly.session.SessionDiagnostics;
import dev.twinly.L10n;
import dev.twinly.session.LanWorld;
import dev.twinly.session.ServerPacks;
import dev.twinly.session.Session;
import java.net.URL;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import org.jspecify.annotations.Nullable;
import dev.twinly.session.SessionManager;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientConfigurationPacketListenerImpl;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.protocol.common.ClientboundResourcePackPopPacket;
import net.minecraft.network.protocol.common.ClientboundTransferPacket;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientCommonPacketListenerImpl.class)
public abstract class ClientCommonPacketListenerImplMixin {
	@Shadow @Final protected Connection connection;
	@Shadow @Final protected @Nullable ServerData serverData;

	/** Vanilla transfer starts a global ConnectScreen and tears down the current world.
	 * A session cannot do that on behalf of an unrelated integrated owner. */
	@Inject(method = "handleTransfer", at = @At("HEAD"), cancellable = true)
	private void twinly$protectLocalWorld(ClientboundTransferPacket packet, CallbackInfo ci) {
		if (!Minecraft.getInstance().isSameThread()) return;
		Session session = SessionManager.byConnection(connection);
		SwitchDiagnostics.trigger(Kind.TRANSFER_BEGIN, SessionDiagnostics.owner(session));
		if (session != null) {
			session.resetPing();
			JourneyCache.forget(session.id);
		}
		if (!LanWorld.hosting()) return;
		if (session == null || LanWorld.isHost(session)) return;
		SwitchDiagnostics.mark(Kind.TRANSFER_BLOCKED, 0, SessionDiagnostics.owner(session));
		connection.disconnect(L10n.c("twinly.mixed.transfer"));
		ci.cancel();
	}

	@Inject(method = "onDisconnect", at = @At("HEAD"), cancellable = true)
	private void twinly$onDisconnect(DisconnectionDetails details, CallbackInfo ci) {
		if (SessionManager.isRetired(this.connection)) {
			ci.cancel();
			return;
		}
		// ClientConfigurationPacketListenerImpl invokes this superclass after its own hook
		// has accounted for the disconnect. A second call would mistake the active session
		// for a stale one and cancel vanilla's transition out of ServerReconfigScreen.
		if ((Object) this instanceof ClientConfigurationPacketListenerImpl) return;
		Session session = SessionManager.byConnection(this.connection);
		if (session != null && SessionManager.onDisconnected(session, details.reason())) ci.cancel();
	}

	/**
	 * Resource packs are global to the client: see {@link ServerPacks}. Vanilla first calls these
	 * on the network thread and moves them to the client thread; Twinly acts on the client thread.
	 */
	@Inject(method = "handleResourcePackPush", at = @At("HEAD"), cancellable = true)
	private void twinly$resourcePackPush(ClientboundResourcePackPushPacket packet, CallbackInfo ci) {
		if (!Minecraft.getInstance().isSameThread()) return;
		URL url;
		try {
			url = new URL(packet.url());
			if (!"http".equals(url.getProtocol()) && !"https".equals(url.getProtocol())) return;
		} catch (Exception e) {
			return; // vanilla answers INVALID_URL on this connection
		}
		if (ServerPacks.onPush(this.connection, packet.id(), url, packet.hash(), packet.required(), this.serverData)) ci.cancel();
	}

	@Inject(method = "handleResourcePackPop", at = @At("HEAD"), cancellable = true)
	private void twinly$resourcePackPop(ClientboundResourcePackPopPacket packet, CallbackInfo ci) {
		if (!Minecraft.getInstance().isSameThread()) return;
		if (ServerPacks.onPop(this.connection, packet.id().orElse(null))) ci.cancel();
	}
}
