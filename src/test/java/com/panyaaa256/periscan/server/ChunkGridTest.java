package com.panyaaa256.periscan.server;

import com.panyaaa256.periscan.compat.ChunkPosCompat;
import com.panyaaa256.periscan.zone.ZoneLayout;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkGridTest {
	// In some versions loading ChunkPos touches the registries, so Minecraft must be booted first.
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@Test
	void coversTheChunksOfTheBlocks() {
		// Blocks -1..47 by -17..16: chunks -1..2 by -2..1.
		ChunkGrid grid = ChunkGrid.covering(new ZoneLayout.Rect(-1, -17, 47, 16));
		assertTrue(grid.contains(-1, -2));
		assertTrue(grid.contains(2, 1));
		assertFalse(grid.contains(3, 0));
		assertFalse(grid.contains(0, -3));
		assertFalse(grid.contains(-2, 0));
		assertFalse(ChunkGrid.covering(new ZoneLayout.Rect(0, 0, -1, -1)).contains(0, 0));
	}

	@Test
	void eachChunkKeepsItsOwnBits() {
		ChunkGrid grid = new ChunkGrid(-2, -3, 1, 0);
		grid.set(ChunkPosCompat.chunkKey(-2, -3), 1);
		grid.set(ChunkPosCompat.chunkKey(1, 0), 7);
		grid.set(ChunkPosCompat.chunkKey(-1, 0), 1);
		assertEquals(1, grid.get(-2, -3));
		assertEquals(7, grid.get(ChunkPosCompat.chunkKey(1, 0)));
		assertEquals(0, grid.get(-2, 0));
		assertEquals(0, grid.get(5, 5), "outside");

		LongArrayList ones = new LongArrayList();
		grid.forEach(1, ones::add);
		assertEquals(LongArrayList.of(ChunkPosCompat.chunkKey(-2, -3), ChunkPosCompat.chunkKey(-1, 0)), ones);
		LongArrayList zeros = new LongArrayList();
		grid.forEach(0, zeros::add);
		assertEquals(4 * 4 - 3, zeros.size());

		assertThrows(IllegalArgumentException.class, () -> grid.set(ChunkPosCompat.chunkKey(2, 0), 1));
	}

	@Test
	void aFlagIsAddedAndRemovedOnceAndKeepsTheOthers() {
		ChunkGrid grid = new ChunkGrid(0, 0, 1, 1);
		long key = ChunkPosCompat.chunkKey(1, 0);
		assertTrue(grid.addFlag(key, 2));
		assertFalse(grid.addFlag(key, 2), "already set");
		assertTrue(grid.addFlag(key, 4));
		assertEquals(6, grid.get(key));

		assertTrue(grid.removeFlag(key, 2));
		assertFalse(grid.removeFlag(key, 2), "already clear");
		assertEquals(4, grid.get(key));
		assertEquals(0, grid.get(0, 0), "the other chunks keep theirs");

		assertFalse(grid.removeFlag(ChunkPosCompat.chunkKey(5, 5), 4), "outside, no flag is set");
		assertThrows(IllegalArgumentException.class, () -> grid.addFlag(ChunkPosCompat.chunkKey(5, 5), 4));
	}

	@Test
	void aFlagIsRemovedEverywhereAndTheOthersStay() {
		ChunkGrid grid = new ChunkGrid(-1, -1, 1, 1);
		grid.set(ChunkPosCompat.chunkKey(-1, -1), 3);
		grid.set(ChunkPosCompat.chunkKey(0, 1), 2);
		grid.set(ChunkPosCompat.chunkKey(1, 0), 5);

		grid.removeFlagEverywhere(2);

		assertEquals(1, grid.get(-1, -1));
		assertEquals(0, grid.get(0, 1));
		assertEquals(5, grid.get(1, 0));
	}
}
