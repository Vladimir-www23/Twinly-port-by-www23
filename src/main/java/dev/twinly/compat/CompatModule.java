package dev.twinly.compat;

import dev.twinly.session.Session;
import java.util.Set;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jspecify.annotations.Nullable;

/**
 * Teaches Twinly about a mod that keeps one global state for "the" connection (voice chat, maps and
 * so on). Built-in ones cover Simple Voice Chat, Plasmo Voice and Xaero; any mod can ship its own
 * by listing a class under the {@code "twinly:compat"} entrypoint in its fabric.mod.json.
 * <p>
 * Mods without a module keep working as usual: their payloads are delivered right away, also for
 * background accounts, so those can still answer the server.
 */
public interface CompatModule {
	/** Payload namespaces (channel ids before the colon) this module takes care of. */
	Set<String> namespaces();

	/**
	 * A payload on one of {@link #namespaces()}. Return true to hold it back. {@code session} can be
	 * null for the on-screen connection before Twinly adopted it.
	 */
	default boolean onPayload(@Nullable Session session, ClientPacketListener listener,
			ClientPlayNetworking.PlayPayloadHandler<?> handler, CustomPacketPayload payload, boolean background) {
		return background;
	}

	/** Before the switch, while {@code prev} is still on screen. */
	default void beforeSwitch(@Nullable Session prev, Session target) {}

	/** The active account is being parked in the main menu. */
	default void onPark(Session session) { onForegroundDisconnect(); }

	/** After the switch: the target's world, player and listener are already in Minecraft. */
	default void afterSwitch(Session target) {}

	default void tick() {}

	default void onSessionClosed(Session session) {}

	/** The on-screen connection is gone (vanilla disconnect, not a switch). */
	default void onForegroundDisconnect() {}
}
