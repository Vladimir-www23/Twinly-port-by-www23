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

	private static void cacheChecks(Path path, CompoundTag data) throws IOException {
		Object listener = new Object(), level = new Object();
		var a = JourneyCache.scopeFor(1, listener, level, "overworld");
		var b = JourneyCache.scopeFor(2, listener, level, "overworld");
		check(a != b && a == JourneyCache.scopeFor(1, listener, level, "overworld"), "owner scope");
		try {
			var first = a.read(path);
			check(data.equals(first), "cold read");
			first.putInt("edited", 1);
			var second = a.read(path);
			check(data.equals(second), "alias from cold read");
			second.putInt("edited", 2);
			check(data.equals(a.read(path)), "alias from warm read");
			check(data.equals(b.read(path)), "second owner read");
			var stamp = Files.getLastModifiedTime(path);
			long size = Files.size(path);
			CompoundTag changed = data.copy();
			changed.getCompoundOrEmpty("id-0").putInt("x", 1401);
			NbtIo.write(changed, path);
			Files.setLastModifiedTime(path, stamp);
			check(Files.size(path) == size && !data.equals(changed), "same-size test fixture");
			check(changed.equals(a.read(path)) && changed.equals(b.read(path)), "same-size, same-time edit");
			JourneyCache.worldIdChanged();
			var mapped = JourneyCache.scopeFor(1, listener, level, "overworld");
			check(mapped != a && changed.equals(mapped.read(path)), "late JourneyMap World ID");
			check(mapped != JourneyCache.scopeFor(1, listener, level, "nether"), "dimension change");
			check(!mapped.matches(listener, new Object(), "overworld"), "vanilla level change");
			check(!mapped.matches(new Object(), level, "overworld"), "connection change");
			Files.delete(path);
			check(mapped.read(path) == null, "deleted file");
			Files.write(path, new byte[] {3, 0, 0, 0, 0, 0, 0});
			try {
				mapped.read(path);
				throw new AssertionError("corrupt file accepted");
			} catch (IOException | RuntimeException expected) {
				check(expected.getClass() == failure(path, false), "corruption error mismatch");
			}
			CompoundTag large = new CompoundTag();
			large.putByteArray("blob", new byte[512 * 1024]);
			NbtIo.write(large, path);
			check(large.equals(mapped.read(path)), "oversize fallback");
			NbtIo.write(data, path);
		} finally {
			JourneyCache.forget(1);
			JourneyCache.forget(2);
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
			cacheChecks(path, data);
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
