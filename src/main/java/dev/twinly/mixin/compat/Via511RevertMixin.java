package dev.twinly.mixin.compat;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import dev.twinly.compat.ProtocolRestorations;
import dev.twinly.compat.ViaAccountHooks;
import io.netty.channel.Channel;
import io.netty.channel.local.LocalChannel;
import io.netty.util.AttributeKey;
import net.minecraft.network.Connection;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** VFP 5.1.1's vanilla close listener rereads a shared, nullable field on the Netty thread. */
@Pseudo
@Mixin(targets = "com.viaversion.viafabricplus.protocoltranslator.ProtocolTranslationImpl", remap = false)
public abstract class Via511RevertMixin implements ViaAccountHooks.Adapter {
	@Shadow @Final public static AttributeKey<Connection> MINECRAFT_CONNECTION_ATTRIBUTE_KEY;
	@Shadow @Final public static AttributeKey<ProtocolVersion> TARGET_VERSION_ATTRIBUTE_KEY;
	@Shadow private ProtocolVersion targetVersion;
	@Shadow public abstract void setTargetVersion(ProtocolVersion version, boolean revert);
	@Unique private final ThreadLocal<ProtocolVersion[]> twinly$join = new ThreadLocal<>();
	// A local server may register its channel asynchronously from doWorldLoad's caller.
	@Unique private ProtocolVersion[] twinly$localJoin;
	@Unique private final ProtocolRestorations<Channel,ProtocolVersion> twinly$restores = new ProtocolRestorations<>();

	@Inject(method = "<init>", at = @At("RETURN"))
	private void twinly$install(CallbackInfo ci) { ViaAccountHooks.install(this); }

	// Selection runs on connector/UI threads; disconnect callbacks run on Netty threads.
	@WrapMethod(method = "setTargetVersion(Lcom/viaversion/viaversion/api/protocol/version/ProtocolVersion;Z)V")
	private void twinly$serialize(ProtocolVersion version, boolean revert, Operation<Void> original) {
		synchronized (this) {
			ProtocolVersion before = targetVersion;
			original.call(version, revert);
			if (revert) {
				ProtocolVersion[] join = { before, version };
				twinly$join.set(join);
				Minecraft mc = Minecraft.getInstance();
				if (mc != null && mc.isSameThread()) twinly$localJoin = join;
			}
		}
	}

	@Inject(method = "injectionPreviousVersionHandler(Lio/netty/channel/Channel;)V", at = @At("HEAD"), cancellable = true)
	private void twinly$bind(Channel ch, CallbackInfo ci) {
		synchronized (this) {
			ProtocolVersion actual = ch.attr(TARGET_VERSION_ATTRIBUTE_KEY).get();
			// A connection which failed before the pipeline initializer still owns this join's selection.
			ProtocolVersion[] own;
			if (ch instanceof LocalChannel) {
				own = twinly$localJoin;
				twinly$localJoin = null;
				if (twinly$join.get() == own) twinly$join.remove();
			} else {
				own = twinly$join.get();
				twinly$join.remove();
				if (twinly$localJoin == own) twinly$localJoin = null;
			}
			// A TCP registration without its initiating snapshot must not borrow a different
			// thread's revert. The effective wire protocol can differ from the UI after AUTO timed out.
			ProtocolVersion selection = own != null ? own[1] : targetVersion;
			// Only local world's native selection is also authoritative without a pipeline attribute.
			twinly$track(ch, actual != null ? actual : ch instanceof LocalChannel && own != null ? selection : null,
				selection, own != null ? own[0] : null, true);
		}
		ci.cancel();
	}

	@Override public synchronized void twinly$background(Channel ch) {
		// Only observe an actual installed pipeline; background joins never consume a foreground revert.
		twinly$track(ch, ch.attr(TARGET_VERSION_ATTRIBUTE_KEY).get(), null, null, false);
	}

	@Override public synchronized void twinly$selected(Connection connection) {
		twinly$restores.resolve(ch -> ch.attr(TARGET_VERSION_ATTRIBUTE_KEY).get());
		ProtocolVersion selected = twinly$restores.select(
			ch -> ch.attr(MINECRAFT_CONNECTION_ATTRIBUTE_KEY).get() == connection, targetVersion);
		if (selected != null) setTargetVersion(selected, false);
	}

	@Unique private void twinly$track(Channel ch, ProtocolVersion actual, ProtocolVersion selection, ProtocolVersion before, boolean front) {
		if (!twinly$restores.add(ch, actual, selection, before, front)) return;
		ch.closeFuture().addListener(done -> {
			synchronized (this) {
				twinly$restores.resolve(c -> c.attr(TARGET_VERSION_ATTRIBUTE_KEY).get());
				ProtocolVersion restore = twinly$restores.close(ch, targetVersion);
				if (restore != null) setTargetVersion(restore, false);
			}
		});
	}
}
