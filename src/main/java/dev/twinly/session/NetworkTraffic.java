package dev.twinly.session;

/** Cumulative inbound and outbound Minecraft TCP stream bytes. */
public interface NetworkTraffic {
	long twinly$receivedBytes();

	long twinly$sentBytes();
}
