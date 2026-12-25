package dev.twinly.compat;

import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;

/** Exact bytecode surfaces audited on 26.3. Other versions never receive these optional mixins. */
public final class MalilibSupport {
	private MalilibSupport() {}

	private static boolean has(String mod, String... versions) {
		var supported = Set.of(versions);
		return FabricLoader.getInstance().getModContainer(mod)
			.map(c -> supported.contains(c.getMetadata().getVersion().getFriendlyString())).orElse(false);
	}

	private static boolean base() {
		return has("minecraft", "26.3") && has("malilib", "0.30.2", "0.30.3");
	}

	public static boolean litematica() { return base() && has("litematica", "0.29.1", "0.29.2"); }
	public static boolean miniHud() { return base() && has("minihud", "0.41.2", "0.41.3"); }
	public static boolean available() { return litematica() || miniHud(); }
}
