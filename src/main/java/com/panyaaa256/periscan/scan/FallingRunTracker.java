package com.panyaaa256.periscan.scan;

import com.panyaaa256.periscan.zone.ZoneLayout;
import it.unimi.dsi.fastutil.ints.IntIterator;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2LongLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongPredicate;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Fallable;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;

import java.util.List;

/**
 * Falling-block runs in the trench body.
 *
 * <p>A run is a straight horizontal line of blocks along the trencher's
 * direction of travel (the strip's long axis). Falling blocks count toward the
 * run; air, liquids and blocks destroyed by a piston push are skipped (they
 * neither count nor break the run); only other blocks end it. Runs with at
 * least the threshold of falling blocks get all their falling blocks
 * highlighted. Runs can span chunks, so chunk scans and block changes only mark
 * the stretch of each line they touched, and {@link #flush} recomputes it.
 *
 * <p>A stretch is recomputed out to the blocks that end the runs through it
 * (breaking blocks, unknown chunks, the region's edge): the runs past them are
 * not affected. Lines wait for the flush in the order they were first marked,
 * so a line keeps its turn while a machine keeps marking others.
 */
public final class FallingRunTracker {

	/** How a block takes part in a run. */
	public enum RunBlock {
		COUNTS, SKIPS, BREAKS;

		public static RunBlock of(BlockState state) {
			if (state.getBlock() instanceof Fallable && state.getPistonPushReaction() != PushReaction.POPPED) {
				return COUNTS;
			}
			// Liquids have PushReaction.POPPED, so they are covered here too.
			if (state.isAir() || state.getPistonPushReaction() == PushReaction.POPPED) {
				return SKIPS;
			}
			return BREAKS;
		}
	}

	/** Read access to the world for the tracker. */
	@FunctionalInterface
	public interface BlockView {
		/** How the block at the position takes part in a run, or null if its chunk is not loaded. */
		RunBlock at(int x, int y, int z);

		/**
		 * Whether the chunk section holding the position may have a block that
		 * takes part as given: false only when it surely has none, so that a
		 * caller can pass over the whole section.
		 */
		default boolean mayHave(int x, int y, int z, RunBlock block) {
			return true;
		}
	}

	// Split by run direction so that a corner position qualifying in one
	// direction is not clobbered by a recompute of the other.
	private final ChunkIndexedPositions alongX = new ChunkIndexedPositions();
	private final ChunkIndexedPositions alongZ = new ChunkIndexedPositions();
	// Lines (direction + cross coordinate + y) whose runs need recomputing, in
	// the order they were first marked, each with the stretch along the line
	// that changed (see range).
	private final Long2LongLinkedOpenHashMap dirtyLines = new Long2LongLinkedOpenHashMap();
	// The highlights of each line, as their coordinate along it, so a recompute
	// finds those of its stretch without walking the line.
	private final Long2ObjectOpenHashMap<IntOpenHashSet> lineHighlights = new Long2ObjectOpenHashMap<>();

	/** Highlighted blocks (BlockPos longs) of runs along the X axis. Do not modify. */
	public LongOpenHashSet alongX() {
		return alongX.positions();
	}

	/** Highlighted blocks (BlockPos longs) of runs along the Z axis. Do not modify. */
	public LongOpenHashSet alongZ() {
		return alongZ.positions();
	}

	/** The X-axis run highlights with their per-chunk index and change record. Do not modify. */
	public ChunkIndexedPositions alongXIndex() {
		return alongX;
	}

	/** The Z-axis run highlights with their per-chunk index and change record. Do not modify. */
	public ChunkIndexedPositions alongZIndex() {
		return alongZ;
	}

	public void clear() {
		alongX.clear();
		alongZ.clear();
		dirtyLines.clear();
		lineHighlights.clear();
	}

	/**
	 * Drops the highlights inside a chunk that is about to be rescanned. Runs
	 * span chunks, so a run may have been cut by changes made while the chunk
	 * was unloaded: the lines of the dropped highlights are marked across the
	 * chunk, so the parts in neighboring chunks are re-evaluated on the next flush.
	 */
	public void clearChunk(int chunkX, int chunkZ) {
		clearChunk(true, chunkX, chunkZ);
		clearChunk(false, chunkX, chunkZ);
	}

	private void clearChunk(boolean runsAlongX, int chunkX, int chunkZ) {
		int from = (runsAlongX ? chunkX : chunkZ) << 4;
		highlights(runsAlongX).removeChunk(chunkX, chunkZ, key -> {
			unindex(runsAlongX, key);
			mark(lineOf(runsAlongX, key), from, from + 15);
		});
	}

	/**
	 * Replaces the run highlights of the chunk with runs worked out elsewhere
	 * (the server's). Their lines are not marked: they are not this tracker's
	 * to recompute.
	 */
	public void replaceChunk(boolean runsAlongX, int chunkX, int chunkZ, long[] positions) {
		highlights(runsAlongX).removeChunk(chunkX, chunkZ, key -> unindex(runsAlongX, key));
		for (long pos : positions) {
			highlight(runsAlongX, pos);
		}
	}

	/**
	 * Marks every line of the strips inside the chunk, between minY and maxY,
	 * that the chunk might affect.
	 *
	 * <p>With countsOnly, only the lines with a block that counts in the chunk
	 * are marked. That is enough when the lines are flushed once every chunk
	 * along them is in the view (as the server does): each run then has a
	 * counting block in a marked stretch, and the recompute of that stretch
	 * reaches out to the whole run. Without it, a stretch of skipped blocks is
	 * marked too, since it may join runs that earlier flushes worked out apart.
	 */
	public void markChunk(List<ZoneLayout.TrenchStrip> strips, int chunkX, int chunkZ, int minY, int maxY,
			BlockView view, boolean countsOnly) {
		int chunkMinX = chunkX << 4;
		int chunkMinZ = chunkZ << 4;
		for (ZoneLayout.TrenchStrip strip : strips) {
			ZoneLayout.Rect rect = strip.rect();
			int x0 = Math.max(rect.minX(), chunkMinX);
			int x1 = Math.min(rect.maxX(), chunkMinX + 15);
			int z0 = Math.max(rect.minZ(), chunkMinZ);
			int z1 = Math.min(rect.maxZ(), chunkMinZ + 15);
			if (x0 > x1 || z0 > z1) {
				continue;
			}
			boolean runsAlongX = strip.alongX();
			int cross0 = runsAlongX ? z0 : x0;
			int cross1 = runsAlongX ? z1 : x1;
			int along0 = runsAlongX ? x0 : z0;
			int along1 = runsAlongX ? x1 : z1;
			for (int sectionY = minY >> 4; sectionY <= maxY >> 4; sectionY++) {
				// The section's layers between minY and maxY.
				int fromY = Math.max(minY, sectionY << 4);
				int toY = Math.min(maxY, (sectionY << 4) + 15);
				if (countsOnly && !view.mayHave(x0, fromY, z0, RunBlock.COUNTS)) {
					continue;
				}
				for (int y = fromY; y <= toY; y++) {
					markLayer(runsAlongX, y, cross0, cross1, along0, along1, view, countsOnly);
				}
			}
		}
	}

	/** Marks the lines of one layer of a strip in a chunk, as {@link #markChunk} does. */
	private void markLayer(boolean runsAlongX, int y, int cross0, int cross1, int along0, int along1,
			BlockView view, boolean countsOnly) {
		for (int cross = cross0; cross <= cross1; cross++) {
			for (int along = along0; along <= along1; along++) {
				// Skipped blocks matter too: they can bridge runs across this chunk.
				RunBlock block = runsAlongX ? view.at(along, y, cross) : view.at(cross, y, along);
				if (countsOnly ? block == RunBlock.COUNTS : block != RunBlock.BREAKS) {
					mark(lineKey(runsAlongX, cross, y), along0, along1);
					break;
				}
			}
		}
	}

	/**
	 * Marks the lines through a changed block, if it lies in a strip and between
	 * minY and maxY. Whatever the block was or became (landed sand, a broken
	 * block, a new breaking block), its lines may have new or split runs.
	 */
	public void markPosition(List<ZoneLayout.TrenchStrip> strips, int x, int y, int z, int minY, int maxY) {
		if (y < minY || y > maxY) {
			return;
		}
		for (ZoneLayout.TrenchStrip strip : strips) {
			if (strip.rect().contains(x, z)) {
				int along = strip.alongX() ? x : z;
				mark(lineKey(strip.alongX(), strip.alongX() ? z : x, y), along, along);
			}
		}
	}

	/**
	 * Marks the lines of highlighted blocks that no longer count (a replaced
	 * block may split its run, so its stretch is recomputed on the next
	 * flush), in the chunks (ChunkIndexedPositions keys) the filter accepts.
	 * Highlights in unloaded chunks are kept as cached.
	 */
	public void markChangedHighlights(BlockView view, LongPredicate chunks) {
		markChangedHighlights(true, view, chunks);
		markChangedHighlights(false, view, chunks);
	}

	private void markChangedHighlights(boolean runsAlongX, BlockView view, LongPredicate chunks) {
		ChunkIndexedPositions highlights = highlights(runsAlongX);
		LongIterator chunkKeys = highlights.chunkKeys().iterator();
		while (chunkKeys.hasNext()) {
			long chunkKey = chunkKeys.nextLong();
			if (!chunks.test(chunkKey)) {
				continue;
			}
			LongIterator it = highlights.chunkPositions(chunkKey).iterator();
			while (it.hasNext()) {
				long key = it.nextLong();
				RunBlock block = view.at(BlockPos.getX(key), BlockPos.getY(key), BlockPos.getZ(key));
				if (block != null && block != RunBlock.COUNTS) {
					int along = along(runsAlongX, key);
					mark(lineOf(runsAlongX, key), along, along);
				}
			}
		}
	}

	/** Marks a stretch of a line (along coordinates, inclusive), joining it to what the line has marked. */
	private void mark(long line, int from, int to) {
		if (dirtyLines.containsKey(line)) {
			long marked = dirtyLines.get(line);
			from = Math.min(from, rangeFrom(marked));
			to = Math.max(to, rangeTo(marked));
		}
		// Putting a key the map has keeps its place in the order.
		dirtyLines.put(line, range(from, to));
	}

	/**
	 * Recomputes every dirty line across the whole region (trench strips span the
	 * full region length on their axis). Thresholds below 1 are treated as 1.
	 */
	public void flush(BlockView view, ZoneLayout.Rect region, int threshold) {
		flush(view, region, threshold, Long.MAX_VALUE);
	}

	/**
	 * Like {@link #flush(BlockView, ZoneLayout.Rect, int)}, but stops once
	 * System.nanoTime() reaches the deadline: the lines not recomputed yet stay
	 * dirty, and keep their turn, for a later flush. Returns whether every
	 * dirty line was recomputed.
	 */
	public boolean flush(BlockView view, ZoneLayout.Rect region, int threshold, long deadline) {
		int minRun = Math.max(1, threshold);
		while (!dirtyLines.isEmpty()) {
			if (deadline != Long.MAX_VALUE && System.nanoTime() >= deadline) {
				return false;
			}
			long line = dirtyLines.firstLongKey();
			long range = dirtyLines.removeFirstLong();
			recompute(view, region, minRun, line, rangeFrom(range), rangeTo(range));
		}
		return true;
	}

	/** Whether some lines wait for a flush. */
	public boolean hasDirtyLines() {
		return !dirtyLines.isEmpty();
	}

	/**
	 * Recomputes the runs through a stretch of a line. Loaded parts are brought
	 * up to date; highlights in unloaded chunks are left as cached, and an
	 * unloaded stretch ends the run.
	 */
	private void recompute(BlockView view, ZoneLayout.Rect region, int threshold, long line, int from, int to) {
		boolean runsAlongX = lineAlongX(line);
		int cross = lineCross(line);
		int y = lineY(line);
		int min = runsAlongX ? region.minX() : region.minZ();
		int max = runsAlongX ? region.maxX() : region.maxZ();
		from = Math.max(from, min);
		to = Math.min(to, max);
		if (from > to) {
			return;
		}
		// Out to the blocks that end the runs through the stretch.
		while (from > min && continuesRun(at(view, runsAlongX, cross, y, from - 1))) {
			from--;
		}
		while (to < max && continuesRun(at(view, runsAlongX, cross, y, to + 1))) {
			to++;
		}

		ChunkIndexedPositions target = highlights(runsAlongX);
		IntOpenHashSet highlighted = lineHighlights.get(line);
		if (highlighted != null) {
			IntIterator it = highlighted.iterator();
			while (it.hasNext()) {
				int along = it.nextInt();
				if (along >= from && along <= to && at(view, runsAlongX, cross, y, along) != null) {
					it.remove();
					target.remove(position(runsAlongX, cross, y, along));
				}
			}
			if (highlighted.isEmpty()) {
				lineHighlights.remove(line);
			}
		}

		LongArrayList run = new LongArrayList();
		for (int along = from; along <= to; along++) {
			RunBlock block = at(view, runsAlongX, cross, y, along);
			if (block == RunBlock.COUNTS) {
				run.add(position(runsAlongX, cross, y, along));
			} else if (block != RunBlock.SKIPS) {
				// Breaking, or unloaded.
				endRun(runsAlongX, run, threshold);
			}
		}
		endRun(runsAlongX, run, threshold);
	}

	private static boolean continuesRun(RunBlock block) {
		return block == RunBlock.COUNTS || block == RunBlock.SKIPS;
	}

	private void endRun(boolean runsAlongX, LongArrayList run, int threshold) {
		if (run.size() >= threshold) {
			for (int i = 0; i < run.size(); i++) {
				highlight(runsAlongX, run.getLong(i));
			}
		}
		run.clear();
	}

	private ChunkIndexedPositions highlights(boolean runsAlongX) {
		return runsAlongX ? alongX : alongZ;
	}

	private void highlight(boolean runsAlongX, long pos) {
		highlights(runsAlongX).add(pos);
		lineHighlights.computeIfAbsent(lineOf(runsAlongX, pos), line -> new IntOpenHashSet()).add(along(runsAlongX, pos));
	}

	/** Forgets a highlight in the line index; the caller removes it from the set. */
	private void unindex(boolean runsAlongX, long pos) {
		long line = lineOf(runsAlongX, pos);
		IntOpenHashSet highlighted = lineHighlights.get(line);
		if (highlighted != null && highlighted.remove(along(runsAlongX, pos)) && highlighted.isEmpty()) {
			lineHighlights.remove(line);
		}
	}

	private static RunBlock at(BlockView view, boolean runsAlongX, int cross, int y, int along) {
		return runsAlongX ? view.at(along, y, cross) : view.at(cross, y, along);
	}

	private static long position(boolean runsAlongX, int cross, int y, int along) {
		return runsAlongX ? BlockPos.asLong(along, y, cross) : BlockPos.asLong(cross, y, along);
	}

	private static long lineOf(boolean runsAlongX, long pos) {
		return lineKey(runsAlongX, runsAlongX ? BlockPos.getZ(pos) : BlockPos.getX(pos), BlockPos.getY(pos));
	}

	private static int along(boolean runsAlongX, long pos) {
		return runsAlongX ? BlockPos.getX(pos) : BlockPos.getZ(pos);
	}

	/** Whether the line is waiting for the next flush. For tests. */
	boolean isLineDirty(boolean runsAlongX, int cross, int y) {
		return dirtyLines.containsKey(lineKey(runsAlongX, cross, y));
	}

	// Stretches: from (high 32 bits) | to (low 32 bits), coordinates along the line.

	private static long range(int from, int to) {
		return ((long) from << 32) | (to & 0xFFFFFFFFL);
	}

	private static int rangeFrom(long range) {
		return (int) (range >> 32);
	}

	private static int rangeTo(long range) {
		return (int) range;
	}

	// Line keys: cross coordinate (high 32 bits) | y + 2048 (12 bits) | direction flag (1 bit).

	static long lineKey(boolean runsAlongX, int cross, int y) {
		return ((long) cross << 32) | ((long) (y + 2048) << 1) | (runsAlongX ? 1L : 0L);
	}

	static boolean lineAlongX(long key) {
		return (key & 1) != 0;
	}

	static int lineCross(long key) {
		return (int) (key >> 32);
	}

	static int lineY(long key) {
		return (int) ((key >>> 1) & 0xFFF) - 2048;
	}
}
