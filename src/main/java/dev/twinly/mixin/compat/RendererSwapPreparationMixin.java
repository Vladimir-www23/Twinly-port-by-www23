package dev.twinly.mixin.compat;

import dev.twinly.compat.RendererSwapCompat.DisplayedLevel;
import dev.twinly.compat.RendererSwapCompat.PendingGeometry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only on the exact 26.3 layout. Mirror the first extraction's pending work, never reload mods
 * indiscriminately or warm up frames in a loop. Each flag clears only after that operation succeeds. */
@Mixin(LevelExtractor.class)
public abstract class RendererSwapPreparationMixin implements DisplayedLevel, PendingGeometry {
    @Shadow @Final private Minecraft minecraft;
    @Shadow @Final private LevelRenderer levelRenderer;
    @Shadow private ClientLevel level;
    @Shadow private boolean shouldInvalidateCompiledGeometry;
    @Shadow private boolean shouldResetLevelRenderData;
    @Shadow private int lastViewDistance;
    @Shadow public abstract void allChanged();

    @Unique private volatile @Nullable ClientLevel twinly$shown;

    @Inject(method="setLevel", at=@At("RETURN"))
    private void twinly$publishDisplayedLevel(@Nullable ClientLevel next, CallbackInfo ci) {
        // Twinly's background scopes never set the actual LevelExtractor world.
        twinly$shown = next;
    }

    @Override
    public @Nullable ClientLevel twinly$displayedLevel() { return twinly$shown; }

    @Override
    public void twinly$prepareGeometry(ClientLevel target) {
        if (target != level || !shouldInvalidateCompiledGeometry) return;
        // The ordinary extract() starts with this check. Preserve the current target radius
        // if it changed during activation, so the next frame doesn't immediately rebuild again.
        if (minecraft.options.getEffectiveRenderDistance() != lastViewDistance) allChanged();
        if (shouldResetLevelRenderData) {
            levelRenderer.resetLevelRenderData();
            shouldResetLevelRenderData = false;
        }
        if (shouldInvalidateCompiledGeometry) {
            levelRenderer.invalidateCompiledGeometry(target, minecraft.options,
                minecraft.gameRenderer.mainCamera(), minecraft.getBlockColors());
            shouldInvalidateCompiledGeometry = false;
        }
    }
}
