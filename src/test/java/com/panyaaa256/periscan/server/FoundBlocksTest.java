package com.panyaaa256.periscan.server;

import com.panyaaa256.periscan.compat.ChunkPosCompat;
import com.panyaaa256.periscan.zone.ZoneLayout;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Blocks found from Y -59 up, as a shared scan of the Overworld keeps them. */
class FoundBlocksTest {
	// In some versions loading ChunkPos touches the registries, so Minecraft must be booted first.
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	private static final int MIN_Y = -59;
	private static final ZoneLayout.Rect EVERYWHERE = new ZoneLayout.Rect(-1000, -1000, 1000, 1000);
	// Chunk (-2, 1): blocks -32..-17 by 16..31.
	private static final long CHUNK = ChunkPosCompat.chunkKey(-2, 1);

	private static long[] sorted(long... positions) {
		long[] copy = positions.clone();
		Arrays.sort(copy);
		return copy;
	}

	@Test
	void aChunkKeepsTheBlocksFoundInIt() {
		FoundBlocks found = new FoundBlocks(MIN_Y);
		long a = BlockPos.asLong(-32, -59, 16);
		long b = BlockPos.asLong(-17, 300, 31);
		long c = BlockPos.asLong(-20, 10, 20);
		found.putChunk(-2, 1, LongArrayList.of(b, a, c));

		assertTrue(found.contains(a));
		assertTrue(found.contains(b));
		assertTrue(found.contains(c));
		assertFalse(found.contains(BlockPos.asLong(-20, 11, 20)));
		assertFalse(found.contains(BlockPos.asLong(-20, -60, 20)), "below the lowest layer");
		assertFalse(found.contains(BlockPos.asLong(-4, 10, 20)), "another chunk");
		assertArrayEquals(sorted(a, b, c), sorted(found.cut(CHUNK, EVERYWHERE, MIN_Y, 320)));

		found.putChunk(-2, 1, new LongArrayList());
		assertFalse(found.contains(a));
		assertArrayEquals(new long[0], found.cut(CHUNK, EVERYWHERE, MIN_Y, 320));
	}

	@Test
	void aPlayerGetsTheBlocksOfTheirColumnsAndLayers() {
		FoundBlocks found = new FoundBlocks(MIN_Y);
		Random random = new Random(3);
		LongArrayList positions = new LongArrayList();
		for (int i = 0; i < 500; i++) {
			long pos = BlockPos.asLong(-32 + random.nextInt(16), MIN_Y + random.nextInt(380), 16 + random.nextInt(16));
			if (!positions.contains(pos)) {
				positions.add(pos);
			}
		}
		found.putChunk(-2, 1, positions);

		ZoneLayout.Rect area = new ZoneLayout.Rect(-25, 0, 100, 27);
		for (int[] layers : new int[][] {{-40, 128}, {MIN_Y, Integer.MAX_VALUE}, {-100, -59}, {200, 100}, {0, 0}}) {
			LongArrayList expected = new LongArrayList();
			for (long pos : positions) {
				int y = BlockPos.getY(pos);
				if (y >= layers[0] && y <= layers[1] && area.contains(BlockPos.getX(pos), BlockPos.getZ(pos))) {
					expected.add(pos);
				}
			}
			assertArrayEquals(sorted(expected.toLongArray()), sorted(found.cut(CHUNK, area, layers[0], layers[1])),
					layers[0] + ".." + layers[1]);
		}
		assertArrayEquals(new long[0], found.cut(CHUNK, new ZoneLayout.Rect(0, 0, -1, -1), MIN_Y, 320));
		assertArrayEquals(new long[0], found.cut(ChunkPosCompat.chunkKey(0, 0), EVERYWHERE, MIN_Y, 320));
	}

	@Test
	void changedBlocksComeAndGo() {
		FoundBlocks found = new FoundBlocks(MIN_Y);
		long a = BlockPos.asLong(-30, 5, 17);
		long b = BlockPos.asLong(-30, 6, 17);
		long c = BlockPos.asLong(-31, 5, 17);
		found.update(a, true);
		found.update(b, true);
		found.update(c, true);
		found.update(c, true);
		assertArrayEquals(sorted(a, b, c), sorted(found.cut(CHUNK, EVERYWHERE, MIN_Y, 320)));

		found.update(b, false);
		found.update(b, false);
		assertFalse(found.contains(b));
		assertTrue(found.contains(a));
		assertTrue(found.contains(c));
		found.update(a, false);
		found.update(c, false);
		assertArrayEquals(new long[0], found.cut(CHUNK, EVERYWHERE, MIN_Y, 320));
		found.update(b, true);
		assertArrayEquals(new long[] {b}, found.cut(CHUNK, EVERYWHERE, MIN_Y, 320));
	}
}
