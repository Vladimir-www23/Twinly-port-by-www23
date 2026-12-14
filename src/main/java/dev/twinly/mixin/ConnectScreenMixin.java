package dev.twinly.mixin;

import dev.twinly.L10n;
import dev.twinly.diagnostics.SwitchDiagnostics;
import dev.twinly.compat.FlashbackCompat;
import dev.twinly.session.LanWorld;
import dev.twinly.session.Session;
import dev.twinly.session.SessionEndpoint;
import dev.twinly.session.SessionManager;
import dev.twinly.ui.HubScreen;
import dev.twinly.ui.Notifications;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.TransferState;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ConnectScreen.class)
abstract class ConnectScreenMixin {
	@Inject(method = "startConnecting", at = @At("HEAD"), cancellable = true)
	private static void twinly$resumeExisting(Screen parent, Minecraft mc, ServerAddress address, ServerData data,
			boolean quickPlay, @Nullable TransferState transfer, CallbackInfo ci) {
		if (!SessionManager.inBackground()) SwitchDiagnostics.connecting(transfer != null);
		if (transfer != null || SessionManager.inBackground()) return;
		SessionManager.syncLauncherIdentity(mc);
		Session existing = SessionManager.sessionOf(mc.getUser(), SessionEndpoint.of(address));
		if (existing == null) {
			// A new vanilla login would tear down the private world. Use the existing background flow.
			if (SessionManager.active() == null && LanWorld.hosting()) {
				ci.cancel();
				mc.gui.setScreen(new HubScreen(parent, HubScreen.Tab.SESSIONS));
				Notifications.push(Notifications.Kind.INFO, L10n.t("twinly.error.multiplayer_only"), "");
			}
			return;
		}
		ci.cancel();
		if (!existing.isActive() && !SessionManager.switchTo(existing)) {
			// A protected switch already explained why it was refused. Keep the current screen.
			if (SessionManager.active() != null && existing.isPlayable() && FlashbackCompat.recording()) return;
			mc.gui.setScreen(new HubScreen(parent, HubScreen.Tab.SESSIONS));
			Notifications.push(Notifications.Kind.INFO, L10n.t("twinly.error.already_online", existing.name(), data.ip),
				existing.status().label());
		}
	}
}
