package com.panyaaa256.periscan.obsidian;

import net.minecraft.world.level.block.state.BlockState;

import java.util.function.Predicate;

/**
 * Fluid classes for the tests of other packages: those of the tests, where
 * block tags (which the vanilla test of flowing water uses) are not bound.
 */
public final class TestFluidClasses {
	private TestFluidClasses() {
	}

	/** Classes deciding with the given test whether flowing water moves into a block (see FluidClasses). */
	public static FluidClasses of(double blastHeight, Predicate<BlockState> holdsFlowingWater) {
		return new FluidClasses(blastHeight, holdsFlowingWater);
	}
}
