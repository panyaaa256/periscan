package com.panyaaa256.periscan.server;

import com.panyaaa256.periscan.compat.ChunkPosCompat;
import com.panyaaa256.periscan.network.ScanStartPayload;
import com.panyaaa256.periscan.persist.PeriProfile;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * The area of a scan: chunk coordinates (inclusive) in a dimension. A player's
 * scan takes its results from a shared scan when their areas are equal.
 */
record ScanArea(ResourceKey<Level> dimension, int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ) {

	/** The area a player asked to scan, whichever corners they gave. */
	static ScanArea of(ScanStartPayload request) {
		return new ScanArea(request.dimension(),
				Math.min(ChunkPosCompat.chunkX(request.cornerA()), ChunkPosCompat.chunkX(request.cornerB())),
				Math.min(ChunkPosCompat.chunkZ(request.cornerA()), ChunkPosCompat.chunkZ(request.cornerB())),
				Math.max(ChunkPosCompat.chunkX(request.cornerA()), ChunkPosCompat.chunkX(request.cornerB())),
				Math.max(ChunkPosCompat.chunkZ(request.cornerA()), ChunkPosCompat.chunkZ(request.cornerB())));
	}

	/** The area of a profile whose dimension is the given one. */
	static ScanArea of(ResourceKey<Level> dimension, PeriProfile profile) {
		return new ScanArea(dimension, profile.minX(), profile.minZ(), profile.maxX(), profile.maxZ());
	}
}
