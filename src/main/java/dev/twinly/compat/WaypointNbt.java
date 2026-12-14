package dev.twinly.compat;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.jspecify.annotations.Nullable;

/** Minecraft 26.3 NbtIo.read(Path) with a read buffer, for local JourneyMap waypoint files only. */
public final class WaypointNbt {
	private WaypointNbt() {}

	public static @Nullable CompoundTag read(Path path) throws IOException {
		if (!Files.exists(path)) return null;
		// Same parser and accounting as the path overload. Always reopen, including when
		// JourneyMap checks its temporary file or backup; never cache unverified data.
		try (var input = Files.newInputStream(path);
				var data = new DataInputStream(new BufferedInputStream(input))) {
			return NbtIo.read(data, NbtAccounter.unlimitedHeap());
		}
	}
}
