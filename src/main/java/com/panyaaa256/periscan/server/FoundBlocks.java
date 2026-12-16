package com.panyaaa256.periscan.server;

import com.panyaaa256.periscan.compat.ChunkPosCompat;
import com.panyaaa256.periscan.zone.ZoneLayout;
import it.unimi.dsi.fastutil.ints.IntArrays;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

import java.util.Arrays;

/**
 * The blocks a scan found, from minY up, by chunk: each chunk's as a sorted
 * int array of positions packed as (y - minY) << 8 | localZ << 4 | localX
 * (the order of SectionPalette#index), 4 bytes a block where a set of
 * BlockPos longs took 16 to 32. Sorted by layer first, so the layers a player
 * sees are found by binary search.
 */
final class FoundBlocks {
	private static final long[] NONE = new long[0];

	private final int minY;
	// Chunk key (a ChunkPos long) to its packed positions; no entry for a chunk without any.
	private final Long2ObjectOpenHashMap<int[]> chunks = new Long2ObjectOpenHashMap<>();

	/** Positions below minY cannot be kept. */
	FoundBlocks(int minY) {
		this.minY = minY;
	}

	/** Replaces the blocks found in the chunk with the positions (BlockPos longs, all in it, from minY up). */
	void putChunk(int chunkX, int chunkZ, LongArrayList positions) {
		long key = ChunkPosCompat.chunkKey(chunkX, chunkZ);
		if (positions.isEmpty()) {
			chunks.remove(key);
			return;
		}
		int[] packed = new int[positions.size()];
		for (int i = 0; i < packed.length; i++) {
			long pos = positions.getLong(i);
			packed[i] = pack(BlockPos.getX(pos), BlockPos.getY(pos), BlockPos.getZ(pos));
		}
		IntArrays.unstableSort(packed);
		chunks.put(key, packed);
	}

	/** Notes whether the block (a BlockPos long, from minY up) is found now. */
	void update(long pos, boolean found) {
		long key = chunkKeyOf(pos);
		int packed = pack(BlockPos.getX(pos), BlockPos.getY(pos), BlockPos.getZ(pos));
		int[] inChunk = chunks.get(key);
		int at = inChunk == null ? -1 : Arrays.binarySearch(inChunk, packed);
		if (found && at < 0) {
			if (inChunk == null) {
				chunks.put(key, new int[] {packed});
				return;
			}
			int insert = -at - 1;
			int[] grown = new int[inChunk.length + 1];
			System.arraycopy(inChunk, 0, grown, 0, insert);
			grown[insert] = packed;
			System.arraycopy(inChunk, insert, grown, insert + 1, inChunk.length - insert);
			chunks.put(key, grown);
		} else if (!found && at >= 0) {
			if (inChunk.length == 1) {
				chunks.remove(key);
				return;
			}
			int[] shrunk = new int[inChunk.length - 1];
			System.arraycopy(inChunk, 0, shrunk, 0, at);
			System.arraycopy(inChunk, at + 1, shrunk, at, shrunk.length - at);
			chunks.put(key, shrunk);
		}
	}

	/** Whether the block (a BlockPos long) is found. */
	boolean contains(long pos) {
		int y = BlockPos.getY(pos);
		int[] inChunk = chunks.get(chunkKeyOf(pos));
		return inChunk != null && y >= minY && Arrays.binarySearch(inChunk, pack(BlockPos.getX(pos), y, BlockPos.getZ(pos))) >= 0;
	}

	/**
	 * The blocks found in the chunk (a ChunkPos long), in the columns of the
	 * area and the layers from minY to maxY (inclusive), as BlockPos longs.
	 */
	long[] cut(long chunkKey, ZoneLayout.Rect area, int minY, int maxY) {
		int[] inChunk = chunks.get(chunkKey);
		// Layers counted from this.minY; maxY may be Integer.MAX_VALUE.
		long from = Math.max((long) minY - this.minY, 0);
		long to = (long) maxY - this.minY;
		if (inChunk == null || !area.valid() || from > to) {
			return NONE;
		}
		int start = lowerBound(inChunk, (int) Math.min(from << 8, Integer.MAX_VALUE));
		int end = lowerBound(inChunk, (int) Math.min((to + 1) << 8, Integer.MAX_VALUE));
		int originX = ChunkPos.getX(chunkKey) << 4;
		int originZ = ChunkPos.getZ(chunkKey) << 4;
		LongArrayList kept = new LongArrayList(end - start);
		for (int i = start; i < end; i++) {
			int packed = inChunk[i];
			int x = originX | (packed & 15);
			int z = originZ | (packed >> 4 & 15);
			if (area.contains(x, z)) {
				kept.add(BlockPos.asLong(x, (packed >>> 8) + this.minY, z));
			}
		}
		return kept.isEmpty() ? NONE : kept.toLongArray();
	}

	private int pack(int x, int y, int z) {
		return (y - minY) << 8 | (z & 15) << 4 | (x & 15);
	}

	/** The index of the first value not below the given one. */
	private static int lowerBound(int[] sorted, int value) {
		int at = Arrays.binarySearch(sorted, value);
		return at >= 0 ? at : -at - 1;
	}

	private static long chunkKeyOf(long pos) {
		return ChunkPosCompat.chunkKey(BlockPos.getX(pos) >> 4, BlockPos.getZ(pos) >> 4);
	}
}
