package dev.twinly.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.twinly.diagnostics.SwitchDiagnostics;
import dev.twinly.diagnostics.SwitchDiagnostics.Kind;
import dev.twinly.session.Session;
import dev.twinly.session.SessionLoad;
import dev.twinly.session.SessionManager;
import net.fabricmc.fabric.impl.networking.client.ClientConfigurationNetworkAddon;
import net.fabricmc.fabric.impl.networking.client.ClientNetworkingImpl;
import net.minecraft.client.multiplayer.ClientConfigurationPacketListenerImpl;
import net.minecraft.network.PacketListener;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Runs each packet in its session context and isolates background throwables. */
@Mixin(targets = "net.minecraft.network.PacketProcessor$ListenerAndPacket")
public abstract class ListenerAndPacketMixin {
	@Shadow @Final private PacketListener listener;

	@WrapMethod(method = "handle")
	private void twinly$handleInSession(Operation<Void> original) {
		Session session = SessionManager.byListener(this.listener);
		SessionLoad.begin(session);
		ClientConfigurationNetworkAddon own = null;
		ClientConfigurationNetworkAddon prev = null;
		try {
			if (this.listener instanceof ClientConfigurationPacketListenerImpl configuration) {
				own = ClientNetworkingImpl.getAddon(configuration);
				prev = ClientNetworkingImpl.getClientConfigurationAddon();
				ClientNetworkingImpl.setClientConfigurationAddon(own);
			}
			if (SessionManager.isBackground(session)) {
				long start = System.nanoTime();
				try {
					SessionManager.runIn(session, () -> original.call());
				} catch (Throwable t) {
					SessionManager.crashed(session, t);
				}
				long elapsed = System.nanoTime() - start;
				SessionManager.addBackgroundNanos(elapsed);
				SwitchDiagnostics.slowSession(Kind.SLOW_BACKGROUND_PACKET, elapsed, -session.id);
			} else {
				original.call();
			}
			SessionManager.onPacketHandled(session);
		} finally {
			SessionLoad.end();
			// Give the field back to whoever had it; if it was this connection, keep what the packet left
			// (null after configuration finished or the connection dropped).
			if (own != null && prev != own) ClientNetworkingImpl.setClientConfigurationAddon(prev);
		}
	}
}
