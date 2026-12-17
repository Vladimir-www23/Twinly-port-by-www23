package dev.twinly.mixin.compat;

import dev.twinly.compat.JourneyMapCompat;
import java.nio.file.Path;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

@Pseudo
@Mixin(targets = "journeymap.client.model.region.RegionCoord", remap = false)
public abstract class JourneyMapSessionRegionMixin implements JourneyMapCompat.Region {
	@Shadow @Final public Path dimDir;

	@Override
	public Path twinly$dimensionFolder() {
		return dimDir;
	}
}
