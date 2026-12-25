package dev.twinly.session;

import dev.twinly.account.Account;
import dev.twinly.TwinlyConfig;
import dev.twinly.compat.CompatModule;
import dev.twinly.compat.ModCompat;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.client.User;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ProfileKeyPairManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Offline only: unbound and in-process Netty connections; no sockets, Minecraft client or forced GC. */
public final class SessionLifecycleCheck {
	private static void check(boolean ok, String message) {
		if (!ok) throw new AssertionError(message);
	}

	private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
		Field field = owner.getDeclaredField(name);
		field.setAccessible(true);
		return field;
	}

	private static Session row(long id) {
		UUID uuid = new UUID(0, id);
		Account account = new Account("test-" + id, Account.Type.OFFLINE, "Test" + id, uuid);
		User user = new User(account.name, uuid, "", Optional.empty(), Optional.empty());
		Session row = new Session(account, user, ProfileKeyPairManager.EMPTY_KEY_MANAGER, null, true);
		row.connection = new Connection(PacketFlow.CLIENTBOUND);
		row.ctx.user = user;
		row.ctx.keys = row.keys;
		row.ctx.hitResult = BlockHitResult.miss(Vec3.ZERO, Direction.UP, BlockPos.ZERO);
		row.ctx.serverRenderDistance = 7;
		return row;
	}

	@SuppressWarnings("unchecked")
	private static void seedQueue(Session row) throws ReflectiveOperationException {
		// A map entry suffices to check ownership and clearing. Never create or handle a packet.
		var chunks = (Map<Long, ArrayDeque<?>>) field(ChunkDeferral.class, "chunks").get(row.deferred);
		chunks.put(42L, new ArrayDeque<>());
	}

	private static void empty(Session.Context context) {
		check(context.level == null && context.player == null && context.gameMode == null && context.camera == null
			&& context.screen == null && context.hitResult == null && context.crosshair == null
			&& context.chat == null && context.tabList == null && context.bossOverlay == null
			&& context.user == null && context.keys == null && context.serverRenderDistance == 0, "retained context");
	}

	/** Both orderings of connector publication vs close, followed by repeated published/failed transports.
	 * Uses the actual failure handler with in-memory Netty transports: no sockets, credentials or server. */
	private static void checkBackgroundCycles() throws Exception {
		Session anchor = row(123);
		Connection original = anchor.connection;
		EmbeddedChannel healthy = new EmbeddedChannel(original);
		SessionManager.sessions().add(anchor);
		boolean oldAlerts = TwinlyConfig.get().notifications;
		TwinlyConfig.get().notifications = false;
		AtomicInteger callbacks = new AtomicInteger();
		ModCompat.register(new CompatModule() {
			public Set<String> namespaces() { return Set.of(); }
			public void onSessionClosed(Session session) { callbacks.incrementAndGet(); }
		});
		try {
			for (int i = 0; i < 64; ++i) {
				Session attempt = row(124 + i);
				SessionManager.sessions().add(attempt);
				Connection transport = attempt.connection;
				attempt.connection = null;
				seedQueue(attempt);
				boolean attached = (i & 1) == 0;
				EmbeddedChannel channel = attached ? new EmbeddedChannel(transport) : null;
				if (attached) {
					check(attempt.attachTransport(transport, attempt.user, attempt.keys), "first claim refused");
					check(!attempt.attachTransport(original, anchor.user, anchor.keys), "second claim replaced owner");
				}
				SessionManager.onConnectFailed(attempt, "test failure");
				if (channel != null) {
					check(!channel.isOpen(), "failed but socket still open");
					channel.finishAndReleaseAll();
				}
				check(attempt.closed && attempt.connection == null && attempt.deferredChunks() == 0, "failed setup retained resources");
				empty(attempt.ctx);
				check(!attempt.attachTransport(transport, anchor.user, anchor.keys), "late connector resurrected row");
				check(attempt.ownsConnection(transport) == attached, "retired wrong transport");
				check(attempt.disconnectReason.getString().equals("test failure"), "failure reason lost");
				check(healthy.isOpen() && SessionManager.liveCount() == 1 && anchor.connection == original && !SessionManager.isRetired(original),
					"closed the other account");
				SessionManager.onConnectFailed(attempt, "late");
				SessionManager.remove(attempt);
				check(callbacks.get() == i + 1, "compatibility cleanup not exactly once");
			}
		} finally {
			TwinlyConfig.get().notifications = oldAlerts;
			SessionManager.sessions().remove(anchor);
			healthy.finishAndReleaseAll();
		}
	}

	public static void main(String[] args) throws Exception {
		checkBackgroundCycles();
		ChatStorageCheck.run();
		HandoverGateCheck.run();
		ChatRestoreCheck.run();
		ChatHistoryCheck.checkMentions(row(3), row(3));
		Session old = row(1), live = row(2);
		Connection oldLink = old.connection, liveLink = live.connection;
		seedQueue(old);
		seedQueue(live);
		SessionManager.sessions().add(old);
		SessionManager.sessions().add(live);
		try {
			check(old.deferredChunks() == 1 && live.deferredChunks() == 1, "queue setup");
			try {
				live.releaseClosed();
				throw new AssertionError("released live row");
			} catch (IllegalStateException expected) {
				check(live.connection == liveLink && live.ctx.hitResult != null, "damaged live row");
			}
			old.pendingScreen = new Screen(null, null, Component.literal("old backend")) {};
			SessionPingCheck.exercise();
			old.latency.sent(100, 200, old.id);
			old.latency.reply(100, 400);
			live.latency.sent(101, 200, live.id);
			live.latency.reply(101, 400);
			old.beginReconfiguration();
			check(old.latency.display(500) < 0 && live.latency.display(500) >= 0, "reconfiguration invalidates only its own ping");
			check(old.reconfiguring && old.deferredChunks() == 0 && old.pendingScreen() == null
				&& old.ctx.hitResult == null && old.ctx.user == old.user && old.connection == oldLink
				&& !SessionManager.isRetired(oldLink), "reconfigure retained old state or retired transport");
			check(live.deferredChunks() == 1 && live.ctx.hitResult != null && !live.reconfiguring, "other backend damaged");
			seedQueue(old);
			old.recordChat(Component.literal("kept"));
			old.disconnectReason = Component.literal("left");
			old.reconfiguring = old.searchDirty = true;
			old.packStage.put(new UUID(0, 23), 1);
			Field meterLink = field(SessionLoad.class, "connection");
			meterLink.set(old.load, oldLink);
			Session.Context scratch = (Session.Context) field(SessionManager.class, "FOREGROUND").get(null);
			scratch.user = live.user;
			scratch.hitResult = live.ctx.hitResult;
			scratch.release();
			empty(scratch);

			Method cleanup = SessionManager.class.getDeclaredMethod("cleanup", Session.class);
			cleanup.setAccessible(true);
			old.latency.sent(102, 600, old.id);
			old.latency.reply(102, 800);
			old.closed = true;
			SessionLoad.begin(old);
			try {
				cleanup.invoke(null, old);
				// Simulate runIn's finally after an inline close. It must not read Minecraft anymore.
				old.captureBackground(null);
			} finally {
				SessionLoad.end();
			}
			check(SessionManager.isRetired(oldLink) && SessionManager.byConnection(oldLink) == old, "late callback routing");
			check(!SessionManager.isRetired(liveLink) && SessionManager.byConnection(liveLink) == live, "live callback routing");
			check(old.latency.display(900) < 0, "closed connection retained RTT");
			check(old.connection == null && meterLink.get(old.load) == null && old.listener() == null, "strong transport link");
			check(old.deferredChunks() == 0 && !old.reconfiguring && !old.searchDirty && old.packStage.isEmpty(), "stale data");
			check(old.hasChat() && old.chatLog().getFirst().text().getString().equals("kept")
				&& old.disconnectReason.getString().equals("left") && old.name().equals("Test1"), "lost detached row");
			empty(old.ctx);
			old.releaseClosed();
			check(SessionManager.byConnection(oldLink) == old, "repeat release lost weak identity");
			SessionManager.pruneClosed(false);
			check(SessionManager.isRetired(oldLink) && SessionManager.byConnection(oldLink) == null, "prune or late disconnect");
			check(live.connection == liveLink && live.ctx.user == live.user && live.ctx.hitResult != null
				&& live.deferredChunks() == 1 && SessionManager.liveCount() == 1, "unrelated row lost state");
			System.out.println("Session lifecycle OK: release, late callback, inline close, queue isolation, history, prune, reconfigure");
		} finally {
			SessionManager.sessions().remove(old);
			SessionManager.sessions().remove(live);
		}
	}
}
