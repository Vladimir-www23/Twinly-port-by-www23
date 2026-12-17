package dev.twinly.mixin.compat;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.twinly.compat.JourneyMapCompat;
import java.io.File;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "journeymap.client.thread.RunnableTask$Inner", remap = false)
public abstract class JourneyMapSessionTaskMixin {
	@WrapMethod(method = "run")
	private void twinly$workerScope(Operation<Void> original) {
		JourneyMapCompat.runTask(() -> original.call());
	}

	@WrapOperation(method = "run", at = @At(value = "INVOKE",
		target = "Ljourneymap/client/io/FileHandler;getJMWorldDir(Lnet/minecraft/client/Minecraft;)Ljava/io/File;"), require = 0)
	private File twinly$mappingDirectory(Minecraft client, Operation<File> original) {
		File selected = JourneyMapCompat.selectedWorld();
		return selected != null ? selected : original.call(client);
	}
}
