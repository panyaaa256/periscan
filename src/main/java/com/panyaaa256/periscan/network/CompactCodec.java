package com.panyaaa256.periscan.network;

import com.panyaaa256.periscan.compat.ChunkPosCompat;
import io.netty.handler.codec.DecoderException;
import it.unimi.dsi.fastutil.longs.LongArrays;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.ChunkPos;

import java.util.Arrays;

/**
 * The compact forms the payloads write chunk lists and block positions in.
 *
 * <p>A list of chunks is written as a set: sorted by X, then Z, as runs of
 * chunks one after the other along Z. A scan takes a region's chunks in that
 * order, so a column of the region is a run of a few bytes, where each chunk
 * took 8.
 *
 * <p>The blocks of one chunk are written inside it: each as (y << 8) |
 * (localZ << 4) | localX, sorted, the first in full and each next one as the
 * step from the one before. Blocks a few apart take a byte each, and far
 * apart three at most, where each took 8.
 *
 * <p>Numbers that may be below zero are written zigzag-encoded (see
 * {@link #writeSigned}).
 */
final class CompactCodec {
	// The most chunks a list may hold: the largest region (512 x 512 chunks) and its
	// outer lines, with room to spare. A larger one is not a list this mod wrote.
	static final int MAX_CHUNKS = 1 << 20;

	private CompactCodec() {
	}

	/** Writes the chunks (ChunkPos longs) as a set: duplicates are written once, and the order is not kept. */
	static void writeChunks(FriendlyByteBuf buf, long[] chunkKeys) {
		// Ordered by X, then Z (as a signed int): Z is flipped to compare unsigned.
		long[] sorted = new long[chunkKeys.length];
		for (int i = 0; i < sorted.length; i++) {
			long key = chunkKeys[i];
			sorted[i] = ((long) ChunkPos.getX(key) << 32) | ((ChunkPos.getZ(key) ^ Integer.MIN_VALUE) & 0xFFFFFFFFL);
		}
		LongArrays.unstableSort(sorted);
		int runs = 0;
		int[] runX = new int[sorted.length];
		int[] runZ = new int[sorted.length];
		int[] runLength = new int[sorted.length];
		for (int i = 0; i < sorted.length; i++) {
			int x = (int) (sorted[i] >> 32);
			int z = (int) sorted[i] ^ Integer.MIN_VALUE;
			if (runs > 0 && x == runX[runs - 1]) {
				int end = runZ[runs - 1] + runLength[runs - 1];
				if (z == end - 1) {
					continue; // a duplicate
				}
				if (z == end) {
					runLength[runs - 1]++;
					continue;
				}
			}
			runX[runs] = x;
			runZ[runs] = z;
			runLength[runs] = 1;
			runs++;
		}
		buf.writeVarInt(runs);
		// Each run from where the one before ended; the arithmetic wraps the same way when read.
		int lastX = 0;
		int nextZ = 0;
		for (int i = 0; i < runs; i++) {
			writeSigned(buf, runX[i] - lastX);
			writeSigned(buf, runZ[i] - nextZ);
			buf.writeVarInt(runLength[i] - 1);
			lastX = runX[i];
			nextZ = runZ[i] + runLength[i];
		}
	}

	/** Reads chunks written by {@link #writeChunks}, as ChunkPos longs, sorted by X, then Z. */
	static long[] readChunks(FriendlyByteBuf buf) {
		int runs = buf.readVarInt();
		// Each run takes 3 bytes at least.
		if (runs < 0 || runs > buf.readableBytes() / 3) {
			throw new DecoderException("chunk list of " + runs + " runs in " + buf.readableBytes() + " bytes");
		}
		long[] chunks = new long[Math.min(runs, MAX_CHUNKS)];
		int count = 0;
		int lastX = 0;
		int nextZ = 0;
		for (int i = 0; i < runs; i++) {
			int x = lastX + readSigned(buf);
			int z = nextZ + readSigned(buf);
			int length = buf.readVarInt() + 1;
			if (length <= 0 || length > MAX_CHUNKS - count) {
				throw new DecoderException("chunk list of more than " + MAX_CHUNKS + " chunks");
			}
			if (count + length > chunks.length) {
				chunks = Arrays.copyOf(chunks, Math.min(MAX_CHUNKS, Math.max(count + length, 2 * chunks.length)));
			}
			for (int j = 0; j < length; j++) {
				chunks[count++] = ChunkPosCompat.chunkKey(x, z + j);
			}
			lastX = x;
			nextZ = z + length;
		}
		return count == chunks.length ? chunks : Arrays.copyOf(chunks, count);
	}

	/**
	 * Writes blocks (BlockPos longs) of the chunk, which must all be in it. The
	 * order is not kept: they are read back sorted by Y, then Z, then X.
	 */
	static void writePositions(FriendlyByteBuf buf, int chunkX, int chunkZ, long[] positions) {
		int[] packed = new int[positions.length];
		for (int i = 0; i < packed.length; i++) {
			long pos = positions[i];
			int x = BlockPos.getX(pos);
			int z = BlockPos.getZ(pos);
			if (x >> 4 != chunkX || z >> 4 != chunkZ) {
				throw new IllegalArgumentException(BlockPos.of(pos).toShortString() + " is not in chunk " + chunkX + ", " + chunkZ);
			}
			packed[i] = BlockPos.getY(pos) << 8 | (z & 15) << 4 | (x & 15);
		}
		Arrays.sort(packed);
		buf.writeVarInt(packed.length);
		for (int i = 0; i < packed.length; i++) {
			if (i == 0) {
				writeSigned(buf, packed[0]);
			} else {
				buf.writeVarInt(packed[i] - packed[i - 1]);
			}
		}
	}

	/** Reads blocks written by {@link #writePositions} for the same chunk, as BlockPos longs. */
	static long[] readPositions(FriendlyByteBuf buf, int chunkX, int chunkZ) {
		int count = buf.readVarInt();
		// Each block takes a byte at least.
		if (count < 0 || count > buf.readableBytes()) {
			throw new DecoderException(count + " blocks in " + buf.readableBytes() + " bytes");
		}
		long[] positions = new long[count];
		int originX = chunkX << 4;
		int originZ = chunkZ << 4;
		int packed = 0;
		for (int i = 0; i < count; i++) {
			packed = i == 0 ? readSigned(buf) : packed + buf.readVarInt();
			positions[i] = BlockPos.asLong(originX | (packed & 15), packed >> 8, originZ | (packed >> 4 & 15));
		}
		return positions;
	}

	/** Writes the number zigzag-encoded, so that small ones below zero take a byte too. */
	static void writeSigned(FriendlyByteBuf buf, int value) {
		buf.writeVarInt(value << 1 ^ value >> 31);
	}

	static int readSigned(FriendlyByteBuf buf) {
		int zigzag = buf.readVarInt();
		return zigzag >>> 1 ^ -(zigzag & 1);
	}
}
