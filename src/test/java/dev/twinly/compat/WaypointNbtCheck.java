package dev.twinly.compat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;

/** No JourneyMap dependency, real profile or game launch. */
public final class WaypointNbtCheck {
	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}

	private static Class<?> failure(Path path, boolean buffered) {
		try {
			if (buffered) WaypointNbt.read(path);
			else NbtIo.read(path);
			throw new AssertionError("invalid input accepted");
		} catch (IOException | RuntimeException expected) {
			return expected.getClass();
		}
	}

	public static void main(String[] args) throws IOException {
		Path folder = Files.createTempDirectory("twinly-waypoint-test");
		Path path = folder.resolve("waypoints.dat");
		try {
			check(NbtIo.read(path) == null && WaypointNbt.read(path) == null, "missing file");
			CompoundTag data = new CompoundTag();
			for (int i = 0; i < 311; i++) {
				CompoundTag point = new CompoundTag();
				point.putString("name", "Waypoint " + i);
				point.putInt("x", 1400 + i);
				point.putByteArray("icon", new byte[384]);
				data.put("id-" + i, point);
			}
			NbtIo.write(data, path);
			byte[] bytes = Files.readAllBytes(path);
			check(data.equals(NbtIo.read(path)) && data.equals(WaypointNbt.read(path)), "NBT mismatch");
			check(Arrays.equals(bytes, Files.readAllBytes(path)), "read modified file");
			data.putString("update", "new version");
			NbtIo.write(data, path);
			check(data.equals(WaypointNbt.read(path)), "verification used stale data");
			for (int len : new int[]{0, 1, bytes.length / 2, bytes.length - 1}) {
				Files.write(path, Arrays.copyOf(bytes, len));
				check(failure(path, true) == failure(path, false), "error mismatch at length " + len);
			}
		} finally {
			Files.deleteIfExists(path);
			Files.deleteIfExists(folder);
		}
		System.out.println("Waypoint NBT checks passed");
	}
}
