package com.panyaaa256.periscan.scan;

import com.panyaaa256.periscan.compat.ChunkPosCompat;
import com.panyaaa256.periscan.zone.ScanSettings;
import com.panyaaa256.periscan.zone.ScanSettings.BlockZone;
import com.panyaaa256.periscan.zone.Zone;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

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
		return scanner(bottomTrench, MIN_Y);
	}

	private static ZoneScanner scanner(boolean bottomTrench, int scanMinY) {
		return scanner(Level.OVERWORLD, bottomTrench, scanMinY);
	}

	private static ZoneScanner scanner(ResourceKey<Level> dimension, boolean bottomTrench, int scanMinY) {
		ScanSettings settings = new ScanSettings(
				new ScanSettings.Trenches(12, 3,
						new BlockZone(true, List.of("minecraft:lava"), false),
						new BlockZone(true, List.of("#periscan:immovable"), false),
						bottomTrench, List.of(), 10),
				128, scanMinY,
				new BlockZone(true, List.of("minecraft:obsidian"), false),
				false);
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
		assertEquals(MIN_Y, scanner(false, -2032).minY(MIN_Y));
		assertEquals(0, scanner(false, 0).minY(MIN_Y));
	}

	@Test
	void theTrenchBottomStaysAtItsLayersWhateverTheMinimumY() {
		for (int scanMinY : new int[] {-2032, 0}) {
			ZoneScanner scanner = scanner(true, scanMinY);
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
		ZoneScanner scanner = scanner(Level.NETHER, true, -2032);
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
		ZoneScanner scanner = scanner(Level.END, true, -2032);
		assertFalse(scanner.inBottomTrench(-59));
		assertFalse(scanner.inBottomTrench(0));
		assertEquals(Map.of(Zone.TRENCH_INNER, BlockPos.asLong(24, 0, 5)),
				zonesOf(scanner, 24, 0, 5, Blocks.OBSIDIAN.defaultBlockState()));
	}

	@Test
	void fallingRunsLeaveOutTheTrenchBottomLayers() {
		// (24, 5) is on the north strip's line z = 5, which runs along X.
		FallingRunTracker runs = new FallingRunTracker();
		scanner(true).markFallingRuns(runs, 1, 0, -61, -56, (x, y, z) -> FallingRunTracker.RunBlock.SKIPS, false);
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
		scanner(false).markFallingRuns(runs, 1, 0, -59, -58, (x, y, z) -> FallingRunTracker.RunBlock.SKIPS, false);
		assertTrue(runs.isLineDirty(true, 5, -59));
		assertTrue(runs.isLineDirty(true, 5, -58));
	}

	@Test
	void airIsNeverHighlighted() {
		assertTrue(zonesOf(scanner(true), 24, MIN_Y, 5, Blocks.AIR.defaultBlockState()).isEmpty());
	}

	/** Every zone, with the fence lanes and the trench bottom. */
	private static ZoneScanner everyZone() {
		ScanSettings settings = new ScanSettings(
				new ScanSettings.Trenches(12, 3,
						new BlockZone(true, List.of("minecraft:lava", "minecraft:sculk_sensor"), false),
						new BlockZone(true, List.of("#periscan:immovable"), false),
						true, List.of("#periscan:connecting", "#periscan:redstone_reactive"), 10),
				40, MIN_Y,
				new BlockZone(true, List.of("#periscan:unblastable", "minecraft:kelp"), true),
				false);
		List<String> invalid = new ArrayList<>();
		ZoneScanner scanner = new ZoneScanner(Level.OVERWORLD, new ChunkPos(0, 0), new ChunkPos(2, 2), settings, invalid);
		assertEquals(List.of(), invalid);
		return scanner;
	}

	/**
	 * A chunk of Y -64 to 47 with blocks of every zone strewn about, and one
	 * section with more states than a palette of its own holds.
	 */
	private static LevelChunkSection[] strewnChunk(long seed) {
		BlockState[] states = {
				Blocks.STONE.defaultBlockState(), Blocks.AIR.defaultBlockState(), Blocks.WATER.defaultBlockState(),
				Blocks.LAVA.defaultBlockState(), Blocks.OBSIDIAN.defaultBlockState(), Blocks.OAK_FENCE.defaultBlockState(),
				Blocks.RAIL.defaultBlockState(), Blocks.CHEST.defaultBlockState(), Blocks.SCULK_SENSOR.defaultBlockState(),
				Blocks.KELP.defaultBlockState(), Blocks.SAND.defaultBlockState(), Blocks.BEDROCK.defaultBlockState(),
				Blocks.OAK_SLAB.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true),
				Blocks.OAK_LEAVES.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true),
				Blocks.PISTON.defaultBlockState().setValue(BlockStateProperties.EXTENDED, true)};
		Random random = new Random(seed);
		LevelChunkSection[] sections = TestSections.chunk(7);
		sections[3] = TestSections.global();
		for (int i = 0; i < 7; i++) {
			if (i == 3 || i == 5) {
				continue; // the global one, and one left empty
			}
			for (int n = 0; n < 1500; n++) {
				sections[i].setBlockState(random.nextInt(16), random.nextInt(16), random.nextInt(16),
						states[random.nextInt(states.length)], false);
			}
		}
		return sections;
	}

	/** What the scanner highlighted in the chunk until 1.x, block by block, through the zones' matchers. */
	private static List<String> blockByBlock(ZoneScanner scanner, int chunkX, int chunkZ, LevelChunkSection[] sections,
			int minY, int maxY) {
		List<String> found = new ArrayList<>();
		for (int y = minY; y <= maxY; y++) {
			for (int dx = 0; dx < 16; dx++) {
				for (int dz = 0; dz < 16; dz++) {
					int x = (chunkX << 4) + dx;
					int z = (chunkZ << 4) + dz;
					BlockState state = sections[(y >> 4) + 4].getBlockState(dx, y & 15, dz);
					int mask = scanner.layout().zoneMask(x, z);
					if (mask == 0 || state.isAir()) {
						continue;
					}
					boolean bottomLayer = scanner.inBottomTrench(y);
					for (Zone zone : Zone.VALUES) {
						if ((mask & zone.mask()) == 0
								|| (zone == Zone.BOTTOM_TRENCH ? !bottomLayer : zone == Zone.TRENCH_INNER && bottomLayer)) {
							continue;
						}
						if (scanner.matcher(zone).matches(state, x, z)) {
							found.add(zone + " " + BlockPos.of(BlockPos.asLong(x, y, z)).toShortString());
						}
					}
				}
			}
		}
		return found;
	}

	@Test
	void aChunkIsScannedAsItsBlocksAreOneByOne() {
		ZoneScanner scanner = everyZone();
		// Corner chunks hold two trenches, their outside lines and part of the eater area.
		for (ChunkPos chunk : List.of(new ChunkPos(0, 0), new ChunkPos(1, 0), new ChunkPos(1, 1), new ChunkPos(2, 2))) {
			LevelChunkSection[] sections = strewnChunk(chunk.hashCode());
			List<String> found = new ArrayList<>();
			int chunkX = ChunkPosCompat.chunkX(chunk);
			int chunkZ = ChunkPosCompat.chunkZ(chunk);
			scanner.scanChunk(chunkX, chunkZ, sections, -4, MIN_Y, 40,
					(zone, pos) -> found.add(zone + " " + BlockPos.of(pos).toShortString()));
			assertEquals(blockByBlock(scanner, chunkX, chunkZ, sections, MIN_Y, 40), found, "chunk " + chunk);
			assertFalse(found.isEmpty());
			// The corners have every zone; the chunks between them not all.
			for (Zone zone : Zone.VALUES) {
				assertTrue(chunkX == 1 || found.stream().anyMatch(entry -> entry.startsWith(zone + " ")),
						zone + " found in " + chunk);
			}
		}
	}

	@Test
	void aSingleBlockIsScannedAsInItsChunk() {
		ZoneScanner scanner = everyZone();
		LevelChunkSection[] sections = strewnChunk(7);
		List<String> fromChunk = new ArrayList<>();
		scanner.scanChunk(0, 0, sections, -4, MIN_Y, 40,
				(zone, pos) -> fromChunk.add(zone + " " + BlockPos.of(pos).toShortString()));
		List<String> fromBlocks = new ArrayList<>();
		for (int y = MIN_Y; y <= 40; y++) {
			for (int x = 0; x < 16; x++) {
				for (int z = 0; z < 16; z++) {
					BlockState state = sections[(y >> 4) + 4].getBlockState(x, y & 15, z);
					int[] zones = {0};
					scanner.scanBlock(x, y, z, state, (zone, pos) -> {
						fromBlocks.add(zone + " " + BlockPos.of(pos).toShortString());
						zones[0] |= zone.mask();
					});
					assertEquals(zones[0], scanner.zonesOf(x, y, z, state), x + " " + y + " " + z);
				}
			}
		}
		assertEquals(fromChunk, fromBlocks);
	}
}
