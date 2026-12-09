package com.panyaaa256.periscan.scan;

import com.panyaaa256.periscan.obsidian.FluidClasses;
import com.panyaaa256.periscan.obsidian.ObsidianRiskSolver;
import com.panyaaa256.periscan.obsidian.TntBlast;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A region of 2x2 chunks at the origin, one area. The eater digs two layers
 * per pass from Y 10; the ground only breaks in its plane.
 */
class ObsidianRiskTrackerTest {
	private static final byte GROUND = FluidClasses.solid(1);

	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	private static ObsidianRiskTracker tracker() {
		FluidClasses classes = new FluidClasses(TntBlast.explosionHeight(75));
		ObsidianRiskSolver.Settings settings = new ObsidianRiskSolver.Settings(2, 10, 0, 4);
		return new ObsidianRiskTracker(0, 0, 1, 1, classes, settings, -64, 319);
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
		tracker.apply(area, tracker.volume(area).solve());
		assertEquals(Set.of(BlockPos.asLong(8, 9, 0)), Set.copyOf(tracker.highlights().positions()));
	}

	@Test
	void lavaThatIsGoneStopsBeingHighlightedAndItsAreaWaitsForQuiet() {
		ObsidianRiskTracker tracker = tracker();
		long area = tracker.nextArea(0);
		load(tracker, area);
		tracker.apply(area, tracker.volume(area).solve());

		tracker.onBlockChanged(8, 9, 0, Blocks.WATER.defaultBlockState(), 100);
		assertTrue(tracker.highlights().positions().isEmpty());
		assertTrue(tracker.hasPendingAreas());
		// The eater keeps changing blocks: wait until it has been quiet for a while.
		assertEquals(-1, tracker.nextArea(130));
		assertEquals(area, tracker.nextArea(160));
	}

	@Test
	void changesAboveTheFirstPassChangeNothing() {
		ObsidianRiskTracker tracker = tracker();
		tracker.nextArea(0);
		tracker.onBlockChanged(8, 40, 0, Blocks.WATER.defaultBlockState(), 100);
		assertFalse(tracker.hasPendingAreas());
	}
}
