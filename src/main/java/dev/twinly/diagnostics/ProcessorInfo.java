package dev.twinly.diagnostics;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;

/**
 * Optional topology only. No process execution or full system/processor identifier report.
 * Socket/core indices are ephemeral topology keys used solely to count physical cores.
 */
record ProcessorInfo(String model, int cores, int threads) {
	static ProcessorInfo query(String os, String arch) throws IOException {
		if ("Linux".equals(os) && ("x86_64".equals(arch) || "x86".equals(arch))) {
			try (BufferedReader in = Files.newBufferedReader(Path.of("/proc/cpuinfo"), StandardCharsets.US_ASCII)) {
				return linux(in);
			}
		}
		if (os != null && os.startsWith("Windows")) return Windows.read();
		return null;
	}

	static ProcessorInfo linux(BufferedReader in) throws IOException {
		String name = null;
		int threads = 0, socket = -1, core = -1;
		boolean complete = true, active = false;
		var cores = new HashSet<Long>();
		// Do not guess core counts from SMT ratios or virtual CPU quotas.
		for (int i = 0; i < 65536 && !Thread.currentThread().isInterrupted(); i++) {
			String line = in.readLine();
			if (line == null || line.isBlank()) {
				if (active) {
					if (socket >= 0 && core >= 0) cores.add(((long) socket << 32) | core);
					else complete = false;
					active = false;
				}
				socket = core = -1;
				if (line == null) return new ProcessorInfo(name, complete && cores.size() <= threads ? cores.size() : 0, threads);
				continue;
			}
			int p = line.indexOf(':');
			if (p <= 0 || p > 24) continue;
			switch (line.substring(0, p).strip()) {
				case "model name" -> {
					if (name == null) name = line.substring(p + 1).strip();
				}
				case "processor" -> {
					if (active) complete = false;
					active = true;
					threads++;
				}
				case "physical id" -> socket = index(line, p);
				case "core id" -> core = index(line, p);
				default -> {}
			}
		}
		return new ProcessorInfo(name, 0, 0);
	}

	private static int index(String line, int separator) {
		try {
			return Integer.parseInt(line.substring(separator + 1).strip());
		} catch (NumberFormatException ignored) {
			return -1;
		}
	}

	// Direct, named JNA queries. The OSHI processor identifier path can also query hardware IDs.
	private static final class Windows {
		private static ProcessorInfo read() {
			String model = null;
			try {
				model = com.sun.jna.platform.win32.Advapi32Util.registryGetStringValue(
					com.sun.jna.platform.win32.WinReg.HKEY_LOCAL_MACHINE,
					"HARDWARE\\DESCRIPTION\\System\\CentralProcessor\\0", "ProcessorNameString");
			} catch (RuntimeException | LinkageError ignored) {}
			if (Thread.currentThread().isInterrupted()) return null;
			try {
				var cores = com.sun.jna.platform.win32.Kernel32Util.getLogicalProcessorInformationEx(
					com.sun.jna.platform.win32.WinNT.LOGICAL_PROCESSOR_RELATIONSHIP.RelationProcessorCore);
				int threads = 0;
				for (var entry : cores) {
					if (!(entry instanceof com.sun.jna.platform.win32.WinNT.PROCESSOR_RELATIONSHIP c)) {
						return new ProcessorInfo(model, 0, 0);
					}
					for (var group : c.groupMask) threads += Long.bitCount(group.mask.longValue());
				}
				return new ProcessorInfo(model, cores.length, threads >= cores.length ? threads : 0);
			} catch (RuntimeException | LinkageError ignored) {
				return new ProcessorInfo(model, 0, 0);
			}
		}
	}
}
