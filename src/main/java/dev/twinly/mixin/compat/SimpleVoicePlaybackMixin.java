package dev.twinly.mixin.compat;

import dev.twinly.compat.SimpleVoiceChatCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "de.maxhenkel.voicechat.voice.client.ClientVoicechat", remap = false)
public abstract class SimpleVoicePlaybackMixin {
	@Inject(method = "processSoundPacket", at = @At("HEAD"), cancellable = true)
	private void twinly$skipParkedPlayback(CallbackInfo ci) {
		if (SimpleVoiceChatCompat.isSilent(this)) ci.cancel();
	}
}
