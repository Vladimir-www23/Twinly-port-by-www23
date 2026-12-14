package dev.twinly.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.ResourceLoadStateTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Minecraft.class)
public interface MinecraftAccessor {
	@Accessor("reloadStateTracker")
	ResourceLoadStateTracker twinly$reloadStateTracker();

	@Accessor("isLocalServer")
	void twinly$setLocalServer(boolean local);
}
