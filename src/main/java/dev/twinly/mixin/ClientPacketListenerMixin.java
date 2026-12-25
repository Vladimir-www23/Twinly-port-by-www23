package dev.twinly.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.twinly.compat.ModCompat;
import dev.twinly.diagnostics.SwitchDiagnostics;
import dev.twinly.diagnostics.SwitchDiagnostics.Kind;
import dev.twinly.session.SessionDiagnostics;
import java.util.UUID;
import net.minecraft.client.server.IntegratedServer;
import dev.twinly.session.ChunkDeferral;
import dev.twinly.session.Session;
import dev.twinly.session.SessionManager;
import net.minecraft.client.ClientRecipeBook;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.ping.ClientboundPongResponsePacket;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundChunksBiomesPacket;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundSetDefaultSpawnPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundStartConfigurationPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Adopts the vanilla session, and keeps chunk data of background sessions unparsed
 * (see {@link ChunkDeferral}). Every hook first runs on the network thread, where it does
 * nothing and lets vanilla move the packet to the client thread.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
	@Inject(method = "handleLogin", at = @At("HEAD"))
	private void twinly$loginNewWorld(ClientboundLoginPacket packet, CallbackInfo ci) {
		if (Minecraft.getInstance().isSameThread()) {
			ModCompat.onLoginPacket((ClientPacketListener) (Object) this, packet);
		}
		ChunkDeferral.onNewWorld();
	}

	/** Vanilla records the player who must survive Stop sharing and be saved as host.
	 * A second network login in this same process must not overwrite that UUID. */
	@WrapWithCondition(method = "handleLogin", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/server/IntegratedServer;setUUID(Ljava/util/UUID;)V"))
	private boolean twinly$keepLocalOwner(IntegratedServer server, UUID id) {
		Session s = SessionManager.byConnection(((ClientPacketListener) (Object) this).getConnection());
		return s == null || !s.managed;
	}

	@Inject(method = "handleLogin", at = @At("TAIL"))
	private void twinly$adopt(ClientboundLoginPacket packet, CallbackInfo ci) {
		if (!SessionManager.inBackground()) SessionManager.adoptForeground((ClientPacketListener) (Object) this);
		else SessionManager.onBackgroundLogin();
	}

	@Inject(method = "handleConfigurationStart", at = @At("HEAD"))
	private void twinly$reconfigure(ClientboundStartConfigurationPacket packet, CallbackInfo ci) {
		if (Minecraft.getInstance().isSameThread()) {
			SessionManager.onConfigurationStart((ClientPacketListener) (Object) this);
		}
	}

	/** Recipe book collections and their search index: built when the player switches here. */
	@Inject(method = "refreshRecipeBook", at = @At("HEAD"), cancellable = true)
	private void twinly$deferRecipeBook(ClientRecipeBook book, CallbackInfo ci) {
		if (SessionManager.markSearchDirty()) ci.cancel();
	}

	/** Not moved to the client thread by vanilla: measure on the network thread, without tick delay. */
	@Inject(method = "handlePongResponse", at = @At("HEAD"))
	private void twinly$pong(ClientboundPongResponsePacket packet, CallbackInfo ci) {
		Session s = SessionManager.byConnection(((ClientCommonPacketListenerImpl) (Object) this).connection);
		if (s != null) s.onPong(packet.time());
	}

	@Inject(method = "handleSetSpawn", at = @At("TAIL"))
	private void twinly$xaeroSpawn(ClientboundSetDefaultSpawnPositionPacket packet, CallbackInfo ci) {
		ModCompat.onSpawnPacket((ClientPacketListener) (Object) this, packet);
	}

	@Inject(method = "handleRespawn", at = @At("HEAD"))
	private void twinly$respawnNewWorld(ClientboundRespawnPacket packet, CallbackInfo ci) {
		if (Minecraft.getInstance().isSameThread()) {
			Session s = SessionManager.byConnection(((ClientPacketListener) (Object) this).getConnection());
			if (s != null && !s.closed) {
				s.resetPing();
				SwitchDiagnostics.trigger(Kind.RESPAWN_BEGIN, SessionDiagnostics.owner(s));
			}
		}
		ChunkDeferral.onNewWorld();
	}

	@Inject(method = "handleLevelChunkWithLight", at = @At("HEAD"), cancellable = true)
	private void twinly$chunk(ClientboundLevelChunkWithLightPacket packet, CallbackInfo ci) {
		if (ChunkDeferral.onChunk(packet)) ci.cancel();
	}

	@Inject(method = "handleForgetLevelChunk", at = @At("HEAD"), cancellable = true)
	private void twinly$forget(ClientboundForgetLevelChunkPacket packet, CallbackInfo ci) {
		if (ChunkDeferral.onForget(packet)) ci.cancel();
	}

	@Inject(method = "handleBlockUpdate", at = @At("HEAD"), cancellable = true)
	private void twinly$block(ClientboundBlockUpdatePacket packet, CallbackInfo ci) {
		if (ChunkDeferral.onUpdate(packet, SectionPos.blockToSectionCoord(packet.getPos().getX()), SectionPos.blockToSectionCoord(packet.getPos().getZ()))) ci.cancel();
	}

	@Inject(method = "handleChunkBlocksUpdate", at = @At("HEAD"), cancellable = true)
	private void twinly$section(ClientboundSectionBlocksUpdatePacket packet, CallbackInfo ci) {
		if (ChunkDeferral.onUpdate(packet, packet.sectionPos.x(), packet.sectionPos.z())) ci.cancel();
	}

	@Inject(method = "handleBlockEntityData", at = @At("HEAD"), cancellable = true)
	private void twinly$blockEntity(ClientboundBlockEntityDataPacket packet, CallbackInfo ci) {
		if (ChunkDeferral.onUpdate(packet, SectionPos.blockToSectionCoord(packet.getPos().getX()), SectionPos.blockToSectionCoord(packet.getPos().getZ()))) ci.cancel();
	}

	@Inject(method = "handleLightUpdatePacket", at = @At("HEAD"), cancellable = true)
	private void twinly$light(ClientboundLightUpdatePacket packet, CallbackInfo ci) {
		if (ChunkDeferral.onUpdate(packet, packet.x(), packet.z())) ci.cancel();
	}

	@Inject(method = "handleChunksBiomes", at = @At("HEAD"), cancellable = true)
	private void twinly$biomes(ClientboundChunksBiomesPacket packet, CallbackInfo ci) {
		if (ChunkDeferral.onBiomes(packet)) ci.cancel();
	}
}
