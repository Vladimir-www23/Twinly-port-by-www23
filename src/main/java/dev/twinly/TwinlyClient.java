package dev.twinly;

import com.mojang.blaze3d.platform.InputConstants;
import dev.twinly.account.AccountStore;
import dev.twinly.compat.ModCompat;
import dev.twinly.session.LaunchProfiles;
import dev.twinly.session.SessionManager;
import dev.twinly.ui.TwinlyScreen;
import dev.twinly.ui.Hud;
import dev.twinly.ui.HubScreen;
import dev.twinly.ui.BrandIcon;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.MixinEnvironment;

public class TwinlyClient implements ClientModInitializer {
	public static final String MOD_ID = "twinly";
	public static final Logger LOGGER = LoggerFactory.getLogger("Twinly");

	private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));
	private static KeyMapping hubKey;
	private static KeyMapping nextKey;
	private static KeyMapping prevKey;

	@Override
	public void onInitializeClient() {
		TwinlyConfig.load();
		AccountStore.load();
		ModCompat.init();
		LaunchProfiles.load();
		if (Boolean.getBoolean("twinly.mixinAudit")) {
			// Dev/compat check (-Dtwinly.mixinAudit=true): load every mixin target now, so a clash with
			// Sodium & co. shows up at startup instead of the first time a server sends some packet.
			ClientLifecycleEvents.CLIENT_STARTED.register(mc -> {
				MixinEnvironment.getCurrentEnvironment().audit();
				LOGGER.info("Mixin audit passed");
			});
		}

		hubKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.twinly.hub", InputConstants.Type.KEYBOARD, InputConstants.KEY_GRAVE, CATEGORY));
		nextKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.twinly.next", InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), CATEGORY));
		prevKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.twinly.prev", InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), CATEGORY));

		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			while (hubKey.consumeClick()) {
				if (mc.gui.screen() == null && mc.level != null) mc.gui.setScreen(new HubScreen(null));
			}
			while (nextKey.consumeClick()) if (mc.gui.screen() == null) SessionManager.cycle(1);
			while (prevKey.consumeClick()) if (mc.gui.screen() == null) SessionManager.cycle(-1);
		});

		HudElementRegistry.attachElementAfter(VanillaHudElements.CHAT, Identifier.fromNamespaceAndPath(MOD_ID, "sessions"), Hud::render);

		ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
			if (screen instanceof PauseScreen pause && pause.showsPauseMenu()) {
				Screens.getWidgets(screen).add(BrandIcon.button(6, 6, L10n.c("twinly.menu.pause_btn"),
					() -> mc.gui.setScreen(new HubScreen(screen))));
				if (SessionManager.active() != null && !mc.isLocalServer()) {
					Screens.getWidgets(screen).add(Button.builder(L10n.c("twinly.btn.park"), b -> SessionManager.parkActive())
						.bounds(6, 34, 110, 20).build());
				}
			} else if (screen instanceof JoinMultiplayerScreen || screen instanceof TitleScreen) {
				int x = screen instanceof JoinMultiplayerScreen ? 6 : w - 30;
				Button button = BrandIcon.button(x, 6, menuLabel(), () -> mc.gui.setScreen(new HubScreen(screen)));
				Screens.getWidgets(screen).add(button);
				ScreenEvents.afterTick(screen).register(s -> {
					Component next = menuLabel();
					if (!next.equals(button.getMessage())) {
						button.setMessage(next);
						button.setTooltip(Tooltip.create(next));
					}
				});
				// The hub key works in the menus too, where key bindings are not ticked.
				ScreenKeyboardEvents.afterKeyPress(screen).register((s, event) -> {
					if (hubKey.matches(event) && !(s.getFocused() instanceof EditBox)) mc.gui.setScreen(new HubScreen(s));
				});
			}
			if (mc.level == null || screen instanceof TwinlyScreen) {
				// Toasts: the in-game HUD is not drawn in menus, and Twinly screens blur it.
				ScreenEvents.afterForeground(screen).register((s, g, mx, my, delta) -> Hud.renderOverScreen(g));
			}
		});
	}

	private static Component menuLabel() {
		int live = SessionManager.liveCount();
		return live > 0 ? L10n.c("twinly.menu.online_btn", live) : L10n.c("twinly.menu.title_btn");
	}

	public static KeyMapping hubKey() {
		return hubKey;
	}

	private static boolean dataDirChecked;

	public static Path dataDir() {
		Path dir = Minecraft.getInstance().gameDirectory.toPath().resolve("twinly");
		if (!dataDirChecked) {
			dataDirChecked = true;
			// the mod used to be called Haos: take its accounts, profiles and settings along
			Path old = dir.resolveSibling("haos");
			if (!Files.exists(dir) && Files.isDirectory(old)) {
				try {
					Files.move(old, dir);
					LOGGER.info("Moved {} to {}", old, dir);
				} catch (IOException e) {
					LOGGER.warn("Could not move {} to {}", old, dir, e);
				}
			}
		}
		return dir;
	}

	public static String version() {
		return FabricLoader.getInstance().getModContainer(MOD_ID).map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("dev");
	}
}
