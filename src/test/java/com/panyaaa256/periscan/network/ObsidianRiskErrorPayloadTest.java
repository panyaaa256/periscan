package com.panyaaa256.periscan.network;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ObsidianRiskErrorPayloadTest {
	@Test
	void everyValueSurvivesTheRoundTrip() {
		ObsidianRiskErrorPayload payload = new ObsidianRiskErrorPayload(7,
				TranslatableMessage.of("periscan.msg.obsidian_risk.tnt_y_out_of_range", 138, 143, 74, 79));

		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		ObsidianRiskErrorPayload.CODEC.encode(buf, payload);
		ObsidianRiskErrorPayload decoded = ObsidianRiskErrorPayload.CODEC.decode(buf);

		assertEquals(0, buf.readableBytes(), "bytes left after decoding");
		assertEquals(payload, decoded);
	}
}
