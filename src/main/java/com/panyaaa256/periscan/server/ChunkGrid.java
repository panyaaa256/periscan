package com.panyaaa256.periscan.server;

import com.panyaaa256.periscan.compat.ChunkPosCompat;
import com.panyaaa256.periscan.zone.ZoneLayout;
import net.minecraft.world.level.ChunkPos;

import java.util.function.LongConsumer;

/**
 * A few bits for each chunk of a rectangle of chunks: what a scan knows of
 * its chunks, a byte each, where sets of chunk keys took many times the room
 * (and rehashed as they grew) for a large region. Chunks outside the
 * rectangle read as 0 and cannot be set.
 */
final class ChunkGrid {
	private final int minX;
	private final int minZ;
	private final int sizeX;
	private final int sizeZ;
	private final byte[] bits;

	/** The chunks of the rectangle (block coordinates); none when it is not valid. */
	static ChunkGrid covering(ZoneLayout.Rect blocks) {
		return blocks.valid() ? new ChunkGrid(blocks.minX() >> 4, blocks.minZ() >> 4, blocks.maxX() >> 4, blocks.maxZ() >> 4)
				: new ChunkGrid(0, 0, -1, -1);
	}

	/** The chunks from the min to the max chunk coordinates, inclusive. */
	ChunkGrid(int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ) {
		this.minX = minChunkX;
		this.minZ = minChunkZ;
		this.sizeX = Math.max(0, maxChunkX - minChunkX + 1);
		this.sizeZ = Math.max(0, maxChunkZ - minChunkZ + 1);
		this.bits = new byte[Math.multiplyExact(sizeX, sizeZ)];
	}

	boolean contains(int chunkX, int chunkZ) {
		return chunkX >= minX && chunkX - minX < sizeX && chunkZ >= minZ && chunkZ - minZ < sizeZ;
	}

	/** The bits of the chunk at the chunk coordinates; 0 outside the grid. */
	int get(int chunkX, int chunkZ) {
		return contains(chunkX, chunkZ) ? bits[index(chunkX, chunkZ)] : 0;
	}

	/** The bits of the chunk (a ChunkPos long); 0 outside the grid. */
	int get(long chunkKey) {
		return get(ChunkPos.getX(chunkKey), ChunkPos.getZ(chunkKey));
	}

	/** Sets the bits of the chunk (a ChunkPos long), which must be in the grid. */
	void set(long chunkKey, int value) {
		int chunkX = ChunkPos.getX(chunkKey);
		int chunkZ = ChunkPos.getZ(chunkKey);
		if (!contains(chunkX, chunkZ)) {
			throw new IllegalArgumentException("chunk " + chunkX + ", " + chunkZ + " is outside the grid");
		}
		bits[index(chunkX, chunkZ)] = (byte) value;
	}

	/**
	 * Sets the flag (a bit, or bits) of the chunk (a ChunkPos long), which must
	 * be in the grid. Returns whether it was clear, so that a caller counting
	 * the chunks with the flag counts each once.
	 */
	boolean addFlag(long chunkKey, int flag) {
		int bits = get(chunkKey);
		if ((bits & flag) == flag) {
			return false;
		}
		set(chunkKey, bits | flag);
		return true;
	}

	/**
	 * Clears the flag of the chunk (a ChunkPos long). Returns whether it was
	 * set; never for a chunk outside the grid, which holds none.
	 */
	boolean removeFlag(long chunkKey, int flag) {
		int bits = get(chunkKey);
		if ((bits & flag) == 0) {
			return false;
		}
		set(chunkKey, bits & ~flag);
		return true;
	}

	/** Clears the flag of every chunk. */
	void removeFlagEverywhere(int flag) {
		for (int i = 0; i < bits.length; i++) {
			bits[i] &= (byte) ~flag;
		}
	}

	/** Calls the action with the key (a ChunkPos long) of each chunk whose bits are the value. */
	void forEach(int value, LongConsumer action) {
		for (int i = 0; i < bits.length; i++) {
			if (bits[i] == (byte) value) {
				action.accept(ChunkPosCompat.chunkKey(minX + i / sizeZ, minZ + i % sizeZ));
			}
		}
	}

	private int index(int chunkX, int chunkZ) {
		return (chunkX - minX) * sizeZ + chunkZ - minZ;
	}
}
