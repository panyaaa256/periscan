package com.panyaaa256.periscan.server;

import net.minecraft.server.MinecraftServer;

/**
 * Takes the results of a {@link SharedScan} it is attached to, as they come.
 * The shared scan knows its listeners only through this. Called on the server
 * thread.
 */
interface SharedScanListener {
	/** The shared scan has had the turn of the chunk (a ChunkPos long), whatever it found there. */
	void sharedChunkDone(long chunkKey);

	/** The shared scan's obsidian prediction changed in the chunk (a ChunkIndexedPositions key). */
	void sharedRiskChanged(long chunkKey);

	/**
	 * The shared scan was made again or ended. The listener keeps it, as it
	 * is, until it detaches itself.
	 */
	void sharedScanRetired(MinecraftServer server, String profile);
}
