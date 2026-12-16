package com.panyaaa256.periscan.scan;

import com.panyaaa256.periscan.scan.ScanSettings.BlockZone;
import com.panyaaa256.periscan.zone.Zone;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The region is 3x3 chunks at the origin (blocks 0..47) with the default trench
 * widths, so (24, 5) is in the north trench body and (24, 24) in the eater zone.
 */
class ZoneScannerTest {
	private static final int MIN_Y = -59;

	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	private static ZoneScanner scanner(boolean bottomTrench) {
		return scanner(bottomTrench, false, MIN_Y);
	}

	private static ZoneScanner scanner(boolean bottomTrench, boolean eaterIncludeTrench, int scanMinY) {
		return scanner(Level.OVERWORLD, bottomTrench, eaterIncludeTrench, scanMinY);
	}

	private static ZoneScanner scanner(ResourceKey<Level> dimension, boolean bottomTrench, boolean eaterIncludeTrench,
			int scanMinY) {
		ScanSettings settings = new ScanSettings(
				new ScanSettings.Trenches(12, 3,
						new BlockZone(true, List.of("minecraft:lava"), false),
						new BlockZone(true, List.of("#periscan:immovable"), false),
						bottomTrench, List.of(), 10, eaterIncludeTrench),
				128, scanMinY,
				new BlockZone(true, List.of("minecraft:obsidian"), false),
				true, List.of(), false);
		List<String> invalid = new ArrayList<>();
		ZoneScanner scanner = new ZoneScanner(dimension, new ChunkPos(0, 0), new ChunkPos(2, 2), settings, invalid);
		assertEquals(List.of(), invalid);
		return scanner;
	}

	/** The zones that highlight the block, with the position each reported. */
	private static Map<Zone, Long> zonesOf(ZoneScanner scanner, int x, int y, int z, BlockState state) {
		Map<Zone, Long> zones = new EnumMap<>(Zone.class);
		scanner.scanBlock(x, y, z, state, zones::put);
		return zones;
	}

	@Test
	void eaterZoneHighlightsItsBlocks() {
		assertEquals(Map.of(Zone.EATER, BlockPos.asLong(24, 0, 24)),
				zonesOf(scanner(false), 24, 0, 24, Blocks.OBSIDIAN.defaultBlockState()));
		assertEquals(Map.of(), zonesOf(scanner(false), 24, 0, 24, Blocks.STONE.defaultBlockState()));
	}

	@Test
	void bottomLayersBelongToTheBottomTrenchWhenItIsEnabled() {
		ZoneScanner scanner = scanner(true);
		assertTrue(scanner.inBottomTrench(MIN_Y));
		assertTrue(scanner.inBottomTrench(MIN_Y + 1));
		assertFalse(scanner.inBottomTrench(MIN_Y + 2));
		// Everything but air and liquids in the two lowest layers, and nothing for the trench inner zone there.
		assertEquals(Map.of(Zone.BOTTOM_TRENCH, BlockPos.asLong(24, MIN_Y, 5)),
				zonesOf(scanner, 24, MIN_Y, 5, Blocks.OBSIDIAN.defaultBlockState()));
		assertEquals(Map.of(Zone.BOTTOM_TRENCH, BlockPos.asLong(24, MIN_Y + 1, 5)),
				zonesOf(scanner, 24, MIN_Y + 1, 5, Blocks.STONE.defaultBlockState()));
		// Above them the trench inner zone takes over.
		assertEquals(Map.of(Zone.TRENCH_INNER, BlockPos.asLong(24, MIN_Y + 2, 5)),
				zonesOf(scanner, 24, MIN_Y + 2, 5, Blocks.OBSIDIAN.defaultBlockState()));
	}

	@Test
	void trenchInnerTakesEveryLayerWhileTheBottomTrenchIsDisabled() {
		ZoneScanner scanner = scanner(false);
		assertFalse(scanner.inBottomTrench(MIN_Y));
		assertEquals(Map.of(Zone.TRENCH_INNER, BlockPos.asLong(24, MIN_Y, 5)),
				zonesOf(scanner, 24, MIN_Y, 5, Blocks.OBSIDIAN.defaultBlockState()));
	}

	@Test
	void theMinimumYRaisesTheScanAboveTheFloor() {
		assertEquals(MIN_Y, scanner(false, false, -2032).minY(MIN_Y));
		assertEquals(0, scanner(false, false, 0).minY(MIN_Y));
	}

	@Test
	void theTrenchBottomStaysAtItsLayersWhateverTheMinimumY() {
		for (int scanMinY : new int[] {-2032, 0}) {
			ZoneScanner scanner = scanner(true, false, scanMinY);
			assertEquals(Map.of(Zone.BOTTOM_TRENCH, BlockPos.asLong(24, -58, 5)),
					zonesOf(scanner, 24, -58, 5, Blocks.OBSIDIAN.defaultBlockState()));
			assertEquals(Map.of(Zone.TRENCH_INNER, BlockPos.asLong(24, -60, 5)),
					zonesOf(scanner, 24, -60, 5, Blocks.OBSIDIAN.defaultBlockState()));
			assertEquals(Map.of(Zone.TRENCH_INNER, BlockPos.asLong(24, 1, 5)),
					zonesOf(scanner, 24, 1, 5, Blocks.OBSIDIAN.defaultBlockState()));
		}
	}

	@Test
	void theNetherTrenchBottomIsJustAboveItsBedrock() {
		ZoneScanner scanner = scanner(Level.NETHER, true, false, -2032);
		assertEquals(Map.of(Zone.BOTTOM_TRENCH, BlockPos.asLong(24, 5, 5)),
				zonesOf(scanner, 24, 5, 5, Blocks.OBSIDIAN.defaultBlockState()));
		assertEquals(Map.of(Zone.BOTTOM_TRENCH, BlockPos.asLong(24, 6, 5)),
				zonesOf(scanner, 24, 6, 5, Blocks.OBSIDIAN.defaultBlockState()));
		assertEquals(Map.of(Zone.TRENCH_INNER, BlockPos.asLong(24, 7, 5)),
				zonesOf(scanner, 24, 7, 5, Blocks.OBSIDIAN.defaultBlockState()));
		assertEquals(Map.of(Zone.TRENCH_INNER, BlockPos.asLong(24, -59, 5)),
				zonesOf(scanner, 24, -59, 5, Blocks.OBSIDIAN.defaultBlockState()));
	}

	@Test
	void aDimensionWithoutAKnownFloorHasNoTrenchBottom() {
		ZoneScanner scanner = scanner(Level.END, true, false, -2032);
		assertFalse(scanner.inBottomTrench(-59));
		assertFalse(scanner.inBottomTrench(0));
		assertEquals(Map.of(Zone.TRENCH_INNER, BlockPos.asLong(24, 0, 5)),
				zonesOf(scanner, 24, 0, 5, Blocks.OBSIDIAN.defaultBlockState()));
	}

	@Test
	void fallingRunsLeaveOutTheTrenchBottomLayers() {
		// (24, 5) is on the north strip's line z = 5, which runs along X.
		FallingRunTracker runs = new FallingRunTracker();
		scanner(true).markFallingRuns(runs, 1, 0, -61, -56, (x, y, z) -> FallingRunTracker.RunBlock.SKIPS);
		assertTrue(runs.isLineDirty(true, 5, -61));
		assertTrue(runs.isLineDirty(true, 5, -60));
		assertFalse(runs.isLineDirty(true, 5, -59));
		assertFalse(runs.isLineDirty(true, 5, -58));
		assertTrue(runs.isLineDirty(true, 5, -57));
		assertTrue(runs.isLineDirty(true, 5, -56));

		scanner(true).markFallingRun(runs, 24, -58, 5, -61, -56);
		assertFalse(runs.isLineDirty(true, 5, -58));
	}

	@Test
	void fallingRunsTakeEveryLayerWhileTheBottomTrenchIsDisabled() {
		FallingRunTracker runs = new FallingRunTracker();
		scanner(false).markFallingRuns(runs, 1, 0, -59, -58, (x, y, z) -> FallingRunTracker.RunBlock.SKIPS);
		assertTrue(runs.isLineDirty(true, 5, -59));
		assertTrue(runs.isLineDirty(true, 5, -58));
	}

	@Test
	void airIsNeverHighlighted() {
		assertTrue(zonesOf(scanner(true), 24, MIN_Y, 5, Blocks.AIR.defaultBlockState()).isEmpty());
	}
}
