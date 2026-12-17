package dev.twinly.diagnostics;

import com.mojang.blaze3d.systems.RenderSystem;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;

/**
 * Only the allowlisted, normalized fields below can enter the PC report. There is no
 * fallback to a system report, crash report, command line or unfiltered device string.
 */
public final class PcSnapshot {
	public enum Field {
		CPU_MODEL, CPU_CORES, CPU_THREADS, JVM_THREADS, RAM_MIB,
		GPU_MODEL, GPU_DRIVER, GRAPHICS_API, SOFTWARE_RENDERER,
		OS, OS_VERSION, OS_ARCH, JAVA_VERSION, JAVA_HEAP_LIMIT_MIB, JAVA_GC,
		MINECRAFT, FABRIC_LOADER, FABRIC_API, TWINLY,
		RESOLUTION, RENDER_DISTANCE, SIMULATION_DISTANCE, FPS_LIMIT, VSYNC;

		public String key() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	public static final String UNKNOWN = "unavailable";
	private final EnumMap<Field, String> values;
	private final List<String> lines;

	private PcSnapshot(EnumMap<Field, String> data) {
		values = new EnumMap<>(data);
		ArrayList<String> text = new ArrayList<>();
		text.add("# pc.schema=twinly.pc.v1");
		for (Field f : Field.values()) text.add("# pc." + f.key() + "=" + value(f));
		lines = List.copyOf(text);
	}

	public String value(Field field) { return values.getOrDefault(field, UNKNOWN); }
	public List<String> lines() { return lines; }

	record Renderer(String name, String driver, String backend, String type) {}
	record Video(int w, int h, int view, int simulation, int cap, boolean vsync) {}
	public record Game(Renderer renderer, Video video) {}

	/** Called from the permission click only. These are existing client fields, not GL calls. */
	public static Game game(Minecraft mc) {
		Renderer renderer = read(() -> {
			var device = RenderSystem.tryGetDevice();
			if (device == null) return null;
			var info = device.getDeviceInfo();
			return new Renderer(info.name(), info.driverInfo(), info.backendName(),
				info.type() == null ? null : info.type().name());
		});
		Video video = read(() -> {
			var window = mc.getWindow();
			var options = mc.options;
			return new Video(window.getWidth(), window.getHeight(), options.renderDistance().get(),
				options.simulationDistance().get(), options.framerateLimit().get(), options.enableVsync().get());
		});
		return new Game(renderer, video);
	}

	// Blocking/static values are queried only on the bounded worker, never during rendering.
	static PcSnapshot collect(Game game) {
		var out = clientFields(game);
		String os = normalizeOs(read(() -> System.getProperty("os.name")));
		String arch = architecture(read(() -> System.getProperty("os.arch")));
		put(out, Field.OS, os);
		put(out, Field.OS_ARCH, arch);
		put(out, Field.OS_VERSION, osVersion(read(() -> System.getProperty("os.version"))));
		put(out, Field.JAVA_VERSION, read(() -> {
			Runtime.Version v = Runtime.version();
			return v.feature() + "." + v.interim() + "." + v.update() + (v.patch() > 0 ? " patch " + v.patch() : "");
		}));
		put(out, Field.JAVA_GC, read(PcSnapshot::collector));
		put(out, Field.JAVA_HEAP_LIMIT_MIB, read(() -> mib(Runtime.getRuntime().maxMemory())));
		put(out, Field.JVM_THREADS, read(() -> positive(Runtime.getRuntime().availableProcessors())));
		put(out, Field.MINECRAFT, read(() -> version("minecraft")));
		put(out, Field.FABRIC_LOADER, read(() -> version("fabricloader")));
		put(out, Field.FABRIC_API, read(() -> version("fabric-api")));
		put(out, Field.TWINLY, read(() -> version("twinly")));
		put(out, Field.RAM_MIB, read(() -> mib(new oshi.SystemInfo().getHardware().getMemory().getTotal())));
		ProcessorInfo cpu = read(() -> {
			try { return ProcessorInfo.query(os, arch); }
			catch (IOException unavailable) { return null; }
		});
		if (cpu != null) {
			put(out, Field.CPU_MODEL, cpuName(cpu.model()));
			put(out, Field.CPU_CORES, positive(cpu.cores()));
			put(out, Field.CPU_THREADS, positive(cpu.threads()));
		}
		return new PcSnapshot(out);
	}

	static PcSnapshot gameOnly(Game game) {
		return new PcSnapshot(clientFields(game));
	}

	private static EnumMap<Field, String> clientFields(Game game) {
		var out = new EnumMap<Field, String>(Field.class);
		if (game == null) return out;
		if (game.renderer != null) addRenderer(out, game.renderer);
		if (game.video != null) addVideo(out, game.video);
		return out;
	}

	private static void addRenderer(EnumMap<Field, String> out, Renderer renderer) {
		String name = gpuName(renderer.name);
		put(out, Field.GPU_MODEL, name);
		put(out, Field.GPU_DRIVER, driver(renderer.driver));
		put(out, Field.GRAPHICS_API, switch (renderer.backend) {
			case "OpenGL", "Vulkan", "Metal" -> renderer.backend;
			case null, default -> null;
		});
		if ("CPU".equals(renderer.type) || "llvmpipe".equals(name) || "softpipe".equals(name) || "SwiftShader".equals(name)) {
			put(out, Field.SOFTWARE_RENDERER, "true");
		} else if ("DISCRETE".equals(renderer.type) || "INTEGRATED".equals(renderer.type)) {
			put(out, Field.SOFTWARE_RENDERER, "false");
		}
	}

	private static void addVideo(EnumMap<Field, String> out, Video video) {
		if (video.w > 0 && video.h > 0) put(out, Field.RESOLUTION, video.w + "x" + video.h);
		put(out, Field.RENDER_DISTANCE, positive(video.view));
		put(out, Field.SIMULATION_DISTANCE, positive(video.simulation));
		put(out, Field.FPS_LIMIT, video.cap == Options.UNLIMITED_FRAMERATE_CUTOFF ? "unlimited" : positive(video.cap));
		put(out, Field.VSYNC, Boolean.toString(video.vsync));
	}

	private static String collector() {
		for (var bean : ManagementFactory.getGarbageCollectorMXBeans()) {
			String name = switch (bean.getName()) {
				case "G1 Young Generation", "G1 Old Generation", "G1 Concurrent GC" -> "G1";
				case "ZGC Cycles", "ZGC Pauses", "ZGC Minor Cycles", "ZGC Major Cycles" -> "ZGC";
				case "Shenandoah Cycles", "Shenandoah Pauses" -> "Shenandoah";
				case "Copy", "MarkSweepCompact" -> "Serial";
				case "PS Scavenge", "PS MarkSweep" -> "Parallel";
				default -> null;
			};
			if (name != null) return name;
		}
		return null;
	}

	/** Safe mod metadata for every trace. This does not query hardware or device settings. */
	static String twinlyVersion() {
		String value = read(() -> version("twinly"));
		return value != null ? value : "dev";
	}

	private static String version(String id) {
		return FabricLoader.getInstance().getModContainer(id)
			.map(m -> safeVersion(m.getMetadata().getVersion().getFriendlyString())).orElse(null);
	}

	private static <T> T read(Supplier<T> source) {
		if (Thread.currentThread().isInterrupted()) return null;
		try { return source.get(); }
		catch (RuntimeException | LinkageError unsupported) { return null; }
	}

	private static void put(EnumMap<Field, String> out, Field field, String value) {
		if (value != null) out.put(field, value);
	}

	private static String positive(long n) { return n > 0 ? Long.toString(n) : null; }
	private static String mib(long bytes) { return bytes == Long.MAX_VALUE ? null : positive(bytes >> 20); }

	static String normalizeOs(String name) {
		return switch (name) {
			case "Windows 10", "Windows 11", "Linux" -> name;
			case "Mac OS X", "macOS" -> "macOS";
			case null, default -> null;
		};
	}

	static String architecture(String name) {
		return switch (name) {
			case "amd64", "x86_64" -> "x86_64";
			case "x86", "i386", "i686" -> "x86";
			case "aarch64", "arm64" -> "arm64";
			case "arm", "riscv64", "ppc64le" -> name;
			case null, default -> null;
		};
	}

	static String safeVersion(String value) {
		return value != null && value.length() <= 48 && value.matches(
			"[0-9]{1,3}\\.[0-9]{1,4}(?:\\.[0-9]{1,4})?(?:-(?:dev|pre|rc|beta|alpha|test|preview)[.-]?[0-9]{0,4})?(?:\\+[0-9]{1,2}\\.[0-9]{1,2})?")
			? value : null;
	}

	static String osVersion(String value) {
		if (value == null || value.length() > 128) return null;
		// Drop kernel build suffixes, which may contain local machine names.
		var m = Pattern.compile("([0-9]{1,2}\\.[0-9]{1,3}(?:\\.[0-9]{1,5})?)(?:-[a-zA-Z0-9+._-]+)?").matcher(value);
		return m.matches() ? m.group(1) : null;
	}

	private static String normalized(String value) {
		return value == null || value.length() > 160 || !value.matches("[ -~]+") ? null :
			value.trim().replace("(R)", "").replace("(TM)", "").replaceAll(" +", " ");
	}

	// Conservative *product* grammars, not a blacklist of obvious secrets. Unrecognized models
	// are unavailable, even when a vendor's free-form text would be helpful for debugging.
	static String cpuName(String value) {
		String s = normalized(value);
		if (s == null) return null;
		s = s.replaceFirst("^[0-9]{1,2}(?:st|nd|rd|th) Gen ", "")
			.replaceFirst(" (?:CPU )?@ [0-9]{1,2}\\.[0-9]{1,2}GHz$", "")
			.replaceFirst(" [0-9]{1,3}-Core Processor$", "")
			.replaceFirst(" (?:with|w/) Radeon (?:[0-9]{3,4}M )?Graphics$", "");
		if (s.matches("Intel Core (?:i[3579]-[0-9]{4,5}|(?:Ultra )?[3579] [0-9]{3})(?:K|KF|F|T|KS|H|HK|HX|U|P|G[1-7]|V|HQ|X)?")) return s;
		if (s.matches("Intel Xeon (?:Platinum |Gold |Silver |Bronze )?[0-9]{4,5}(?:C|R|M|L|N|Y)?")) return s;
		if (s.matches("AMD Ryzen (?:[3579]|Threadripper) [0-9]{4,5}(?:X|XT|X3D|G|GE|H|HX|HS|U|WX|F)?")) return s;
		if (s.matches("AMD EPYC [0-9]{4}(?:P|F|X)?")) return s;
		return null;
	}

	static String gpuName(String value) {
		String s = normalized(value);
		if (s == null) return null;
		if (s.matches("llvmpipe(?: \\(LLVM [0-9]{1,2}\\.[0-9]{1,3}\\.[0-9]{1,3}, [0-9]{2,4} bits\\))?")) return "llvmpipe";
		if (s.equals("softpipe") || s.equals("SwiftShader")) return s;
		s = s.replaceFirst("/PCIe/SSE2$", "");
		if (s.matches("(?:NVIDIA )?GeForce (?:RTX|GTX|GT) [0-9]{3,4}(?: Ti| TITAN)?(?: SUPER| Super)?(?: Laptop GPU)?")) return s;
		if (s.matches("(?:AMD )?Radeon (?:RX [0-9]{3,4}(?: XT| XTX| GRE|M|S)?|[0-9]{3,4}M Graphics|Graphics)")) return s;
		if (s.matches("Intel (?:Iris Xe Graphics|(?:UHD|HD) Graphics(?: [0-9]{3,4})?|Arc A[0-9]{3}(?:M)? Graphics)")) return s;
		if (s.matches("Apple M[1-9](?: Ultra| Pro| Max)?")) return s;
		return null;
	}

	static String driver(String value) {
		if (value == null || value.length() > 128) return null;
		var m = Pattern.compile("(?:[0-9]\\.[0-9](?:\\.[0-9])? (?:\\((?:Core|Compatibility) Profile\\) )?)?"
			+ "(NVIDIA|Mesa|AMD|Intel) ([0-9]{1,4}\\.[0-9]{1,4}(?:\\.[0-9]{1,4})?)").matcher(value);
		return m.matches() ? m.group(1) + " " + m.group(2) : null;
	}
}
