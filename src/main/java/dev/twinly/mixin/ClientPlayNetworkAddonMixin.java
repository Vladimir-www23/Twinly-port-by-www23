package dev.twinly.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.twinly.compat.ModCompat;
import dev.twinly.session.Session;
import dev.twinly.session.SessionManager;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.fabricmc.fabric.impl.networking.client.ClientPlayNetworkAddon;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fabric's join/disconnect events and mod payloads, per session: background accounts don't fire
 * the events, and their payloads go through {@link ModCompat} first.
 */
@Mixin(value = ClientPlayNetworkAddon.class, remap = false)
public abstract class ClientPlayNetworkAddonMixin {
	@Unique private ClientPacketListener twinly$handler;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void twinly$captureHandler(ClientPacketListener handler, Minecraft client, CallbackInfo ci) {
		this.twinly$handler = handler;
	}

	@Inject(method = "invokeInitEvent", at = @At("HEAD"), cancellable = true)
	private void twinly$skipBackgroundInit(CallbackInfo ci) {
		if (SessionManager.inBackground() || isBackgroundHandler()) ci.cancel();
	}

	/**
	 * No JOIN for background sessions. Channel registration still happens, so the server keeps
	 * sending voice/map packets for when the player switches here.
	 */
	@WrapWithCondition(
		method = "onServerReady",
		at = @At(
			value = "INVOKE",
			target = "Lnet/fabricmc/fabric/api/client/networking/v1/ClientPlayConnectionEvents$Join;onPlayReady(Lnet/minecraft/client/multiplayer/ClientPacketListener;Lnet/fabricmc/fabric/api/networking/v1/PacketSender;Lnet/minecraft/client/Minecraft;)V"
		)
	)
	private boolean twinly$skipBackgroundJoin(ClientPlayConnectionEvents.Join listener, ClientPacketListener handler, PacketSender sender, Minecraft client) {
		return !SessionManager.inBackground() && !isBackgroundHandler();
	}

	@Inject(method = "invokeDisconnectEvent", at = @At("HEAD"), cancellable = true)
	private void twinly$skipBackgroundDisconnect(CallbackInfo ci) {
		if (SessionManager.inBackground() || isBackgroundHandler() || (this.twinly$handler != null && SessionManager.isRetired(this.twinly$handler.getConnection()))) {
			ci.cancel();
		}
	}

	@Inject(method = "receive", at = @At("HEAD"), cancellable = true)
	private void twinly$filterPayload(ClientPlayNetworking.PlayPayloadHandler<?> payloadHandler, CustomPacketPayload payload, CallbackInfo ci) {
		if (this.twinly$handler != null && ModCompat.onPlayPayload(this.twinly$handler, payloadHandler, payload)) ci.cancel();
	}

	@Unique
	private boolean isBackgroundHandler() {
		if (this.twinly$handler == null) return false;
		Session s = SessionManager.byConnection(this.twinly$handler.getConnection());
		return SessionManager.isBackground(s);
	}
}
