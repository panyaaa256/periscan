package com.panyaaa256.periscan.server;

import com.panyaaa256.periscan.compat.ChunkPosCompat;
import com.panyaaa256.periscan.zone.ZoneLayout;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkQueueTest {
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	/** A region of chunks -3..4 by -2..5 with the trenches only: the inside holds no zone. */
	private static ZoneLayout trenchesOnly() {
		return ZoneLayout.of(new ChunkPos(-3, -2), new ChunkPos(4, 5),
				new ZoneLayout.Settings(new ZoneLayout.Trenches(12, 3, true, true, true), false));
	}

	private static List<Long> keys(List<ChunkPos> chunks) {
		List<Long> keys = new ArrayList<>();
		for (ChunkPos chunk : chunks) {
			keys.add(ChunkPosCompat.chunkKey(chunk));
		}
		return keys;
	}

	private static List<Long> drain(ChunkQueue queue) {
		List<Long> keys = new ArrayList<>();
		while (!queue.isEmpty()) {
			long first = queue.first();
			long taken = queue.dequeue();
			assertEquals(first, taken);
			keys.add(taken);
		}
		return keys;
	}

	@Test
	void theChunksOfTheLayoutComeInItsOrder() {
		ZoneLayout layout = trenchesOnly();
		List<Long> expected = keys(layout.chunks());
		assertTrue(expected.size() < 10 * 10, "the inside is left out");
		assertEquals(expected, drain(new ChunkQueue(layout)));

		LongArrayList visited = new LongArrayList();
		layout.forEachChunk(visited::add);
		assertEquals(expected, visited);
	}

	@Test
	void chunksPutBackComeBeforeOrAfterTheRest() {
		ZoneLayout layout = trenchesOnly();
		List<Long> chunks = keys(layout.chunks());
		ChunkQueue queue = new ChunkQueue(layout);
		long first = queue.dequeue();
		long second = queue.dequeue();
		queue.enqueue(first);
		queue.enqueueFirst(second);
		queue.enqueueFirst(ChunkPosCompat.chunkKey(100, 100));

		List<Long> expected = new ArrayList<>();
		expected.add(ChunkPosCompat.chunkKey(100, 100));
		expected.add(second);
		expected.addAll(chunks.subList(2, chunks.size()));
		expected.add(first);
		assertEquals(expected, drain(queue));
	}

	@Test
	void aLayoutWithoutZonesHasNoChunks() {
		ZoneLayout layout = ZoneLayout.of(new ChunkPos(0, 0), new ChunkPos(2, 2),
				new ZoneLayout.Settings(new ZoneLayout.Trenches(12, 3, false, false, false), false));
		ChunkQueue queue = new ChunkQueue(layout);
		assertTrue(queue.isEmpty());
		queue.enqueue(ChunkPosCompat.chunkKey(1, 1));
		assertEquals(List.of(ChunkPosCompat.chunkKey(1, 1)), drain(queue));
	}
}
