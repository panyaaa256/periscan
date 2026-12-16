package com.panyaaa256.periscan.network;

import com.panyaaa256.periscan.scan.ScanSettings;
import com.panyaaa256.periscan.scan.ScanSettings.BlockZone;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** ScanChangePayload and its answer, ScanChangedPayload. */
class ScanChangePayloadTest {
	// ChunkPos and the dimension keys need the registries (see PeriProfileTest).
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	private static <T> T roundTrip(StreamCodec<FriendlyByteBuf, T> codec, T payload) {
		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		codec.encode(buf, payload);
		T decoded = codec.decode(buf);
		assertEquals(0, buf.readableBytes(), "bytes left after decoding");
		return decoded;
	}

	@Test
	void theChangeIsWrittenAsAScanRequest() {
		ScanSettings settings = new ScanSettings(
				new ScanSettings.Trenches(12, 3,
						new BlockZone(true, List.of("minecraft:lava"), false),
						new BlockZone(true, List.of("#periscan:immovable"), false),
						false, List.of("#minecraft:walls"), 10),
				319, -59,
				new BlockZone(false, List.of("#periscan:unblastable"), true),
				true);
		ScanStartPayload scan = new ScanStartPayload(8, Level.OVERWORLD, new ChunkPos(-3, 7), new ChunkPos(12, -40), settings);
		ScanChangePayload change = new ScanChangePayload(scan);

		assertEquals(change, roundTrip(ScanChangePayload.CODEC, change));

		FriendlyByteBuf asChange = new FriendlyByteBuf(Unpooled.buffer());
		ScanChangePayload.CODEC.encode(asChange, change);
		assertEquals(scan, ScanStartPayload.CODEC.decode(asChange));
	}

	@Test
	void theAnswerSurvivesTheRoundTrip() {
		assertEquals(new ScanChangedPayload(300, true), roundTrip(ScanChangedPayload.CODEC, new ScanChangedPayload(300, true)));
		assertEquals(new ScanChangedPayload(1, false), roundTrip(ScanChangedPayload.CODEC, new ScanChangedPayload(1, false)));
	}
}
