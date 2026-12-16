package dev.twinly.session;

import java.lang.ref.WeakReference;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.jspecify.annotations.Nullable;

/** The routing key is a live session AND its exact listener, never a nickname, address or mutable list index. */
public final class ChatRecipient {
	private final WeakReference<Session> owner;
	private final WeakReference<ClientPacketListener> connection;

	public ChatRecipient(Session s) {
		owner = new WeakReference<>(s);
		connection = new WeakReference<>(s.listener());
	}

	public @Nullable Session session() {
		Session s = owner.get();
		ClientPacketListener expected = connection.get();
		return s != null && s.ownsChat(expected) ? s : null;
	}

	public boolean send(String text, boolean remember) {
		var s = session();
		return s != null && s.say(text, connection.get(), remember);
	}
}
