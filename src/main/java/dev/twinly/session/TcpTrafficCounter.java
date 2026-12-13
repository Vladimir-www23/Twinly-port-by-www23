package dev.twinly.session;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;

public final class TcpTrafficCounter extends ChannelDuplexHandler implements NetworkTraffic {
	// The channel's event loop writes both counters; the render thread reads snapshots.
	private volatile long received;
	private volatile long sent;

	@Override
	public void channelRead(ChannelHandlerContext ctx, Object message) throws Exception {
		if (message instanceof ByteBuf buffer) received += buffer.readableBytes();
		super.channelRead(ctx, message);
	}

	@Override
	public void write(ChannelHandlerContext ctx, Object message, ChannelPromise promise) throws Exception {
		if (message instanceof ByteBuf buffer) sent += buffer.readableBytes();
		super.write(ctx, message, promise);
	}

	@Override
	public long twinly$receivedBytes() {
		return received;
	}

	@Override
	public long twinly$sentBytes() {
		return sent;
	}
}
