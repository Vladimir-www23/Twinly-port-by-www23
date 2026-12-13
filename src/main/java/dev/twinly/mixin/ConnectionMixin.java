package dev.twinly.mixin;

import dev.twinly.session.SessionManager;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerboundClientInformationPacket;
import net.minecraft.server.level.ClientInformation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * A background session asks the server for the smallest view distance from its very first
 * settings packet, so the server sends it a handful of chunks instead of a whole world.
 * Server-side simulation (farms, mobs) does not depend on this setting.
 */
@Mixin(Connection.class)
public abstract class ConnectionMixin {
	@ModifyVariable(method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V", at = @At("HEAD"), argsOnly = true)
	private Packet<?> twinly$backgroundViewDistance(Packet<?> packet) {
		if (packet instanceof ServerboundClientInformationPacket(ClientInformation info)
			&& info.viewDistance() > SessionManager.BACKGROUND_VIEW_DISTANCE
			&& SessionManager.isBackground(SessionManager.byConnection((Connection) (Object) this))) {
			return new ServerboundClientInformationPacket(SessionManager.backgroundInfo(info));
		}
		return packet;
	}

}
