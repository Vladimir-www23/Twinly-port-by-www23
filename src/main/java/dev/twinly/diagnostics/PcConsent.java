package dev.twinly.diagnostics;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Process-only permission. A preview gets a generation number, not a copy of device data.
 * An off/on cycle invalidates both stale collectors and already-open export dialogs.
 */
public final class PcConsent {
	public enum Status { OFF, READING, READY, FAILED }
	public record Saved(Path csv, boolean includedPc) {}

	private final Executor executor;
	private final Function<PcSnapshot.Game, PcSnapshot> collect;
	private final long timeoutMs;
	private long generation;
	private Status status = Status.OFF;
	private PcSnapshot snapshot;
	private FutureTask<Void> pending;

	/** No probe, timer or worker is started by constructing the tab. */
	public PcConsent() {
		this(task -> {
			Worker.EXECUTOR.purge();
			Worker.EXECUTOR.execute(task);
		}, PcSnapshot::collect, 5000);
	}

	private static final class Worker {
		// A stuck native call must not create a new thread or an unbounded queue on each toggle.
		static final ThreadPoolExecutor EXECUTOR = new ThreadPoolExecutor(0, 1, 10, TimeUnit.SECONDS,
			new ArrayBlockingQueue<>(1), Thread.ofPlatform().daemon(true).inheritInheritableThreadLocals(false)
				.name("Twinly PC snapshot").factory());
	}

	PcConsent(Executor executor, Function<PcSnapshot.Game, PcSnapshot> collect, long timeoutMs) {
		this.executor = executor;
		this.collect = collect;
		this.timeoutMs = timeoutMs;
	}

	public synchronized Status status() { return status; }

	public synchronized long ticket() {
		return status == Status.READY ? generation : 0;
	}

	public synchronized PcSnapshot snapshot(long ticket) {
		return ticket != 0 && generation == ticket && status == Status.READY ? snapshot : null;
	}

	public synchronized void enable(Supplier<PcSnapshot.Game> client) {
		if (status != Status.OFF) return;
		status = Status.READING;
		long ticket = ++generation;
		try {
			PcSnapshot.Game game = client.get();
			CompletableFuture<PcSnapshot> result = new CompletableFuture<>();
			pending = new FutureTask<>(() -> {
				try {
					if (reading(ticket)) result.complete(collect.apply(game));
				} catch (RuntimeException | LinkageError unavailable) {
					result.complete(null); // no raw exception messages in the UI, files or logs
				}
				return null;
			});
			result.orTimeout(timeoutMs, TimeUnit.MILLISECONDS).whenComplete((pc, error) -> finish(ticket, pc, error != null));
			executor.execute(pending);
		} catch (RuntimeException | LinkageError unavailable) {
			finish(ticket, null, true);
		}
	}

	private synchronized boolean reading(long ticket) {
		return generation == ticket && status == Status.READING;
	}

	private synchronized void finish(long ticket, PcSnapshot pc, boolean cancel) {
		if (!reading(ticket)) return;
		snapshot = pc;
		status = pc == null ? Status.FAILED : Status.READY;
		if (cancel && pending != null) pending.cancel(true);
		pending = null;
	}

	public synchronized void revoke() {
		generation++;
		status = Status.OFF;
		snapshot = null;
		if (pending != null) pending.cancel(true);
		pending = null;
	}

	/** Explicit Save only. A ticket of 0 means CSV alone even when PC collection is enabled. */
	public CompletableFuture<Saved> saveAsync(SwitchDiagnostics.Report report, Path gameDir, long ticket) {
		return CompletableFuture.supplyAsync(() -> {
			try {
				return save(report, gameDir, ticket);
			} catch (IOException failure) {
				throw new CompletionException(failure);
			}
		});
	}

	Saved save(SwitchDiagnostics.Report report, Path gameDir, long ticket) throws IOException {
		PcSnapshot pc = snapshot(ticket);
		if (pc != null) {
			Path combined = report.write(gameDir, pc, () -> snapshot(ticket) == pc);
			if (combined != null) return new Saved(combined, true);
		}
		// If consent changed while writing, save only the original, device-free trace.
		return new Saved(report.write(gameDir), false);
	}
}
