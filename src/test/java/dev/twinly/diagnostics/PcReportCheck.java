package dev.twinly.diagnostics;

import dev.twinly.diagnostics.PcSnapshot.Field;
import dev.twinly.diagnostics.SwitchDiagnostics.Kind;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Synthetic fixtures only: no hardware probe, external link, account or game required. */
public final class PcReportCheck {
	private static final PcSnapshot.Game GAME = new PcSnapshot.Game(
		new PcSnapshot.Renderer("NVIDIA GeForce RTX 4070 Ti SUPER/PCIe/SSE2", "4.6.0 NVIDIA 566.03", "OpenGL", "DISCRETE"),
		new PcSnapshot.Video(1920, 1080, 12, 8, 120, true));
	private static final PcSnapshot.Game OTHER = new PcSnapshot.Game(
		new PcSnapshot.Renderer("llvmpipe (LLVM 19.1.7, 256 bits)", "4.5 (Core Profile) Mesa 24.3.0", "OpenGL", "CPU"),
		new PcSnapshot.Video(800, 600, 6, 5, 260, false));

	private static void check(boolean value, String message) {
		if (!value) throw new AssertionError(message);
	}

	public static void main(String[] args) throws Exception {
		allowlist();
		topology();
		offAndRevoke();
		runningRace();
		unavailable();
		export();
		System.out.println("PC consent, privacy, preview and export checks passed");
	}

	private static void allowlist() {
		var pc = PcSnapshot.gameOnly(GAME);
		check(pc.lines().size() == Field.values().length + 1, "fixed number of fields");
		check(pc.lines().getFirst().equals("# pc.schema=twinly.pc.v1"), "versioned CSV comment block");
		check(pc.value(Field.GPU_MODEL).equals("NVIDIA GeForce RTX 4070 Ti SUPER"), "bounded model");
		check(pc.value(Field.GPU_DRIVER).equals("NVIDIA 566.03"), "driver, not OpenGL version");
		check(pc.value(Field.SOFTWARE_RENDERER).equals("false"), "known hardware renderer");
		check(pc.value(Field.RESOLUTION).equals("1920x1080") && pc.value(Field.VSYNC).equals("true"), "game settings");
		check(pc.value(Field.CPU_CORES).equals(PcSnapshot.UNKNOWN), "missing fields not zero");
		var soft = PcSnapshot.gameOnly(OTHER);
		check(soft.value(Field.GPU_MODEL).equals("llvmpipe") && soft.value(Field.SOFTWARE_RENDERER).equals("true"), "software renderer");
		check(soft.value(Field.FPS_LIMIT).equals("unlimited"), "unlimited FPS");
		check("Intel Core i7-12700K".equals(PcSnapshot.cpuName("12th Gen Intel(R) Core(TM) i7-12700K")), "Intel");
		check("AMD Ryzen 7 7800X3D".equals(PcSnapshot.cpuName("AMD Ryzen 7 7800X3D 8-Core Processor")), "Ryzen");
		check("Intel Xeon Platinum 8370C".equals(PcSnapshot.cpuName("Intel(R) Xeon(R) Platinum 8370C CPU @ 2.80GHz")), "Xeon");
		check("AMD Radeon RX 7900 XTX".equals(PcSnapshot.gpuName("AMD Radeon RX 7900 XTX")), "Radeon");
		check("Intel Iris Xe Graphics".equals(PcSnapshot.gpuName("Intel(R) Iris(R) Xe Graphics")), "Intel graphics");
		check("0.164.0+26.3".equals(PcSnapshot.safeVersion("0.164.0+26.3")), "Fabric API semantic version");
		check("1.4.4+26.1".equals(PcSnapshot.safeVersion("1.4.4+26.1")), "port suffix");
		check("6.11.15".equals(PcSnapshot.osVersion("6.11.15-private-machine")), "drop kernel build names");
		check("x86_64".equals(PcSnapshot.architecture("amd64")), "canonical architecture");
		for (String secret : List.of("Alice-PC", "192.0.2.42", "example.invalid", "C:\\Users\\Alice", "/home/alice",
				"mail@example.invalid", "sessionToken=placeholder", "00:11:22:33:44:55", "81292916-f75f-429c-8575-6ae6a4fed069",
				"\nuser=Alice", "\rserver=secret", "\tsecret", "\u0000", "用户名", "A".repeat(5000))) {
			check(PcSnapshot.cpuName("AMD Ryzen 7 7800X3D " + secret) == null, "reject arbitrary CPU suffix");
			check(PcSnapshot.gpuName("NVIDIA GeForce RTX 4070 " + secret) == null, "reject arbitrary GPU suffix");
			check(PcSnapshot.driver("4.6.0 NVIDIA 566.03 " + secret) == null, "reject arbitrary driver suffix");
			check(PcSnapshot.normalizeOs(secret) == null && PcSnapshot.architecture(secret) == null, "OS allowlist");
			check(PcSnapshot.osVersion(secret) == null && PcSnapshot.safeVersion(secret) == null, "version allowlist");
			var bad = PcSnapshot.gameOnly(new PcSnapshot.Game(new PcSnapshot.Renderer(secret, secret, secret, secret), null));
			check(bad.lines().stream().skip(1).allMatch(s -> s.endsWith("=unavailable")), "untrusted renderer falls back safely");
		}
		check(PcSnapshot.safeVersion("1.4.4-TOKEN") == null && PcSnapshot.driver("Mesa 127.0.0.1") == null, "version payload");
		check(PcSnapshot.gameOnly(new PcSnapshot.Game(null, new PcSnapshot.Video(0, 0, 0, 0, 0, false)))
			.value(Field.RESOLUTION).equals(PcSnapshot.UNKNOWN), "unknown dimensions");
	}

	private static void topology() throws IOException {
		String row = "processor : 0\nmodel name : AMD Ryzen 7 7800X3D\nphysical id : 0\ncore id : 1\n\n";
		String sibling = "processor : 1\nphysical id : 0\ncore id : 1\n\n";
		String second = "processor : 2\nphysical id : 1\ncore id : 1\n";
		var cpu = ProcessorInfo.linux(new BufferedReader(new StringReader(row + sibling + second)));
		check(cpu.cores() == 2 && cpu.threads() == 3, "SMT and multiple socket topology");
		var unknown = ProcessorInfo.linux(new BufferedReader(new StringReader(row + "processor : 1\ncore id : 2\n")));
		check(unknown.cores() == 0 && unknown.threads() == 2, "incomplete topology must not guess");
		check(ProcessorInfo.query("not-an-os", "x86_64") == null, "unsupported platform");
	}

	private static void offAndRevoke() {
		ArrayDeque<Runnable> tasks = new ArrayDeque<>();
		AtomicInteger client = new AtomicInteger(), probes = new AtomicInteger();
		var pc = new PcConsent(tasks::add, game -> {
			probes.incrementAndGet();
			return PcSnapshot.gameOnly(game);
		}, 5000);
		check(pc.status() == PcConsent.Status.OFF && pc.ticket() == 0 && pc.snapshot(0) == null, "default off");
		SwitchDiagnostics.setEnabled(true);
		SwitchDiagnostics.frame();
		SwitchDiagnostics.trigger(Kind.MANUAL, 0);
		SwitchDiagnostics.setEnabled(false);
		check(SwitchDiagnostics.preview() != null && tasks.isEmpty() && pc.ticket() == 0, "ordinary recording is independent");
		check(probes.get() == 0 && client.get() == 0, "no device/client reads before consent");
		SwitchDiagnostics.clear();
		pc.enable(() -> { client.incrementAndGet(); return GAME; });
		pc.enable(() -> { throw new AssertionError("duplicate activation"); });
		check(tasks.size() == 1 && pc.status() == PcConsent.Status.READING && pc.ticket() == 0, "one pending job; no early export");
		pc.revoke();
		tasks.remove().run();
		check(probes.get() == 0 && pc.status() == PcConsent.Status.OFF, "cancel before start");
		pc.enable(() -> { client.incrementAndGet(); return GAME; });
		tasks.remove().run();
		long first = pc.ticket();
		check(first > 0 && pc.snapshot(first) != null && probes.get() == 1 && client.get() == 2, "exactly once per opt-in");
		pc.revoke();
		pc.enable(() -> OTHER);
		tasks.remove().run();
		check(pc.snapshot(first) == null && pc.ticket() != first && pc.snapshot(pc.ticket()) != null, "no stale preview on re-enable");
		pc.revoke();
	}

	private static void runningRace() throws Exception {
		var started = new CountDownLatch(1);
		var release = new CountDownLatch(1);
		try (var worker = Executors.newSingleThreadExecutor()) {
			var pc = new PcConsent(worker, game -> {
				if (game == GAME) {
					started.countDown();
					while (release.getCount() > 0) {
						try { release.await(4, TimeUnit.SECONDS); }
						catch (InterruptedException ignored) {} // simulate non-interruptible native code
					}
				}
				return PcSnapshot.gameOnly(game);
			}, 5000);
			try {
				pc.enable(() -> GAME);
				check(started.await(3, TimeUnit.SECONDS), "worker started");
				pc.revoke();
				pc.enable(() -> OTHER);
				release.countDown();
				worker.submit(() -> {}).get(3, TimeUnit.SECONDS);
				check(pc.status() == PcConsent.Status.READY && pc.snapshot(pc.ticket()).value(Field.GPU_MODEL).equals("llvmpipe"),
					"a late revoked collector cannot overwrite a new request");
			} finally {
				release.countDown();
				pc.revoke();
			}
		}
	}

	private static void unavailable() throws Exception {
		var refused = new PcConsent(task -> { throw new SecurityException("private path"); }, PcSnapshot::gameOnly, 5000);
		refused.enable(() -> GAME);
		check(refused.status() == PcConsent.Status.FAILED && refused.ticket() == 0, "worker denied");
		var failed = new PcConsent(Runnable::run, g -> { throw new NoClassDefFoundError("private path"); }, 5000);
		failed.enable(() -> GAME);
		check(failed.status() == PcConsent.Status.FAILED && failed.snapshot(failed.ticket()) == null, "missing native probe");
		CountDownLatch cancelled = new CountDownLatch(1);
		try (var worker = Executors.newSingleThreadExecutor()) {
			var timeout = new PcConsent(worker, game -> {
				try { new CountDownLatch(1).await(4, TimeUnit.SECONDS); }
				catch (InterruptedException stop) { cancelled.countDown(); }
				return PcSnapshot.gameOnly(game);
			}, 250);
			timeout.enable(() -> GAME);
			check(cancelled.await(3, TimeUnit.SECONDS) && timeout.status() == PcConsent.Status.FAILED, "timeout cancels work");
			worker.submit(() -> {}).get();
			check(timeout.ticket() == 0, "late timeout data discarded");
		}
	}

	private static void export() throws Exception {
		Path tmp = Files.createTempDirectory("twinly-pc-check-");
		PcConsent pc = new PcConsent(Runnable::run, PcSnapshot::gameOnly, 5000);
		try {
			check(SwitchDiagnostics.preview() == null, "no captures");
			SwitchDiagnostics.setEnabled(true);
			SwitchDiagnostics.frame(1);
			int id = SwitchDiagnostics.beginSwitch(-2);
			SwitchDiagnostics.endSwitch(id);
			SwitchDiagnostics.frame(2);
			var report = SwitchDiagnostics.preview();
			SwitchDiagnostics.trigger(Kind.MANUAL, 0);
			SwitchDiagnostics.setEnabled(false);
			check(SwitchDiagnostics.preview().windows() == 2 && report.windows() == 1, "preview is a frozen selection");
			pc.enable(() -> GAME);
			long ticket = pc.ticket();
			var shown = pc.snapshot(ticket);
			check(shown != null && !Files.exists(tmp.resolve("logs")), "preview does not write files");
			var with = pc.saveAsync(report, tmp, ticket).get(5, TimeUnit.SECONDS);
			check(with.includedPc(), "explicit PC export");
			String text = Files.readString(with.csv());
			check(text.contains(String.join("\n", shown.lines()) + "\n"), "exact PC block in the same file");
			var rows = Files.readAllLines(with.csv());
			check(rows.size() == report.lineCount(shown), "preview vs combined CSV length");
			for (int i = 0; i < rows.size(); i++) check(rows.get(i).equals(report.line(i, shown)), "preview vs CSV row");
			check(text.contains("# pc.gpu_model=NVIDIA") && !text.contains(tmp.toString()), "allowlisted metadata, no path");
			var excluded = pc.save(report, tmp, 0);
			check(!excluded.includedPc() && pc.snapshot(ticket) == shown, "opt out for this export only");
			var plain = Files.readAllLines(excluded.csv());
			check(plain.size() == report.lineCount() && plain.equals(rows.stream().filter(x -> !x.startsWith("# pc.")).toList()),
				"same timing data with or without consent");
			for (int i = 0; i < plain.size(); i++) check(plain.get(i).equals(report.line(i)), "preview vs plain CSV row");
			check(plain.stream().noneMatch(x -> x.contains("NVIDIA") || x.contains("1920x1080") || x.contains("pc.")),
				"no hardware when not selected");
			pc.revoke();
			pc.enable(() -> OTHER);
			var stale = pc.save(report, tmp, ticket);
			check(!stale.includedPc(), "never replace approved data with another snapshot");
			pc.revoke();
			var without = pc.save(report, tmp, ticket);
			check(!without.includedPc() && Files.readString(with.csv()).equals(text), "revoke leaves completed files intact");
			check(Files.mismatch(excluded.csv(), stale.csv()) == -1 && Files.mismatch(excluded.csv(), without.csv()) == -1,
				"revoked and stale tickets save the original device-free selection");
			for (int step = 1; step <= 3; step++) {
				var checks = new AtomicInteger(step);
				Path abandoned = report.write(tmp, shown, () -> checks.decrementAndGet() > 0);
				check(abandoned == null, "revocation aborts before, during or immediately after publication");
			}
			try (var files = Files.list(with.csv().getParent())) {
				var all = files.toList();
				check(all.size() == 4 && all.stream().allMatch(f -> f.toString().endsWith(".csv")), "four exports, four CSVs, no residue");
			}
			try {
				pc.save(report, Files.createFile(tmp.resolve("blocked")), 0);
				throw new AssertionError("writing to a file should fail");
			} catch (IOException expected) {
				check(Files.readString(with.csv()).equals(text), "unavailable destination leaves existing exports alone");
			}
		} finally {
			pc.revoke();
			SwitchDiagnostics.setEnabled(false);
			SwitchDiagnostics.clear();
			try (var files = Files.walk(tmp)) {
				for (var path : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
			}
		}
	}
}
