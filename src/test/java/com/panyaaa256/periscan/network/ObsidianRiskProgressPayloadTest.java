package com.panyaaa256.periscan.network;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ObsidianRiskProgressPayloadTest {
	@ParameterizedTest
	@ValueSource(ints = {63, -59, -2032, 2031})
	void aPassSurvivesTheRoundTrip(int y) {
		assertRoundTrip(new ObsidianRiskProgressPayload(7, OptionalInt.of(y)));
	}

	@ParameterizedTest
	@ValueSource(ints = {0, 7})
	void noPassSurvivesTheRoundTrip(int scanId) {
		assertRoundTrip(new ObsidianRiskProgressPayload(scanId, OptionalInt.empty()));
	}

	private static void assertRoundTrip(ObsidianRiskProgressPayload payload) {
		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		ObsidianRiskProgressPayload.CODEC.encode(buf, payload);
		ObsidianRiskProgressPayload decoded = ObsidianRiskProgressPayload.CODEC.decode(buf);

		assertEquals(0, buf.readableBytes(), "bytes left after decoding");
		assertEquals(payload, decoded);
	}
}
