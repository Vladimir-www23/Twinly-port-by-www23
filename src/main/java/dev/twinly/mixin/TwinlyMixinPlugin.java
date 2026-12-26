package dev.twinly.mixin;

import dev.twinly.compat.MalilibSupport;
import java.util.List;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Applies optional mod-compatibility mixins only when the target mod is installed. */
public final class TwinlyMixinPlugin implements IMixinConfigPlugin {
	private static final String COMPAT_PREFIX = "dev.twinly.mixin.compat.";

	@Override
	public void onLoad(String mixinPackage) {}

	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		if (!mixinClassName.startsWith(COMPAT_PREFIX)) return true;
		String name = mixinClassName.substring(COMPAT_PREFIX.length());
		FabricLoader loader = FabricLoader.getInstance();
		if (name.startsWith("Artmatica")) return loader.getModContainer("artmatica")
			.map(c -> switch (c.getMetadata().getVersion().getFriendlyString()) {
				case "1.4.24-emerald.legal+mc26.3" -> true;
				case "1.4.24-emerald.full+mc26.3" -> loader.getModContainer("twinly")
					.map(t -> !t.getMetadata().getVersion().getFriendlyString().endsWith("+legal")).orElse(false);
				default -> false;
			}).orElse(false) && loader.getModContainer("minecraft")
				.map(c -> c.getMetadata().getVersion().getFriendlyString().equals("26.3")).orElse(false);
		if (name.equals("RendererSwapPreparationMixin")) return dev.twinly.compat.RendererSwapCompat.sodiumSupported()
			|| dev.twinly.compat.RendererSwapCompat.entityCullingSupported();
		if (name.equals("EntityCullingProviderMixin")) return dev.twinly.compat.RendererSwapCompat.entityCullingSupported();
		if (name.equals("Via511RevertMixin")) return loader.getModContainer("viafabricplus")
			.map(c -> c.getMetadata().getVersion().getFriendlyString().equals("5.1.1")).orElse(false)
			&& loader.getModContainer("minecraft").map(c -> c.getMetadata().getVersion().getFriendlyString().equals("26.3")).orElse(false);
		if (name.equals("MalilibLitematicaRefreshMixin")) return MalilibSupport.litematica();
		if (name.equals("MalilibMiniHudRefreshMixin")) return MalilibSupport.miniHud();
		if (name.startsWith("ChatPatches")) return loader.getModContainer("chatpatches")
			.map(c -> c.getMetadata().getVersion().getFriendlyString().equals("8.0.0")).orElse(false);
		if (name.startsWith("JourneyMapSession")) return loader.getModContainer("journeymap").map(c ->
			switch (c.getMetadata().getVersion().getFriendlyString()) {
				case "26.1-6.0.0-beta.66", "26.1-6.0.0-beta.67", "26.2-6.0.10", "26.2-6.0.12",
					"26.3-6.0.10", "26.3-6.0.12" -> true;
				default -> false;
			}).orElse(false);
		if (name.startsWith("JourneyMap")) return loader.isModLoaded("journeymap");
		if (name.equals("SimpleShulkerDecorationsMixin")) return loader.isModLoaded("simpleshulkerpreview");
		if (name.startsWith("SimpleVoice")) return loader.isModLoaded("voicechat");
		if (name.startsWith("XaeroMinimap")) return loader.isModLoaded("xaerominimap") || loader.isModLoaded("xaerobetterpvp");
		if (name.startsWith("XaeroWorldMap")) return loader.isModLoaded("xaeroworldmap");
		return true;
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

	@Override
	public List<String> getMixins() {
		return null;
	}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
