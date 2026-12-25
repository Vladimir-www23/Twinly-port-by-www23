package dev.twinly.mixin.compat;

import dev.twinly.compat.RendererSwapCompat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The exact Entity Culling 1.11.3 provider reads the mutable global world once per ray.
 * Route that read to the world the renderer really owns while background sessions tick. */
@Pseudo
@Mixin(targets="dev.tr7zw.entityculling.Provider", remap=false)
public abstract class EntityCullingProviderMixin {
    @Redirect(method="prepareChunk", at=@At(value="FIELD",
        target="Lnet/minecraft/client/Minecraft;level:Lnet/minecraft/client/multiplayer/ClientLevel;"))
    private ClientLevel twinly$screenWorld(Minecraft client) {
        return RendererSwapCompat.cullingWorld(client);
    }
}
