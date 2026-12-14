package com.panyaaa256.periscan.network;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ScanRefusedPayloadTest {
	@Test
	void everyValueSurvivesTheRoundTrip() {
		ScanRefusedPayload payload = new ScanRefusedPayload(7,
				TranslatableMessage.of("periscan.msg.obsidian_risk.tnt_y_out_of_range", 138, 143, 74, 79));

		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		ScanRefusedPayload.CODEC.encode(buf, payload);
		ScanRefusedPayload decoded = ScanRefusedPayload.CODEC.decode(buf);

		assertEquals(0, buf.readableBytes(), "bytes left after decoding");
		assertEquals(payload, decoded);
	}
}
