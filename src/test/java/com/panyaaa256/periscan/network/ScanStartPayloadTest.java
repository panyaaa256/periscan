package com.panyaaa256.periscan.network;

import com.panyaaa256.periscan.scan.ScanSettings;
import com.panyaaa256.periscan.scan.ScanSettings.BlockZone;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ScanStartPayloadTest {
	// ChunkPos and the dimension keys need the registries (see PeriProfileTest).
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	private static ScanStartPayload roundTrip(ScanStartPayload payload) {
		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		ScanStartPayload.CODEC.encode(buf, payload);
		ScanStartPayload decoded = ScanStartPayload.CODEC.decode(buf);
		assertEquals(0, buf.readableBytes(), "bytes left after decoding");
		return decoded;
	}

	@Test
	void everyValueSurvivesTheRoundTrip() {
		// Each value differs from its neighbors, so swapped fields would not decode equal.
		ScanSettings settings = new ScanSettings(
				new ScanSettings.Trenches(12, 3,
						new BlockZone(true, List.of("minecraft:lava"), false),
						new BlockZone(false, List.of("#periscan:immovable", "minecraft:obsidian"), true),
						true, List.of("#minecraft:walls"), 10),
				-40, -50,
				new BlockZone(true, List.of(), true),
				true);
		ScanStartPayload payload = new ScanStartPayload(7, Level.NETHER, new ChunkPos(-3, 7), new ChunkPos(12, -40), settings);

		assertEquals(payload, roundTrip(payload));
	}

	@Test
	void longBlockListsSurviveTheRoundTrip() {
		// Encodes to far more than a vanilla serverbound packet (32767 bytes): the
		// codec itself must not limit the lists. Splitting into packets is up to
		// Fabric API (registerLarge) and is not tested here.
		List<String> entries = Collections.nCopies(2000, "minecraft:polished_blackstone_brick_stairs");
		BlockZone zone = new BlockZone(true, entries, false);
		ScanSettings settings = new ScanSettings(new ScanSettings.Trenches(12, 3, zone, zone, false, entries, 10),
				128, -2032, zone, false);
		ScanStartPayload payload = new ScanStartPayload(1, Level.OVERWORLD, new ChunkPos(0, 0), new ChunkPos(31, 31), settings);

		assertEquals(payload, roundTrip(payload));
	}

	@Test
	void theSettingsAreSentInTheOrderOlderVersionsRead() {
		// PeriScan 2.6.0 and older read the trench values between the others.
		ScanSettings settings = new ScanSettings(
				new ScanSettings.Trenches(12, 3,
						new BlockZone(true, List.of("minecraft:lava"), false),
						new BlockZone(false, List.of(), true),
						true, List.of("#minecraft:walls"), 10),
				-40, -50,
				new BlockZone(true, List.of("minecraft:obsidian"), true),
				false);
		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		ScanSettings.STREAM_CODEC.encode(buf, settings);

		assertEquals(12, buf.readVarInt(), "north-south width");
		assertEquals(3, buf.readVarInt(), "east-west width");
		assertEquals(-40, buf.readVarInt(), "scan max Y");
		assertEquals(-50, buf.readVarInt(), "scan min Y");
		assertZone(buf, true, List.of("minecraft:lava"), false);
		assertZone(buf, false, List.of(), true);
		assertEquals(true, buf.readBoolean(), "bottom trench");
		assertZone(buf, true, List.of("minecraft:obsidian"), true);
		assertEquals(List.of("#minecraft:walls"), readEntries(buf), "fence blocks");
		assertEquals(10, buf.readVarInt(), "falling run length");
		// Fixed now, but still sent with the values they are fixed at.
		assertEquals(false, buf.readBoolean(), "eater includes the trenches");
		assertEquals(true, buf.readBoolean(), "waterlogged: exclude what a push destroys");
		assertEquals(List.of(), readEntries(buf), "waterlogged blacklist");
		assertEquals(false, buf.readBoolean(), "obsidian risk");
		assertEquals(0, buf.readableBytes(), "bytes left");
	}

	@Test
	void theFixedSettingsOfAnOlderClientAreIgnored() {
		// PeriScan 2.6.0 sends values for settings that are fixed now.
		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		buf.writeVarInt(12);
		buf.writeVarInt(3);
		buf.writeVarInt(-40);
		buf.writeVarInt(-50);
		writeZone(buf, true, List.of("minecraft:lava"), false);
		writeZone(buf, false, List.of(), true);
		buf.writeBoolean(true);
		writeZone(buf, true, List.of("minecraft:obsidian"), true);
		writeEntries(buf, List.of("#minecraft:walls"));
		buf.writeVarInt(10);
		buf.writeBoolean(true); // eater includes the trenches
		buf.writeBoolean(false); // waterlogged: keep what a push destroys
		writeEntries(buf, List.of("minecraft:oak_stairs")); // waterlogged blacklist
		buf.writeBoolean(true);

		ScanSettings expected = new ScanSettings(
				new ScanSettings.Trenches(12, 3,
						new BlockZone(true, List.of("minecraft:lava"), false),
						new BlockZone(false, List.of(), true),
						true, List.of("#minecraft:walls"), 10),
				-40, -50,
				new BlockZone(true, List.of("minecraft:obsidian"), true),
				true);
		assertEquals(expected, ScanSettings.STREAM_CODEC.decode(buf));
		assertEquals(0, buf.readableBytes(), "bytes left");
	}

	private static void writeZone(FriendlyByteBuf buf, boolean enabled, List<String> blocks, boolean waterlogged) {
		buf.writeBoolean(enabled);
		writeEntries(buf, blocks);
		buf.writeBoolean(waterlogged);
	}

	@Test
	void aScanWithoutTrenchesIsNotSent() {
		ScanSettings eaterOnly = ScanSettings.eaterOnly(new BlockZone(true, List.of("minecraft:obsidian"), true));
		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		assertThrows(IllegalStateException.class, () -> ScanSettings.STREAM_CODEC.encode(buf, eaterOnly));
	}

	private static void assertZone(FriendlyByteBuf buf, boolean enabled, List<String> blocks, boolean waterlogged) {
		assertEquals(enabled, buf.readBoolean(), "zone enabled");
		assertEquals(blocks, readEntries(buf), "zone blocks");
		assertEquals(waterlogged, buf.readBoolean(), "zone waterlogged");
	}

	private static void writeEntries(FriendlyByteBuf buf, List<String> entries) {
		buf.writeVarInt(entries.size());
		for (String entry : entries) {
			buf.writeUtf(entry);
		}
	}

	private static List<String> readEntries(FriendlyByteBuf buf) {
		List<String> entries = new ArrayList<>();
		int count = buf.readVarInt();
		for (int i = 0; i < count; i++) {
			entries.add(buf.readUtf());
		}
		return entries;
	}
}
