package dev.twinly.mixin.compat;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.twinly.compat.ArtmaticaCompat;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(Connection.class)
public abstract class ArtmaticaConnectionMixin {
	@WrapMethod(method = "sendPacket(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V")
	private void twinly$trackSender(Packet<?> packet, ChannelFutureListener listener, boolean flush, Operation<Void> send) {
		ArtmaticaCompat.sending((Connection) (Object) this, () -> send.call(packet, listener, flush));
	}
}
