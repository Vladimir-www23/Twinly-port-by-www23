package dev.twinly.compat;

import java.lang.ref.WeakReference;
import org.jspecify.annotations.Nullable;

/** One observed vanilla spawn packet; no retained world/listener and no guessed mapping identities. */
final class XaeroSpawnSnapshot<L, W, P> {
	private WeakReference<L> listener = new WeakReference<>(null);
	private WeakReference<W> world = new WeakReference<>(null);
	private @Nullable P packet;

	void capture(L listener, W world, P packet) {
		this.listener = new WeakReference<>(listener);
		this.world = new WeakReference<>(world);
		this.packet = packet;
	}

	@Nullable P match(L listener, W world) {
		return listener != null && world != null && this.listener.refersTo(listener) && this.world.refersTo(world)
			? packet : null;
	}

	void clear() {
		listener.clear();
		world.clear();
		packet = null;
	}
}
