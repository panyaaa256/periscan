package com.panyaaa256.periscan.scan;

import com.panyaaa256.periscan.obsidian.FluidClasses;
import com.panyaaa256.periscan.obsidian.ObsidianRiskSolver;
import com.panyaaa256.periscan.obsidian.TestFluidClasses;
import com.panyaaa256.periscan.obsidian.TntBlast;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An eater area of 2x2 chunks at the origin, one area. The eater digs two
 * layers per pass from Y 10; the ground only breaks in its plane.
 */
class ObsidianRiskTrackerTest {
	private static final byte GROUND = FluidClasses.solid(1);

	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	private static ObsidianRiskTracker tracker() {
		return tracker(31, 31);
	}

	/** A tracker of the eater area from (0, 0) to the given corner, in blocks. */
	private static ObsidianRiskTracker tracker(int maxX, int maxZ) {
		FluidClasses classes = new FluidClasses(TntBlast.explosionHeight(75));
		ObsidianRiskSolver.Settings settings = new ObsidianRiskSolver.Settings(2, 10, 0, 4);
		return new ObsidianRiskTracker(0, 0, maxX, maxZ, classes, settings, -64, 319);
	}

	/** Gives every chunk of the area ground, with a water source and the lava it reaches. */
	private static void load(ObsidianRiskTracker tracker, long area) {
		LongArrayList missing = tracker.missingChunks(area);
		assertEquals(4, missing.size());
		for (long key : missing) {
			byte[] data = new byte[(tracker.maxY() - tracker.minY() + 1) << 8];
			Arrays.fill(data, GROUND);
			if (key == 0) {
				data[index(tracker, 0, 10, 0)] = FluidClasses.WATER_SOURCE;
				data[index(tracker, 8, 9, 0)] = FluidClasses.LAVA_SOURCE;
			}
			tracker.putChunk(key, data);
		}
		assertTrue(tracker.missingChunks(area).isEmpty());
	}

	private static int index(ObsidianRiskTracker tracker, int x, int y, int z) {
		return ((y - tracker.minY()) << 8) | (z << 4) | x;
	}

	@Test
	void extractKeepsTheClassOfEachBlock() {
		// Layers -55 (in the section from -64) to 70 (in the section from 64).
		FluidClasses classes = TestFluidClasses.of(TntBlast.explosionHeight(75),
				state -> state.isAir() || state.is(Blocks.SHORT_GRASS));
		ObsidianRiskTracker tracker = new ObsidianRiskTracker(0, 0, 15, 15, classes,
				new ObsidianRiskSolver.Settings(2, 70, -50, 4), -64, 319);
		assertEquals(-55, tracker.minY());
		assertEquals(70, tracker.maxY());

		BlockState[] mixed = {Blocks.STONE.defaultBlockState(), Blocks.WATER.defaultBlockState(),
				Blocks.LAVA.defaultBlockState(), Blocks.AIR.defaultBlockState(), Blocks.SHORT_GRASS.defaultBlockState(),
				Blocks.OBSIDIAN.defaultBlockState(), Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 3)};
		Random random = new Random(11);
		LevelChunkSection[] sections = new LevelChunkSection[9];
		for (int i : new int[] {0, 6, 7, 8}) {
			sections[i] = TestSections.empty();
			for (int n = 0; n < 2000; n++) {
				sections[i].setBlockState(random.nextInt(16), random.nextInt(16), random.nextInt(16),
						mixed[random.nextInt(mixed.length)], false);
			}
		}
		sections[1] = TestSections.global();
		sections[2] = filled(Blocks.STONE.defaultBlockState());
		sections[3] = filled(Blocks.WATER.defaultBlockState());
		sections[4] = TestSections.empty();

		byte[] data = tracker.extract(sections, -4);
		assertEquals((70 + 55 + 1) * 256, data.length);
		for (int y = -55; y <= 70; y++) {
			LevelChunkSection section = sections[(y >> 4) + 4];
			for (int z = 0; z < 16; z++) {
				for (int x = 0; x < 16; x++) {
					byte expected = section == null ? FluidClasses.OPEN : classes.of(section.getBlockState(x, y & 15, z));
					assertEquals(expected, data[index(tracker, x, y, z)], x + " " + y + " " + z);
				}
			}
		}
	}

	private static LevelChunkSection filled(BlockState state) {
		LevelChunkSection section = TestSections.empty();
		for (int y = 0; y < 16; y++) {
			for (int z = 0; z < 16; z++) {
				for (int x = 0; x < 16; x++) {
					section.setBlockState(x, y, z, state, false);
				}
			}
		}
		return section;
	}

	@Test
	void keepsTheLayersFromBelowTheLowestPassToTheFirst() {
		ObsidianRiskTracker tracker = tracker();
		assertEquals(-5, tracker.minY());
		assertEquals(10, tracker.maxY());
	}

	@Test
	void anAreaWorkedOutHighlightsItsLava() {
		ObsidianRiskTracker tracker = tracker();
		long area = tracker.nextArea(0);
		assertEquals(0, area);
		assertEquals(-1, tracker.nextArea(0));
		assertFalse(tracker.hasPendingAreas());

		load(tracker, area);
		tracker.apply(area, tracker.work(area).solve());
		assertEquals(Set.of(BlockPos.asLong(8, 9, 0)), Set.copyOf(tracker.highlights().positions()));
	}

	@Test
	void lavaThatIsGoneStopsBeingHighlightedAndItsAreaWaitsForQuiet() {
		ObsidianRiskTracker tracker = tracker();
		long area = tracker.nextArea(0);
		load(tracker, area);
		tracker.apply(area, tracker.work(area).solve());

		tracker.onBlockChanged(8, 9, 0, Blocks.WATER.defaultBlockState(), 100);
		assertTrue(tracker.highlights().positions().isEmpty());
		assertTrue(tracker.hasPendingAreas());
		// The eater keeps changing blocks: wait until it has been quiet for a while.
		assertEquals(-1, tracker.nextArea(130));
		assertEquals(area, tracker.nextArea(160));
	}

	@Test
	void anAreaTakenKeepsItsBlocksAsTheyWere() {
		ObsidianRiskTracker tracker = tracker();
		long area = tracker.nextArea(0);
		load(tracker, area);
		ObsidianRiskTracker.AreaWork work = tracker.work(area);

		// The solver may be reading the blocks of the area: the change goes to a copy.
		tracker.onBlockChanged(8, 9, 0, Blocks.WATER.defaultBlockState(), 100);
		assertEquals(FluidClasses.LAVA_SOURCE, work.buildVolume().get(8, 9, 0));
		tracker.apply(area, work.solve());

		// The copy is kept: the next time the area is worked out, it has the change.
		assertEquals(area, tracker.nextArea(160));
		assertEquals(FluidClasses.WATER_SOURCE, tracker.work(area).buildVolume().get(8, 9, 0));
	}

	@Test
	void aChunkThatChangedWholeIsReadAgainAndItsAreaWorkedOutAgain() {
		ObsidianRiskTracker tracker = tracker();
		long area = tracker.nextArea(0);
		load(tracker, area);
		tracker.apply(area, tracker.work(area).solve());
		assertFalse(tracker.hasPendingAreas());

		// Such as a chunk generated since it was read.
		tracker.chunkChanged(1, 1, 100);
		assertEquals(LongArrayList.of(ChunkIndexedPositions.chunkKey(1, 1)), tracker.missingChunks(area));
		assertEquals(-1, tracker.nextArea(130), "it waits for quiet, as for a block change");
		assertEquals(area, tracker.nextArea(160));
	}

	@Test
	void aChunkOutsideTheEaterAreaChangesNothing() {
		ObsidianRiskTracker tracker = tracker();
		long area = tracker.nextArea(0);
		load(tracker, area);
		tracker.chunkChanged(2, 0, 100);
		tracker.chunkChanged(0, -1, 100);
		assertFalse(tracker.hasPendingAreas());
		assertTrue(tracker.missingChunks(area).isEmpty());
	}

	@Test
	void lavaGoneWhileItsAreaIsWorkedOutIsNotHighlightedAgain() {
		ObsidianRiskTracker tracker = tracker();
		long area = tracker.nextArea(0);
		load(tracker, area);
		tracker.apply(area, tracker.work(area).solve());

		// The area is worked out again, and its lava goes while the solver runs.
		tracker.markAll();
		assertEquals(area, tracker.nextArea(100));
		ObsidianRiskTracker.AreaWork work = tracker.work(area);
		tracker.onBlockChanged(8, 9, 0, Blocks.WATER.defaultBlockState(), 101);
		assertTrue(tracker.highlights().positions().isEmpty());
		LongOpenHashSet lava = work.solve();
		assertTrue(lava.contains(BlockPos.asLong(8, 9, 0)), "the solver saw the lava as it was");

		tracker.apply(area, lava);
		assertTrue(tracker.highlights().positions().isEmpty(), "the lava that is gone is not highlighted again");
	}

	@Test
	void changesAboveTheFirstPassChangeNothing() {
		ObsidianRiskTracker tracker = tracker();
		tracker.nextArea(0);
		tracker.onBlockChanged(8, 40, 0, Blocks.WATER.defaultBlockState(), 100);
		assertFalse(tracker.hasPendingAreas());
	}

	@Test
	void onlyTheEaterAreaIsWorkedOut() {
		// The eater area ends at x = 20, in the second chunk along X.
		ObsidianRiskTracker tracker = tracker(20, 31);
		long area = tracker.nextArea(0);
		LongArrayList missing = tracker.missingChunks(area);
		assertEquals(4, missing.size());
		for (long key : missing) {
			byte[] data = new byte[(tracker.maxY() - tracker.minY() + 1) << 8];
			Arrays.fill(data, GROUND);
			if (key == ((long) 1 << 32)) {
				// Water in the area beside lava out of it, and beside lava in it.
				data[index(tracker, 4, 10, 0)] = FluidClasses.WATER_SOURCE;
				data[index(tracker, 5, 10, 0)] = FluidClasses.LAVA_SOURCE;
				data[index(tracker, 3, 10, 0)] = FluidClasses.LAVA_SOURCE;
			}
			tracker.putChunk(key, data);
		}
		ObsidianRiskTracker.AreaWork work = tracker.work(area);
		assertEquals(20, work.buildVolume().maxX());
		assertEquals(20, work.core().maxX());
		tracker.apply(area, work.solve());
		assertEquals(Set.of(BlockPos.asLong(19, 10, 0)), Set.copyOf(tracker.highlights().positions()));

		tracker.onBlockChanged(25, 5, 0, Blocks.WATER.defaultBlockState(), 100);
		assertFalse(tracker.hasPendingAreas(), "a change outside the eater area changes nothing");
		tracker.onBlockChanged(20, 5, 0, Blocks.WATER.defaultBlockState(), 100);
		assertTrue(tracker.hasPendingAreas());
	}
}
