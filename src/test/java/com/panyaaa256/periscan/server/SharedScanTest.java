package com.panyaaa256.periscan.server;

import com.panyaaa256.periscan.scan.ZoneScanner;
import com.panyaaa256.periscan.server.config.SharedScanConfig;
import com.panyaaa256.periscan.zone.ScanSettings;
import com.panyaaa256.periscan.zone.ScanSettings.BlockZone;
import com.panyaaa256.periscan.zone.Zone;
import com.panyaaa256.periscan.zone.ZoneLayout;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The region is 3x3 chunks at the origin (blocks 0..47), as in ZoneScannerTest. */
class SharedScanTest {
	private static final ChunkPos MIN = new ChunkPos(0, 0);
	private static final ChunkPos MAX = new ChunkPos(2, 2);

	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	private static ZoneScanner sharedScanner() {
		List<String> invalid = new ArrayList<>();
		ZoneScanner scanner = new ZoneScanner(Level.OVERWORLD, MIN, MAX, SharedScanConfig.DEFAULT.scanSettings(), invalid);
		assertEquals(List.of(), invalid);
		return scanner;
	}

	/** A player's settings: the default trench widths (12 along Z, 3 along X), the eater zone without the trenches. */
	private static ZoneLayout playerLayout() {
		ScanSettings settings = new ScanSettings(
				new ScanSettings.Trenches(12, 3,
						new BlockZone(true, List.of("minecraft:lava"), false),
						new BlockZone(true, List.of("#periscan:immovable"), false),
						false, List.of(), 10),
				128, -40,
				new BlockZone(true, List.of("minecraft:dirt"), false),
				false);
		return ZoneLayout.of(MIN, MAX, ZoneLayout.Settings.from(settings));
	}

	private static List<Zone> zonesOf(ZoneScanner scanner, int x, int y, int z) {
		List<Zone> zones = new ArrayList<>();
		scanner.scanBlock(x, y, z, Blocks.OBSIDIAN.defaultBlockState(), (zone, pos) -> zones.add(zone));
		return zones;
	}

	@Test
	void theSharedScanFindsTheEaterBlocksInEveryColumnOfTheProfile() {
		ZoneScanner scanner = sharedScanner();
		assertNull(scanner.settings().trenches(), "the trenches are not known");
		assertEquals(scanner.layout().region(), scanner.layout().eaterArea());
		assertEquals(List.of(), scanner.layout().trenchStrips());
		for (Zone zone : List.of(Zone.TRENCH_OUTER, Zone.TRENCH_INNER, Zone.BOTTOM_TRENCH)) {
			assertNull(scanner.matcher(zone), zone + " has no matcher");
		}
		// A trench column of the players' default widths, and one of the eater area.
		assertEquals(List.of(Zone.EATER), zonesOf(scanner, 24, 0, 5));
		assertEquals(List.of(Zone.EATER), zonesOf(scanner, 24, 0, 24));
		// One block outside the region: only a player's trench outer zone reaches there.
		assertEquals(List.of(), zonesOf(scanner, 24, 0, -1));
		assertEquals(List.of(new ChunkPos(0, 0), new ChunkPos(0, 1), new ChunkPos(0, 2), new ChunkPos(1, 0),
				new ChunkPos(1, 1), new ChunkPos(1, 2), new ChunkPos(2, 0), new ChunkPos(2, 1), new ChunkPos(2, 2)),
				scanner.layout().chunks());
	}

	@Test
	void theSharedScanCoversEveryLayer() {
		ZoneScanner scanner = sharedScanner();
		assertEquals(-59, scanner.minY(-59), "down to the floor");
		assertEquals(Integer.MAX_VALUE, scanner.settings().scanMaxY(), "up to the top of any dimension");
	}

	@Test
	void aPlayerGetsTheBlocksOfTheirEaterAreaAndHeight() {
		ZoneLayout.Rect eaterArea = playerLayout().eaterArea();
		assertEquals(new ZoneLayout.Rect(3, 12, 44, 35), eaterArea);
		LongArrayList found = LongArrayList.of(
				BlockPos.asLong(24, 0, 24),
				BlockPos.asLong(24, 0, 5), // in the north trench
				BlockPos.asLong(1, 0, 24), // in the west trench
				BlockPos.asLong(24, -41, 24), // below the player's lowest layer
				BlockPos.asLong(24, 128, 24),
				BlockPos.asLong(24, 129, 24)); // above their highest
		assertArrayEquals(new long[] {BlockPos.asLong(24, 0, 24), BlockPos.asLong(24, 128, 24)},
				SharedScan.cut(found, eaterArea, -40, 128));
	}

	@Test
	void nothingIsCutFromNothing() {
		assertArrayEquals(new long[0], SharedScan.cut(null, playerLayout().eaterArea(), -40, 128));
		assertArrayEquals(new long[0], SharedScan.cut(LongArrayList.of(BlockPos.asLong(24, 0, 24)),
				new ZoneLayout.Rect(0, 0, -1, -1), -40, 128), "the trenches leave no eater area");
	}
}
