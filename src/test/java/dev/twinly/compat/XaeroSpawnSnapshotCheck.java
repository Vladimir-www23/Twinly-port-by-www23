package dev.twinly.compat;

public final class XaeroSpawnSnapshotCheck {
	public static void main(String[] args) {
		var snapshot = new XaeroSpawnSnapshot<Object, Object, Object>();
		Object first = new String("server"), second = new String("server");
		Object overworld = new String("overworld"), proxy = new String("overworld");
		Object spawnA = new Object(), spawnB = new Object(), newer = new Object();
		check(snapshot.match(first, overworld) == null);
		snapshot.capture(first, overworld, spawnA);
		check(snapshot.match(first, overworld) == spawnA);
		check(snapshot.match(second, overworld) == null);
		check(snapshot.match(first, proxy) == null);
		check(snapshot.match(null, overworld) == null);
		check(snapshot.match(first, null) == null);
		snapshot.capture(first, overworld, newer);
		check(snapshot.match(first, overworld) == newer);
		snapshot.capture(first, proxy, spawnB);
		check(snapshot.match(first, overworld) == null);
		check(snapshot.match(first, proxy) == spawnB);
		snapshot.clear();
		check(snapshot.match(first, proxy) == null);
	}

	private static void check(boolean value) { if (!value) throw new AssertionError("Xaero world snapshot mismatch"); }
}
