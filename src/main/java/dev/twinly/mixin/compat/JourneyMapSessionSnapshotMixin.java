package dev.twinly.mixin.compat;

import dev.twinly.compat.JourneyMapCompat;
import java.nio.file.Path;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "journeymap.common.chunk.JMChunkSnapshot", remap = false)
public abstract class JourneyMapSessionSnapshotMixin implements JourneyMapCompat.Origin {
	@Unique private boolean twinly$live;
	@Unique private @Nullable Path twinly$origin;

	@Override
	public void twinly$tagLiveMap(@Nullable Path directory) {
		twinly$live = true;
		twinly$origin = directory;
	}

	@Override
	public boolean twinly$acceptsFolder(Path cacheFolder) {
		return JourneyMapCompat.destinationAgrees(twinly$live, twinly$origin, cacheFolder);
	}

	@Inject(method = "fromLevelChunk", at = @At("RETURN"), require = 0)
	private static void twinly$remember(LevelChunk chunk, @Nullable DataLayer light, CallbackInfoReturnable<Object> ci) {
		JourneyMapCompat.tagSnapshot(ci.getReturnValue(), chunk.getLevel());
	}
}
