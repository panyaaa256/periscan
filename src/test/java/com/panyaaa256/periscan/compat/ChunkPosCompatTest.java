package com.panyaaa256.periscan.compat;

import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ChunkPosCompatTest {
	@Test
	void keysOfCoordinatesAreThoseOfTheirChunkPos() {
		int[] coordinates = {0, 1, -1, 15, -16, 1875000, -1875000, Integer.MAX_VALUE, Integer.MIN_VALUE};
		for (int x : coordinates) {
			for (int z : coordinates) {
				long key = ChunkPosCompat.chunkKey(x, z);
				assertEquals(ChunkPosCompat.chunkKey(new ChunkPos(x, z)), key, x + ", " + z);
				assertEquals(x, ChunkPos.getX(key));
				assertEquals(z, ChunkPos.getZ(key));
			}
		}
	}
}
