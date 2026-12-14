package dev.twinly.session;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/** Re-announce cached terrain once when switching back to a retained client level. */
final class TerrainActivation {
	private TerrainActivation() {}

	static void restore(ClientLevel level) {
		// Sodium owns its own terrain renderer; do not poke its chunk tracking.
		if (FabricLoader.getInstance().isModLoaded("sodium")) return;

		// 26.2+ clears SectionOcclusionGraph on a level change but ClientChunkCache only
		// sends deltas. A previously rendered level already consumed its initial adds.
		var cache = level.getChunkSource();
		if (cache.getLoadedChunksCount() == 0) return;
		var pending = cache.addedLoadedChunks();
		var storage = cache.storage;
		var slots = storage.chunks;
		for (int i = 0; i < slots.length(); i++) {
			var chunk = slots.get(i);
			if (chunk == null) continue;
			var pos = chunk.getPos();
			if (pending.contains(pos.pack())) continue;
			// Ring slots can outlive a view-center move. Only re-announce valid entries.
			if (cache.getChunk(pos.x(), pos.z(), ChunkStatus.FULL, false) != chunk) continue;
			// Vanilla bookkeeping only: no packet replay, level callbacks or light changes.
			storage.onChunkAdded(chunk);
		}
	}
}
