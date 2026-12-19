package dev.twinly.compat;

import io.netty.channel.Channel;
import net.minecraft.network.Connection;

/** Optional installed adapter. Does not reference or load any Via classes when Via is absent. */
public final class ViaAccountHooks {
	private ViaAccountHooks() {}
	public interface Adapter {
		void twinly$background(Channel channel);
		void twinly$selected(Connection connection);
	}
	private static volatile Adapter adapter;
	public static void install(Adapter instance) { adapter = instance; }
	public static void background(Channel channel) {
		Adapter a = adapter;
		if (a != null) a.twinly$background(channel);
	}
	public static void selected(Connection connection) {
		Adapter a = adapter;
		if (a != null && connection != null) a.twinly$selected(connection);
	}
}
