package dev.twinly.ui;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.MouseButtonEvent;
import org.jspecify.annotations.Nullable;

/** Read the installed mods' live settings, not defaults or a second copy of their config files. */
final class InventoryGestureSettings {
	private InventoryGestureSettings() {}

	record Wheel(boolean inverted, boolean positionAware, boolean reverseSearch, boolean alwaysOne) {
		boolean push(int steps, boolean overPlayerInventory) {
			return (steps < 0) ^ inverted ^ (positionAware && overPlayerInventory);
		}
	}

	/** A fractional scroll belongs only to the same gesture; direction changes discard it. */
	static final class Steps {
		private double remainder;

		void reset() {
			remainder = 0;
		}

		int take(double delta, boolean alwaysOne) {
			if (!Double.isFinite(delta) || delta == 0) {
				reset();
				return 0;
			}
			if (alwaysOne || Math.signum(remainder) != Math.signum(delta)) reset();
			remainder += alwaysOne ? Math.signum(delta) : delta;
			int whole = (int) remainder;
			// One input event can contain several notches, but must not produce unbounded traffic.
			if (Math.abs(remainder) >= 8) reset();
			else remainder -= whole;
			return Math.clamp(whole, -8, 8);
		}
	}

	static @Nullable Wheel wheel() {
		if (!FabricLoader.getInstance().isModLoaded("mousetweaks")) return null;
		try {
			Object config = Class.forName("yalter.mousetweaks.Main").getField("config").get(null);
			if (config == null || !config.getClass().getField("wheelTweak").getBoolean(config)) return null;
			Object direction = config.getClass().getField("wheelScrollDirection").get(config);
			var order = (Enum<?>) config.getClass().getField("wheelSearchOrder").get(config);
			var scaling = (Enum<?>) config.getClass().getField("scrollItemScaling").get(config);
			return new Wheel((boolean) direction.getClass().getMethod("isInverted").invoke(direction),
				(boolean) direction.getClass().getMethod("isPositionAware").invoke(direction),
				order.name().equals("LAST_TO_FIRST"), scaling.name().equals("ALWAYS_ONE"));
		} catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
			return null;
		}
	}

	/** Check the actual Kuma mouse binding, including remaps; never infer Ctrl from a mod id. */
	static boolean singleTransfer(MouseButtonEvent event) {
		if (!FabricLoader.getInstance().isModLoaded("inventoryessentials")) return false;
		try {
			String prefix = "net.blay09.mods.inventoryessentials.";
			Class<?> config = Class.forName(prefix + "InventoryEssentialsConfig");
			if (!config.getField("enableSingleTransfer").getBoolean(config.getMethod("getActive").invoke(null))) return false;
			var keyField = Class.forName(prefix + "client.ModKeyMappings").getField("keySingleTransfer");
			Object mapping = keyField.get(null);
			if (mapping == null || !(boolean) keyField.getType().getMethod("isContextActive").invoke(mapping)) return false;
			Object binding = keyField.getType().getMethod("getBinding").invoke(mapping);
			Object button = binding.getClass().getMethod("key").invoke(binding);
			if (!InputConstants.Type.MOUSE.getOrCreate(event.button()).equals(button)) return false;
			Object mods = binding.getClass().getMethod("modifiers").invoke(binding);
			// A bulk-transfer chord must not also count as a single transfer.
			int count = (event.hasControlDown() ? 1 : 0) + (event.hasAltDown() ? 1 : 0) + (event.hasShiftDown() ? 1 : 0);
			List<?> configured = (List<?>) mods.getClass().getMethod("asList").invoke(mods);
			return configured.size() == count && (boolean) mods.getClass().getMethod("test", InputWithModifiers.class).invoke(mods, event);
		} catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
			return false;
		}
	}
}
