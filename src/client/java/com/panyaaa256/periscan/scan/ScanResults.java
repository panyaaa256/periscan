package com.panyaaa256.periscan.scan;

import com.panyaaa256.periscan.zone.Zone;
import com.panyaaa256.periscan.zone.ZoneLayout;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.EnumMap;

/**
 * What the scan has found so far, whichever side scans: written by the
 * {@link ClientScan} and drawn by the renderer. The sets stay the same objects
 * from one scan to the next. Outside this package, do not modify them.
 */
public final class ScanResults {
	private final EnumMap<Zone, ChunkIndexedPositions> highlights = new EnumMap<>(Zone.class);
	private final FallingRunTracker fallingRuns = new FallingRunTracker();
	private final ChunkIndexedPositions obsidianRisk = new ChunkIndexedPositions();
	private final LongOpenHashSet pendingChunks = new LongOpenHashSet();

	ScanResults() {
		for (Zone zone : Zone.VALUES) {
			highlights.put(zone, new ChunkIndexedPositions());
		}
	}

	/**
	 * Highlighted blocks of the zone (BlockPos longs), with the per-chunk index
	 * and change record the renderer uses.
	 */
	public ChunkIndexedPositions zone(Zone zone) {
		return highlights.get(zone);
	}

	/** Falling-block run highlights with runs along the X axis. */
	public ChunkIndexedPositions fallingAlongX() {
		return fallingRuns.alongXIndex();
	}

	/** Falling-block run highlights with runs along the Z axis. */
	public ChunkIndexedPositions fallingAlongZ() {
		return fallingRuns.alongZIndex();
	}

	/** Lava sources the eater will turn to obsidian (only a server works them out). */
	public ChunkIndexedPositions obsidianRisk() {
		return obsidianRisk;
	}

	/** Chunks in the region not scanned yet (as ChunkPos longs). */
	public LongOpenHashSet pendingChunks() {
		return pendingChunks;
	}

	FallingRunTracker fallingRuns() {
		return fallingRuns;
	}

	/** Marks the chunks of the layout pending, until they are scanned. */
	void addPendingChunks(ZoneLayout chunks) {
		chunks.forEachChunk(pendingChunks::add);
	}

	/** Removes the block (a BlockPos long) from every zone. */
	void removeBlock(long pos) {
		for (ChunkIndexedPositions set : highlights.values()) {
			set.remove(pos);
		}
	}

	/** Removes the highlights of the chunk: the zones' and the falling-block runs'. */
	void removeChunk(int chunkX, int chunkZ) {
		for (ChunkIndexedPositions set : highlights.values()) {
			set.removeChunk(chunkX, chunkZ);
		}
		fallingRuns.clearChunk(chunkX, chunkZ);
	}

	void clear() {
		for (ChunkIndexedPositions set : highlights.values()) {
			set.clear();
		}
		fallingRuns.clear();
		obsidianRisk.clear();
		pendingChunks.clear();
	}
}
