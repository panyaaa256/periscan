package com.panyaaa256.periscan.obsidian;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The eater digs two layers per pass from Y 10, and its blast opens blocks
 * down to layer 4 (two layers below the plane's lowest). The ground is a
 * block the blast only breaks in the plane, unless a test places others.
 */
class ObsidianRiskSolverTest {
	private static final ObsidianRiskSolver.Settings SETTINGS = new ObsidianRiskSolver.Settings(2, 10, 0, 4);
	private static final byte GROUND = FluidClasses.solid(1);
	private static final byte DIRT = FluidClasses.solid(4);
	private static final byte UNBREAKABLE = FluidClasses.SOLID;
	private static final int MIN = -20;
	private static final int MAX = 20;

	private static RiskVolume ground() {
		RiskVolume volume = new RiskVolume(MIN, -12, MIN, MAX - MIN + 1, 24, MAX - MIN + 1);
		for (int y = volume.minY(); y <= volume.maxY(); y++) {
			for (int z = MIN; z <= MAX; z++) {
				for (int x = MIN; x <= MAX; x++) {
					volume.set(x, y, z, GROUND);
				}
			}
		}
		return volume;
	}

	private static Set<Long> solve(RiskVolume volume) {
		return solve(volume, SETTINGS);
	}

	private static Set<Long> solve(RiskVolume volume, ObsidianRiskSolver.Settings settings) {
		LongOpenHashSet result = ObsidianRiskSolver.solve(volume, settings, MIN, MIN, MAX, MAX);
		return Set.copyOf(result);
	}

	private static long pos(int x, int y, int z) {
		return BlockPos.asLong(x, y, z);
	}

	@Test
	void eachPassIsReportedFromTheSweeperDown() {
		IntArrayList passes = new IntArrayList();
		ObsidianRiskSolver.solve(ground(), SETTINGS, MIN, MIN, MAX, MAX, passes::add);
		assertEquals(IntArrayList.of(10, 8, 6, 4, 2, 0), passes);
	}

	@Test
	void waterSpreadsSevenBlocksAcrossThePlane() {
		RiskVolume volume = ground();
		// The source falls to the plane's lower layer, the ground under it holds.
		volume.set(0, 10, 0, FluidClasses.WATER_SOURCE);
		volume.set(8, 9, 0, FluidClasses.LAVA_SOURCE);
		volume.set(9, 9, 1, FluidClasses.LAVA_SOURCE);
		assertEquals(Set.of(pos(8, 9, 0)), solve(volume));
	}

	@Test
	void waterBetweenTwoSourcesTurnsIntoASource() {
		RiskVolume volume = ground();
		// On the plane's lower layer, (1, 9, 0) gets water from both and turns
		// into a source, whose water reaches a block farther along x.
		volume.set(0, 9, 0, FluidClasses.WATER_SOURCE);
		volume.set(1, 9, 1, FluidClasses.WATER_SOURCE);
		volume.set(9, 9, 0, FluidClasses.LAVA_SOURCE);
		assertEquals(Set.of(pos(9, 9, 0)), solve(volume));
	}

	@Test
	void sourcesWaterMadeMakeMoreSources() {
		RiskVolume volume = ground();
		// (1, 9, 0) and (2, 9, 1) turn into sources, and then (2, 9, 0) between them.
		volume.set(0, 9, 0, FluidClasses.WATER_SOURCE);
		volume.set(1, 9, 1, FluidClasses.WATER_SOURCE);
		volume.set(2, 9, 2, FluidClasses.WATER_SOURCE);
		volume.set(10, 9, 0, FluidClasses.LAVA_SOURCE);
		assertEquals(Set.of(pos(10, 9, 0)), solve(volume));
	}

	@Test
	void noSourceFormsWhereNoWaterComes() {
		RiskVolume volume = ground();
		// Both sources fall into the plane's lower layer and do not spread
		// sideways, so (1, 10, 0) between them gets no water, although the
		// block under it holds.
		volume.set(0, 10, 0, FluidClasses.WATER_SOURCE);
		volume.set(2, 10, 0, FluidClasses.WATER_SOURCE);
		volume.set(1, 9, 0, UNBREAKABLE);
		volume.set(1, 10, 1, FluidClasses.LAVA_SOURCE);
		assertEquals(Set.of(), solve(volume));
	}

	@Test
	void fallingWaterWithThreeSourcesBesideSpreadsSideways() {
		RiskVolume volume = ground();
		// Three sources on blocks that hold spread into (0, 10, 0), which falls
		// but has three sources beside it, so it spreads on to (0, 10, -1).
		volume.set(-1, 10, 0, FluidClasses.WATER_SOURCE);
		volume.set(1, 10, 0, FluidClasses.WATER_SOURCE);
		volume.set(0, 10, 1, FluidClasses.WATER_SOURCE);
		volume.set(-1, 9, 0, UNBREAKABLE);
		volume.set(1, 9, 0, UNBREAKABLE);
		volume.set(0, 9, 1, UNBREAKABLE);
		volume.set(0, 10, -2, FluidClasses.LAVA_SOURCE);
		assertEquals(Set.of(pos(0, 10, -2)), solve(volume));
	}

	@Test
	void waterFallingIntoABlastHoleSpreadsSevenBlocksAgain() {
		RiskVolume volume = ground();
		volume.set(0, 10, 0, FluidClasses.WATER_SOURCE);
		// Dirt one layer below the plane: the blast opens it.
		for (int x = 7; x <= 20; x++) {
			volume.set(x, 8, 0, DIRT);
		}
		volume.set(15, 8, 0, FluidClasses.LAVA_SOURCE);
		assertEquals(Set.of(pos(15, 8, 0)), solve(volume));
	}

	@Test
	void waterFallingBelowTheOpenedLayersIsNotFollowed() {
		RiskVolume volume = ground();
		volume.set(0, 10, 0, FluidClasses.WATER_SOURCE);
		// A shaft down into a cave, with lava beside its bottom.
		for (int y = 0; y <= 8; y++) {
			volume.set(1, y, 0, FluidClasses.OPEN);
		}
		volume.set(2, 2, 0, FluidClasses.LAVA_SOURCE);
		assertEquals(Set.of(), solve(volume));
	}

	@Test
	void waterFlowsOverLavaAndTurnsTheLavaUnderIt() {
		RiskVolume volume = ground();
		for (int x = 0; x <= 5; x++) {
			volume.set(x, 9, 0, FluidClasses.LAVA_SOURCE);
		}
		volume.set(0, 10, 0, FluidClasses.WATER_SOURCE);
		assertEquals(Set.of(pos(0, 9, 0), pos(1, 9, 0), pos(2, 9, 0), pos(3, 9, 0), pos(4, 9, 0), pos(5, 9, 0)),
				solve(volume));
	}

	@Test
	void blocksTheBlastCannotBreakStopTheWater() {
		RiskVolume volume = ground();
		volume.set(0, 10, 0, FluidClasses.WATER_SOURCE);
		for (int z = MIN; z <= MAX; z++) {
			volume.set(3, 9, z, UNBREAKABLE);
			volume.set(3, 10, z, UNBREAKABLE);
		}
		volume.set(5, 9, 0, FluidClasses.LAVA_SOURCE);
		assertEquals(Set.of(), solve(volume));
	}

	@Test
	void lavaAlreadyTouchingWaterIsAtRisk() {
		RiskVolume volume = ground();
		// Flowing water is no source, so no pass spreads it: only the touch counts.
		volume.set(5, -5, 5, FluidClasses.LAVA_SOURCE);
		volume.set(6, -5, 5, FluidClasses.WATER_FLOWING);
		ObsidianRiskSolver.Settings deeper = new ObsidianRiskSolver.Settings(2, 10, -10, 4);
		assertEquals(Set.of(pos(5, -5, 5)), solve(volume, deeper));
		// Water below lava does not turn it.
		volume.set(6, -5, 5, GROUND);
		volume.set(5, -6, 5, FluidClasses.WATER_FLOWING);
		assertEquals(Set.of(), solve(volume, deeper));
	}

	@Test
	void lavaBelowTheLowestYOrOutsideTheCoreIsLeftOut() {
		RiskVolume volume = ground();
		volume.set(5, -5, 5, FluidClasses.LAVA_SOURCE);
		volume.set(5, -4, 5, FluidClasses.WATER_FLOWING);
		assertEquals(Set.of(), solve(volume));

		volume.set(0, 10, 0, FluidClasses.WATER_SOURCE);
		volume.set(1, 9, 0, FluidClasses.LAVA_SOURCE);
		LongOpenHashSet inCore = ObsidianRiskSolver.solve(volume, SETTINGS, 2, MIN, MAX, MAX);
		assertEquals(Set.of(), Set.copyOf(inCore));
	}

	@Test
	void eachPassSpreadsTheWaterOfItsOwnPlane() {
		RiskVolume volume = ground();
		// Water in the third pass (plane at Y 6 and 5) reaches lava beside it there.
		volume.set(0, 6, 0, FluidClasses.WATER_SOURCE);
		volume.set(4, 5, 0, FluidClasses.LAVA_SOURCE);
		assertEquals(Set.of(pos(4, 5, 0)), solve(volume));
	}
}
