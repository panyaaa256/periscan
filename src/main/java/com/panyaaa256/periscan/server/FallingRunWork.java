package com.panyaaa256.periscan.server;

import com.panyaaa256.periscan.scan.FallingRunTracker;
import com.panyaaa256.periscan.scan.ZoneScanner;
import com.panyaaa256.periscan.zone.ZoneLayout;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.List;

/**
 * Works out the falling-block runs of a player's scan on the server: keeps the
 * blocks of the trenches as they were scanned, as their chunks need not stay
 * loaded, and the runs found in them. The counterpart of
 * {@link ObsidianRiskWork} for the trenches. The layers scanned (minY to maxY)
 * are the same for every call.
 */
final class FallingRunWork {
	private final ZoneScanner scanner;
	private final FallingRunTracker runs = new FallingRunTracker();
	// Made once the level, and so the scanned height, is known (see blocks()).
	private RunBlockCache blocks;

	FallingRunWork(ZoneScanner scanner) {
		this.scanner = scanner;
	}

	/** The runs found, with their per-chunk indexes and change records. */
	FallingRunTracker runs() {
		return runs;
	}

	/** Whether the runs are up to date. */
	boolean idle() {
		return !runs.hasDirtyLines();
	}

	/** Takes in the blocks of a scanned chunk, if a trench goes through it. */
	void putChunk(int chunkX, int chunkZ, LevelChunkSection[] sections, int minSectionY, int minY, int maxY) {
		List<ZoneLayout.TrenchStrip> strips = scanner.layout().trenchStrips();
		if (strips.stream().anyMatch(strip -> strip.rect().intersectsChunk(chunkX << 4, chunkZ << 4))) {
			RunBlockCache blocks = blocks(minY, maxY);
			blocks.storeChunk(chunkX, chunkZ, sections, minSectionY);
			// The runs are flushed once every chunk is stored (see ServerScanSession), so
			// lines with nothing that counts here need no recompute.
			scanner.markFallingRuns(runs, chunkX, chunkZ, minY, maxY, blocks, true);
		}
	}

	/** Takes in a changed block of a scanned chunk. */
	void onBlockChanged(int x, int y, int z, BlockState state, int minY, int maxY) {
		blocks(minY, maxY).update(x, y, z, state);
		scanner.markFallingRun(runs, x, y, z, minY, maxY);
	}

	/** Works out the lines that changed, until none is left or System.nanoTime() reaches the deadline. */
	void step(int minY, int maxY, long deadline) {
		runs.flush(blocks(minY, maxY), scanner.layout().region(), scanner.fallingRunLength(), deadline);
	}

	private RunBlockCache blocks(int minY, int maxY) {
		if (blocks == null) {
			blocks = new RunBlockCache(minY, maxY,
					scanner.layout().trenchStrips().stream().map(ZoneLayout.TrenchStrip::rect).toList());
		}
		return blocks;
	}
}
