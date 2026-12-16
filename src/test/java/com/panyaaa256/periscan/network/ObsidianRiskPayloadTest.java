package com.panyaaa256.periscan.network;

import com.panyaaa256.periscan.network.ObsidianRiskPayload.ChunkLava;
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

class ObsidianRiskPayloadTest {
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@Test
	void everyValueSurvivesTheRoundTrip() {
		// In the order they are read back: by Y, then Z, then X.
		List<ChunkLava> chunks = List.of(
				new ChunkLava(-2, 3, new long[] {BlockPos.asLong(-30, -40, 50), BlockPos.asLong(-31, -39, 48)}),
				// Emptied chunk: the client drops what it had there.
				new ChunkLava(5, -6, new long[0]));
		ObsidianRiskPayload payload = new ObsidianRiskPayload(7, chunks);

		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		ObsidianRiskPayload.CODEC.encode(buf, payload);
		ObsidianRiskPayload decoded = ObsidianRiskPayload.CODEC.decode(buf);

		assertEquals(0, buf.readableBytes(), "bytes left after decoding");
		assertEquals(7, decoded.scanId());
		assertEquals(chunks.size(), decoded.chunks().size());
		for (int i = 0; i < chunks.size(); i++) {
			assertEquals(chunks.get(i).chunkX(), decoded.chunks().get(i).chunkX());
			assertEquals(chunks.get(i).chunkZ(), decoded.chunks().get(i).chunkZ());
			assertArrayEquals(chunks.get(i).positions(), decoded.chunks().get(i).positions());
		}
	}
}
