package com.panyaaa256.periscan.network;

import com.panyaaa256.periscan.compat.ChunkPosCompat;
import com.panyaaa256.periscan.network.ChunkResultsPayload.ChunkHighlights;
import com.panyaaa256.periscan.zone.Zone;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkResultsPayloadTest {
	// In some versions loading ChunkPos touches the registries, so Minecraft must be booted first.
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	private static ChunkResultsPayload roundTrip(ChunkResultsPayload payload, int[] size) {
		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		ChunkResultsPayload.CODEC.encode(buf, payload);
		size[0] = buf.readableBytes();
		ChunkResultsPayload decoded = ChunkResultsPayload.CODEC.decode(buf);
		assertEquals(0, buf.readableBytes(), "bytes left after decoding");
		return decoded;
	}

	@Test
	void everyValueSurvivesTheRoundTrip() {
		long[][] positions = new long[Zone.VALUES.length][];
		for (int i = 0; i < positions.length; i++) {
			// A different count per zone, so zones swapped on the way would not decode equal.
			// In the order they are read back: by Y, then Z, then X.
			positions[i] = new long[i];
			for (int j = 0; j < i; j++) {
				positions[i][j] = BlockPos.asLong(-48 + j, -59 + i, 32);
			}
		}
		long[][] none = new long[Zone.VALUES.length][0];
		List<ChunkHighlights> chunks = List.of(new ChunkHighlights(-3, 2, positions), new ChunkHighlights(0, 0, none));
		long[] empty = {ChunkPosCompat.chunkKey(-3, 3), ChunkPosCompat.chunkKey(-3, 4), ChunkPosCompat.chunkKey(7, -1)};

		ChunkResultsPayload decoded = roundTrip(new ChunkResultsPayload(42, empty, chunks), new int[1]);

		assertEquals(42, decoded.scanId());
		assertArrayEquals(empty, decoded.emptyChunks());
		assertEquals(2, decoded.chunks().size());
		assertEquals(-3, decoded.chunks().get(0).chunkX());
		assertEquals(2, decoded.chunks().get(0).chunkZ());
		assertArrayEquals(positions, decoded.chunks().get(0).positions());
		assertArrayEquals(none, decoded.chunks().get(1).positions());
	}

	@Test
	void chunksWithoutHighlightsTakeAFewBitsEach() {
		// A column of 512 chunks: 37 bytes each when each had a payload of its own.
		long[] empty = new long[512];
		for (int z = 0; z < empty.length; z++) {
			empty[z] = ChunkPosCompat.chunkKey(100, z - 256);
		}
		int[] size = new int[1];
		ChunkResultsPayload decoded = roundTrip(new ChunkResultsPayload(1, empty, List.of()), size);
		assertTrue(size[0] <= 10, size[0] + " bytes");
		assertArrayEquals(empty, decoded.emptyChunks());
	}

	@Test
	void needsOneArrayPerZone() {
		assertThrows(IllegalArgumentException.class, () -> new ChunkHighlights(0, 0, new long[1][]));
	}
}
