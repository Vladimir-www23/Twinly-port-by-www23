package dev.twinly.session;

import com.google.gson.Gson;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.NoSuchFileException;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Bounded local journals. The worker never touches a player, world or Component.
 * One coalesced save per changed file; a reconnect sees pending writes before disk.
 */
final class ChatFiles implements AutoCloseable {
	private static final Gson JSON = new Gson();
	private static final int MAX_FILE = 8 * 1024 * 1024;
	private final Path folder;
	private final ScheduledThreadPoolExecutor io = new ScheduledThreadPoolExecutor(1,
		Thread.ofPlatform().daemon().name("Twinly chat files").factory());
	private final Map<String, WeakReference<Page<?>>> pages = new HashMap<>();
	private final Map<String, Page<?>> dirty = new HashMap<>();
	private boolean closed;
	private final Map<String, Long> lastWarning = new LinkedHashMap<>();

	ChatFiles(Path folder) {
		this.folder = folder;
		io.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
	}

	static String key(String raw) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException impossible) {
			throw new AssertionError(impossible);
		}
	}

	final class Page<T> {
		private final String name;
		private final int limit;
		// Free-text input and displayed lines share a file, never each other's retention budget.
		// Ordinary commands use only the primary queue of their own journal.
		private final class Rows {
			final ArrayDeque<T> primary = new ArrayDeque<>(), typed = new ArrayDeque<>();

			void append(T item) {
				boolean input = item instanceof SavedChat chat && chat.typed() != null;
				var queue = input ? typed : primary;
				if (queue.size() >= (input ? ChatRecall.LIMIT : limit)) queue.removeFirst();
				queue.addLast(item);
			}

			void prepend(Rows old) {
				while (primary.size() < limit && !old.primary.isEmpty()) primary.addFirst(old.primary.removeLast());
				while (typed.size() < ChatRecall.LIMIT && !old.typed.isEmpty()) typed.addFirst(old.typed.removeLast());
			}

			void clear() {
				primary.clear();
				typed.clear();
			}

			List<T> snapshot() {
				if (typed.isEmpty()) return List.copyOf(primary);
				if (primary.isEmpty()) return List.copyOf(typed);
				// Only SavedChat pages have two queues. Keep newest complete lines if the byte cap wins.
				var merged = new ArrayList<T>(primary.size() + typed.size());
				merged.addAll(primary);
				merged.addAll(typed);
				merged.sort(Comparator.comparingLong(item -> ((SavedChat) item).at()));
				return List.copyOf(merged);
			}
		}
		private final Rows rows = new Rows();
		private final CompletableFuture<Void> ready = new CompletableFuture<>();
		private boolean cleared;
		private volatile boolean readOnly;
		// revision/failedWrites are accessed under the store lock, never the client tick loop's I/O.
		private long revision;
		private int failedWrites;

		private Page(String name, Class<T> kind, Predicate<T> valid, int limit) {
			this.name = name;
			this.limit = limit;
			io.execute(() -> {
				Rows old = new Rows();
				try {
					Path path = folder.resolve(name);
					BasicFileAttributes attrs;
					try {
						attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
					} catch (NoSuchFileException absent) {
						attrs = null;
					}
					if (attrs != null) {
						if (!attrs.isRegularFile() || attrs.size() > MAX_FILE) throw new IOException();
						try (var reader = Files.newBufferedReader(path)) {
							for (String line; (line = reader.readLine()) != null;) {
								T row = JSON.fromJson(line, kind);
								if (row == null || !valid.test(row)) continue;
								old.append(row);
							}
						}
					}
				} catch (RuntimeException | IOException badFile) {
					// Do not replace an unreadable archive with a single live line.
					readOnly = true;
					warn(name, "read (read-only)", badFile);
					old.clear();
				}
				synchronized (this) {
					if (!cleared) {
						rows.prepend(old);
					} else readOnly = false;
				}
				ready.complete(null);
			});
		}

		CompletableFuture<Void> ready() { return ready; }
		synchronized List<T> rows() { return rows.snapshot(); }

		/** Stage an experimental restore without sorting or splitting the full archive on the client thread. */
		<R> CompletableFuture<R> mapSnapshotAsync(Function<List<T>, R> transform) {
			return ready.thenApplyAsync(ignored -> {
				// Keep the journal lock only for the copies. A writer must not wait for a large restore sort.
				ArrayList<T> copy;
				boolean merge;
				synchronized (this) {
					copy = new ArrayList<>(rows.primary.size() + rows.typed.size());
					copy.addAll(rows.primary);
					copy.addAll(rows.typed);
					merge = !rows.primary.isEmpty() && !rows.typed.isEmpty();
				}
				// Same ordering as Rows.snapshot(); only SavedChat pages have typed entries.
				if (merge) copy.sort(Comparator.comparingLong(item -> ((SavedChat) item).at()));
				return transform.apply(copy);
			}, io);
		}

		void append(T item) {
			synchronized (this) {
				rows.append(item);
			}
			changed(this);
		}

		void remove(Predicate<T> condition) {
			synchronized (this) {
				boolean removed = rows.primary.removeIf(condition);
				if (!rows.typed.removeIf(condition) && !removed) return;
			}
			changed(this);
		}

		synchronized void forget() {
			rows.clear();
			cleared = true;
			readOnly = false;
		}

		private boolean write() {
			if (readOnly) return true; // Never replace unreadable historical content.
			String operation = "write";
			Path temp = null;
			try {
				Files.createDirectories(folder);
				Path target = folder.resolve(name);
				var snapshot = rows();
				if (snapshot.isEmpty()) {
					Files.deleteIfExists(target);
					return true;
				}
				// Cap bytes as well as entries; keep the newest complete lines.
				var encoded = new ArrayDeque<byte[]>();
				int bytes = 0;
				for (T row : snapshot.reversed()) {
					byte[] line = (JSON.toJson(row) + "\n").getBytes(StandardCharsets.UTF_8);
					if (bytes + line.length > MAX_FILE) break;
					encoded.addFirst(line);
					bytes += line.length;
				}
				temp = Files.createTempFile(folder, ".chat-", ".part");
				try (var out = new java.io.BufferedOutputStream(Files.newOutputStream(temp))) {
					for (byte[] row : encoded) out.write(row);
				}
				operation = "replace";
				try {
					Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
				} catch (AtomicMoveNotSupportedException e) {
					Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
				}
				return true;
			} catch (IOException | RuntimeException failed) {
				warn(name, operation, failed);
				return false;
			} finally {
				if (temp != null) try { Files.deleteIfExists(temp); } catch (IOException ignored) {}
			}
		}
	}

	/** Only a scope/hash prefix, operation and exception class; exception messages can contain chat/paths. */
	private synchronized void warn(String name, String operation, Exception failed) {
		String scope = name.startsWith("commands") ? "commands" : name.substring(0, Math.min(12, name.length()));
		String key = scope + ":" + operation;
		long now = System.nanoTime();
		Long previous = lastWarning.get(key);
		if (previous != null && now - previous < TimeUnit.MINUTES.toNanos(1)) return;
		if (lastWarning.size() >= 128) lastWarning.remove(lastWarning.keySet().iterator().next());
		lastWarning.put(key, now);
		org.slf4j.LoggerFactory.getLogger("Twinly").warn("Local chat archive {}: {} failed ({})",
			scope, operation, failed.getClass().getSimpleName());
	}

	@SuppressWarnings("unchecked")
	synchronized <T> Page<T> open(String name, Class<T> kind, Predicate<T> valid, int limit) {
		if (closed || limit <= 0 || !name.matches("(?:commands|[a-f0-9]{64})[.]jsonl")) throw new IllegalArgumentException();
		pages.values().removeIf(ref -> ref.get() == null);
		var existing = pages.get(name);
		Page<?> page = existing == null ? null : existing.get();
		if (page != null) return (Page<T>) page;
		Page<T> created = new Page<>(name, kind, valid, limit);
		pages.put(name, new WeakReference<>(created));
		return created;
	}

	private synchronized void changed(Page<?> page) {
		if (closed) return;
		page.revision++;
		if (dirty.put(page.name, page) != null) return;
		io.schedule(() -> flush(page), 1, TimeUnit.SECONDS);
	}

	private void flush(Page<?> page) {
		long revision;
		synchronized (this) {
			if (dirty.get(page.name) != page) return;
			revision = page.revision;
		}
		boolean saved = page.write();
		synchronized (this) {
			if (dirty.get(page.name) != page) return;
			page.failedWrites = saved ? 0 : Math.min(6, page.failedWrites + 1);
			if (saved && page.revision == revision) dirty.remove(page.name);
			else if (!closed) io.schedule(() -> flush(page), 1L << page.failedWrites, TimeUnit.SECONDS);
		}
	}

	synchronized void clear(boolean commands) {
		if (closed) return;
		pages.forEach((name, ref) -> {
			if (name.equals("commands.jsonl") != commands) return;
			Page<?> page = ref.get();
			if (page != null) page.forget();
			dirty.remove(name);
		});
		io.execute(() -> {
			if (!Files.isDirectory(folder)) return;
			try (var files = Files.list(folder)) {
				for (Path f : files.toList()) {
					String name = f.getFileName().toString();
					if (commands ? name.equals("commands.jsonl") : name.matches("[a-f0-9]{64}[.]jsonl")) Files.deleteIfExists(f);
				}
			} catch (IOException | RuntimeException failed) {
				warn(commands ? "commands" : "endpoints", "clear", failed);
			}
		});
	}

	@Override
	public void close() {
		synchronized (this) {
			if (closed) return;
			closed = true;
			for (Page<?> page : dirty.values()) io.execute(() -> flush(page));
			io.shutdown();
		}
		try {
			io.awaitTermination(4, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
