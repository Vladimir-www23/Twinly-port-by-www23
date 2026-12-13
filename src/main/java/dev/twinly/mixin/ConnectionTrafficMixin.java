package dev.twinly.mixin;

import dev.twinly.session.NetworkTraffic;
import dev.twinly.session.TcpTrafficCounter;
import io.netty.channel.ChannelPipeline;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Connection.class)
public abstract class ConnectionTrafficMixin implements NetworkTraffic {
	@Shadow @Final private PacketFlow receiving;
	@Unique private volatile @Nullable TcpTrafficCounter twinly$traffic;

	@Inject(method = "configurePacketHandler", at = @At("TAIL"))
	private void twinly$installTrafficCounter(ChannelPipeline pipeline, CallbackInfo ci) {
		if (receiving != PacketFlow.CLIENTBOUND || pipeline.get("twinly_traffic") != null) return;
		// Nearest the socket: count framed/compressed bytes before inbound decoding
		// and after outbound encoding, including ViaFabricPlus translation.
		TcpTrafficCounter traffic = new TcpTrafficCounter();
		pipeline.addFirst("twinly_traffic", traffic);
		twinly$traffic = traffic;
	}

	@Override
	public long twinly$receivedBytes() {
		TcpTrafficCounter traffic = twinly$traffic;
		return traffic == null ? -1 : traffic.twinly$receivedBytes();
	}

	@Override
	public long twinly$sentBytes() {
		TcpTrafficCounter traffic = twinly$traffic;
		return traffic == null ? -1 : traffic.twinly$sentBytes();
	}
}
