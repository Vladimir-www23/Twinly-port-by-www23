package dev.twinly.mixin.compat;

import dev.twinly.compat.SimpleVoiceChatCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "de.maxhenkel.voicechat.voice.client.ClientVoicechatConnection", remap = false)
public abstract class SimpleVoiceConnectionMixin {
	@Inject(method = "disconnect", at = @At("HEAD"), cancellable = true)
	private void twinly$disconnectParked(CallbackInfo ci) {
		if (SimpleVoiceChatCompat.handleDisconnect(this)) ci.cancel();
	}

	@Inject(method = "sendToServer", at = @At("HEAD"), cancellable = true)
	private void twinly$preventBackgroundMic(@Coerce Object message, CallbackInfoReturnable<Boolean> cir) {
		if (SimpleVoiceChatCompat.blockMicrophone(this, message)) cir.setReturnValue(false);
	}

	@Redirect(method = "run", at = @At(value = "INVOKE", target = "Lde/maxhenkel/voicechat/intercompatibility/ClientCompatibilityManager;emitVoiceChatConnectedEvent(Lde/maxhenkel/voicechat/voice/client/ClientVoicechatConnection;)V"))
	private void twinly$dispatchForegroundHandshake(@Coerce Object manager, @Coerce Object connection) {
		SimpleVoiceChatCompat.emitConnected(manager, connection);
	}
}
