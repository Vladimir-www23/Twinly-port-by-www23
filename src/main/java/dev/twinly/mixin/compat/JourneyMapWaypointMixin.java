package dev.twinly.mixin.compat;

import dev.twinly.compat.JourneyCache;
import dev.twinly.compat.WaypointNbt;
import java.io.IOException;
import java.nio.file.Path;
import net.minecraft.nbt.CompoundTag;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * JourneyMap 6.0.10 reloads and verifies waypoint NBT synchronously on dimension changes.
 * Avoid tiny native reads on the render thread. Do not change lifecycle, writes or validation.
 */
@Pseudo
@Mixin(targets = "journeymap.client.waypoint.ClientWaypointDAO", remap = false)
public abstract class JourneyMapWaypointMixin {
	@Redirect(method = "load()Lnet/minecraft/nbt/CompoundTag;",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/NbtIo;read(Ljava/nio/file/Path;)Lnet/minecraft/nbt/CompoundTag;"),
		require = 0)
	private @Nullable CompoundTag twinly$readWaypointData(Path path) throws IOException {
		return JourneyCache.read(path);
	}

	@Redirect(method = "verifyFile(Ljava/io/File;)Z",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/nbt/NbtIo;read(Ljava/nio/file/Path;)Lnet/minecraft/nbt/CompoundTag;"),
		require = 0)
	private static @Nullable CompoundTag twinly$readForVerification(Path path) throws IOException {
		return WaypointNbt.read(path);
	}
}
