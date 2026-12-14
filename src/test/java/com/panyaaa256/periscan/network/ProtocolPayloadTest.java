package com.panyaaa256.periscan.network;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProtocolPayloadTest {
	@Test
	void theVersionSurvivesTheRoundTrip() {
		ProtocolPayload payload = new ProtocolPayload(ProtocolPayload.VERSION);

		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		ProtocolPayload.CODEC.encode(buf, payload);
		ProtocolPayload decoded = ProtocolPayload.CODEC.decode(buf);

		assertEquals(0, buf.readableBytes(), "bytes left after decoding");
		assertEquals(payload, decoded);
	}
}
