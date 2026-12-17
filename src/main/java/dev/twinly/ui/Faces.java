package dev.twinly.ui;

import com.mojang.authlib.GameProfile;
import dev.twinly.session.Session;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.world.entity.player.PlayerSkin;

/** A profile lookup is only for a saved account without a session. Never cache a live skin by UUID. */
public final class Faces {
	private static final Map<UUID, Supplier<PlayerSkin>> LOOKUPS = new HashMap<>();

	private Faces() {}

	public static PlayerSkin skin(UUID uuid, String name) {
		Supplier<PlayerSkin> lookup = LOOKUPS.computeIfAbsent(uuid, id -> {
			try {
				return Minecraft.getInstance().getSkinManager().createLookup(new GameProfile(id, name), false);
			} catch (Throwable t) {
				PlayerSkin fallback = DefaultPlayerSkin.get(id);
				return () -> fallback;
			}
		});
		return lookup.get();
	}

	public static PlayerSkin skin(Session s) {
		ClientPacketListener listener = s.listener();
		var player = s.player();
		if (listener == null || player == null || player.connection != listener) {
			return DefaultPlayerSkin.get(s.user.getProfileId());
		}
		// A server may assign a different UUID or skin from the launcher profile. For the
		// displayed entity, use the same skin that Minecraft renders (including overrides).
		Minecraft mc = Minecraft.getInstance();
		var foreground = mc.player;
		// While the hub is open from the title screen, skin lookups in the live tab
		// list may consult the foreground profile. It does not exist while parked.
		if (foreground == null) return DefaultPlayerSkin.get(player.getUUID());
		if (foreground == player && mc.getConnection() == listener) return player.getSkin();

		// AbstractClientPlayer.getSkin() can lazily read the *foreground* connection. A
		// parked entity must resolve only against its own live tab-list entry, even when
		// both servers have the same account. Re-read after texture downloads or updates.
		UUID id = player.getUUID();
		PlayerInfo info = listener.getPlayerInfo(id);
		return info != null ? info.getSkin() : DefaultPlayerSkin.get(id);
	}

	public static void draw(GuiGraphicsExtractor g, PlayerSkin skin, int x, int y, int size) {
		PlayerFaceExtractor.extractRenderState(g, skin, x, y, size);
	}
}
