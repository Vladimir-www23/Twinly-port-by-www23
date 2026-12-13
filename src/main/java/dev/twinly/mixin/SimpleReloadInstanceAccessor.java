package dev.twinly.mixin;

import java.util.concurrent.CompletableFuture;
import net.minecraft.server.packs.resources.SimpleReloadInstance;
import net.minecraft.util.Unit;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(SimpleReloadInstance.class)
public interface SimpleReloadInstanceAccessor {
	/** Completes once every listener has prepared; the main-thread apply steps follow. */
	@Accessor("allPreparations")
	CompletableFuture<Unit> twinly$allPreparations();
}
