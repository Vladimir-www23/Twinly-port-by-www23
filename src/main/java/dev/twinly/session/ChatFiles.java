package dev.twinly.session;

import com.google.gson.Gson;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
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
	private boolean warned;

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
		private boolean readOnly;

		private Page(String name, Class<T> kind, Predicate<T> valid, int limit) {
			this.name = name;
			this.limit = limit;
			io.execute(() -> {
				Rows old = new Rows();
				try {
					Path path = folder.resolve(name);
					if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
						if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.size(path) > MAX_FILE) throw new IOException();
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
					warn();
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

		private void write() {
			if (readOnly) return;
			Path temp = null;
			try {
				Files.createDirectories(folder);
				Path target = folder.resolve(name);
				var snapshot = rows();
				if (snapshot.isEmpty()) {
					Files.deleteIfExists(target);
					return;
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
				try {
					Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
				} catch (AtomicMoveNotSupportedException e) {
					Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
				}
			} catch (IOException | RuntimeException failed) {
				warn();
			} finally {
				if (temp != null) try { Files.deleteIfExists(temp); } catch (IOException ignored) {}
			}
		}
	}

	private void warn() {
		if (!warned) org.slf4j.LoggerFactory.getLogger("Twinly").warn("Unable to read or save a local Twinly chat archive");
		warned = true;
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
		if (closed || dirty.put(page.name, page) != null) return;
		io.schedule(() -> flush(page), 1, TimeUnit.SECONDS);
	}

	private void flush(Page<?> page) {
		synchronized (this) {
			if (!dirty.remove(page.name, page)) return;
		}
		page.write();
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
				warn();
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
