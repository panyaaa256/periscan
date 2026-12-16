package com.panyaaa256.periscan.network;

import com.panyaaa256.periscan.compat.ChunkPosCompat;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScanFinishedPayloadTest {
	// In some versions loading ChunkPos touches the registries, so Minecraft must be booted first.
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@Test
	void everyValueSurvivesTheRoundTrip() {
		// Different lengths, so lists swapped on the way would not decode equal.
		// Chunk lists are read back sorted by X, then Z.
		long[] ungenerated = {ChunkPosCompat.chunkKey(-5, 9), ChunkPosCompat.chunkKey(0, -1), ChunkPosCompat.chunkKey(0, 0),
				ChunkPosCompat.chunkKey(Integer.MAX_VALUE, Integer.MIN_VALUE)};
		long[] unreadable = {ChunkPosCompat.chunkKey(3, 3)};
		ScanFinishedPayload payload = new ScanFinishedPayload(9, ungenerated, unreadable, true);

		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		ScanFinishedPayload.CODEC.encode(buf, payload);
		ScanFinishedPayload decoded = ScanFinishedPayload.CODEC.decode(buf);

		assertEquals(0, buf.readableBytes(), "bytes left after decoding");
		assertEquals(9, decoded.scanId());
		assertArrayEquals(ungenerated, decoded.ungenerated());
		assertArrayEquals(unreadable, decoded.unreadable());
		assertTrue(decoded.obsidianRisk());
	}
}
