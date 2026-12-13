package dev.twinly.session;

import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.ProgressScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.WinScreen;
import net.minecraft.client.gui.screens.dialog.DialogScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.multiplayer.CodeOfConductScreen;
import net.minecraft.client.gui.screens.multiplayer.ServerReconfigScreen;

/** Classifies screens a background session tries to open. */
final class SessionScreens {
	private SessionScreens() {}

	/** Loading/progress screens: never worth showing later. */
	static boolean isTransient(Screen screen) {
		return screen instanceof LevelLoadingScreen
			|| screen instanceof ProgressScreen
			|| screen instanceof GenericMessageScreen
			|| screen instanceof ServerReconfigScreen
			|| screen instanceof DisconnectedScreen
			|| screen instanceof ConnectScreen
			|| screen instanceof WinScreen;
	}

	/** Screens waiting for the player's answer (server rules, dialogs, menus). */
	static boolean needsAttention(Screen screen) {
		return screen instanceof CodeOfConductScreen
			|| screen instanceof DialogScreen<?>
			|| screen instanceof ConfirmScreen
			|| screen instanceof AbstractContainerScreen<?>;
	}
}
