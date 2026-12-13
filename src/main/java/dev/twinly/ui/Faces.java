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

/** Player heads for accounts and sessions; skins load lazily and are cached per UUID. */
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
		ClientPacketListener l = s.listener();
		if (l != null && Minecraft.getInstance().player != null) {
			PlayerInfo info = l.getPlayerInfo(s.user.getProfileId());
			if (info != null) return info.getSkin();
		}
		return skin(s.user.getProfileId(), s.name());
	}

	public static void draw(GuiGraphicsExtractor g, PlayerSkin skin, int x, int y, int size) {
		PlayerFaceExtractor.extractRenderState(g, skin, x, y, size);
	}
}
