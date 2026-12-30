package com.panyaaa256.periscan.scan;

import com.panyaaa256.periscan.compat.ChunkPosCompat;
import com.panyaaa256.periscan.zone.Zone;
import com.panyaaa256.periscan.zone.ZoneMatcher;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongPredicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.ArrayList;
import java.util.List;

/**
 * A scan this client does itself, as the server has no PeriScan it can use:
 * chunks are scanned as they load, and the blocks that change in them are
 * checked again at the end of the tick.
 */
final class LocalScan extends ClientScan {
	// Ticks the safety-net revalidation of the highlights takes to go through all chunks (see tick).
	private static final int VALIDATE_INTERVAL_TICKS = 20;

	// Positions (BlockPos longs) in the scanned zones whose block changed since the last tick.
	private final LongOpenHashSet changedBlocks = new LongOpenHashSet();
	private final ZoneScanner.Sink addHighlight = (zone, pos) -> results.zone(zone).add(pos);
	private int tickCounter;

	LocalScan(ScanRegion region, ZoneScanner scanner, ScanResults results) {
		super(region, scanner, results);
	}

	/** Scans whatever is already loaded; the rest is picked up by onChunkLoad. */
	@Override
	void start() {
		ClientLevel level = Minecraft.getInstance().level;
		if (level == null || level.dimension() != region.dimension()) {
			return;
		}
		LongIterator it = results.pendingChunks().iterator();
		List<LevelChunk> loaded = new ArrayList<>();
		while (it.hasNext()) {
			long key = it.nextLong();
			LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key));
			if (chunk != null) {
				loaded.add(chunk);
				it.remove();
			}
		}
		for (LevelChunk chunk : loaded) {
			scanChunk(level, chunk);
		}
		// The falling lines marked by the scan are flushed at the end of the next tick.
	}

	@Override
	void onChunkLoad(ClientLevel level, LevelChunk chunk) {
		ChunkPos pos = chunk.getPos();
		if (!scanner().layout().intersectsChunk(pos)) {
			return;
		}
		results.pendingChunks().remove(ChunkPosCompat.chunkKey(pos));
		// Remove stale highlights from this chunk before rescanning it (covers
		// changes that happened while the chunk was unloaded).
		results.removeChunk(ChunkPosCompat.chunkX(pos), ChunkPosCompat.chunkZ(pos));
		// Only marks falling lines dirty: many chunks can load in one tick, and the
		// lines span the whole region, so they are recomputed once in tick.
		scanChunk(level, chunk);
	}

	/**
	 * Only remembers the position: a burst of changes (an explosion, a section
	 * update) is applied once at the end of the tick, from the block states as
	 * they are then.
	 */
	@Override
	void onBlockChanged(BlockPos pos) {
		if (scanner().layout().containsColumn(pos.getX(), pos.getZ())) {
			changedBlocks.add(pos.asLong());
		}
	}

	@Override
	void tick(ClientLevel level) {
		tickCounter++;
		applyBlockChanges(level);

		// Safety net for the removal side: drop highlights whose block no longer
		// matches, in case a change bypassed onBlockChanged or the world's tags
		// changed. Block changes normally update the highlights right away. Each
		// tick checks its share of the chunks, so many highlights cause no stutter.
		validateHighlights(level, Math.floorMod(tickCounter, VALIDATE_INTERVAL_TICKS));

		// Everything above (and chunk loads since the last tick) only marked falling
		// lines dirty; recompute them once. Dirty lines wait here while the player is
		// in another dimension; they are evaluated against whatever is loaded then.
		results.fallingRuns().flush(blockView(level), scanner().layout().region(), scanner().fallingRunLength());
	}

	/** Only chunks this client loads get scanned. */
	@Override
	String pendingMessageKey() {
		return "periscan.msg.pending_chunks";
	}

	/** Brings the highlights of the blocks changed this tick up to date. */
	private void applyBlockChanges(ClientLevel level) {
		if (changedBlocks.isEmpty()) {
			return;
		}
		int minY = scanner().minY(level);
		int maxY = scanner().maxY(level);
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		LongIterator it = changedBlocks.iterator();
		while (it.hasNext()) {
			long key = it.nextLong();
			int x = BlockPos.getX(key);
			int y = BlockPos.getY(key);
			int z = BlockPos.getZ(key);
			// A chunk that is not scanned yet gets all its blocks when it is.
			if (results.pendingChunks().contains(ChunkPosCompat.chunkKey(new ChunkPos(x >> 4, z >> 4)))
					|| !level.getChunkSource().hasChunk(x >> 4, z >> 4)) {
				continue;
			}
			if (y >= minY && y <= maxY) {
				updateHighlights(level, pos.set(x, y, z));
			}
			scanner().markFallingRun(results.fallingRuns(), x, y, z, minY, maxY);
		}
		changedBlocks.clear();
	}

	/** Re-evaluates a single block for every zone, like scanChunk does for a whole chunk. */
	private void updateHighlights(ClientLevel level, BlockPos pos) {
		results.removeBlock(pos.asLong());
		scanner().scanBlock(pos.getX(), pos.getY(), pos.getZ(), level.getBlockState(pos), addHighlight);
	}

	private void scanChunk(ClientLevel level, LevelChunk chunk) {
		ChunkPos cp = chunk.getPos();
		int chunkX = ChunkPosCompat.chunkX(cp);
		int chunkZ = ChunkPosCompat.chunkZ(cp);
		int minY = scanner().minY(level);
		int maxY = scanner().maxY(level);
		if (!scanner().scanChunk(chunkX, chunkZ, chunk.getSections(), chunk.getMinSectionY(), minY, maxY, addHighlight)) {
			return;
		}
		scanner().markFallingRuns(results.fallingRuns(), chunkX, chunkZ, minY, maxY, blockView(level), false);
	}

	/**
	 * Classifies blocks for the falling-run tracker straight from chunk sections.
	 * Caches the last chunk, as the tracker walks lines block by block.
	 */
	private static FallingRunTracker.BlockView blockView(ClientLevel level) {
		return new FallingRunTracker.BlockView() {
			private int chunkX = Integer.MIN_VALUE;
			private int chunkZ = Integer.MIN_VALUE;
			private LevelChunk chunk;

			@Override
			public FallingRunTracker.RunBlock at(int x, int y, int z) {
				if (x >> 4 != chunkX || z >> 4 != chunkZ) {
					chunkX = x >> 4;
					chunkZ = z >> 4;
					chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
				}
				if (chunk == null) {
					return null;
				}
				LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
				return section.hasOnlyAir() ? FallingRunTracker.RunBlock.SKIPS
						: FallingRunTracker.RunBlock.of(section.getBlockState(x & 15, y & 15, z & 15));
			}
		};
	}

	/** Checks the highlights of the chunks whose turn it is, given the tick within the interval. */
	private void validateHighlights(ClientLevel level, int turn) {
		// Neighbouring chunks get different turns, whichever way the region stretches.
		LongPredicate chunks = key -> Math.floorMod(
				ChunkIndexedPositions.chunkX(key) * 7 + ChunkIndexedPositions.chunkZ(key), VALIDATE_INTERVAL_TICKS) == turn;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (Zone zone : Zone.VALUES) {
			ZoneMatcher matcher = scanner().matcher(zone);
			ChunkIndexedPositions set = results.zone(zone);
			// A copy, as a chunk left without highlights goes from the keys.
			for (long chunkKey : set.chunkKeys().toLongArray()) {
				if (!chunks.test(chunkKey)) {
					continue;
				}
				LevelChunk chunk = level.getChunkSource().getChunkNow(
						ChunkIndexedPositions.chunkX(chunkKey), ChunkIndexedPositions.chunkZ(chunkKey));
				if (chunk == null) {
					continue; // keep cached highlights for unloaded chunks
				}
				set.removeIf(chunkKey, key -> {
					pos.set(BlockPos.getX(key), BlockPos.getY(key), BlockPos.getZ(key));
					return !matcher.matches(chunk.getBlockState(pos), pos.getX(), pos.getZ());
				});
			}
		}
		// Re-checks highlighted falling blocks and marks the lines of replaced ones dirty.
		results.fallingRuns().markChangedHighlights(blockView(level), chunks);
	}
}
