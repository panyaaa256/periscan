package com.panyaaa256.periscan.obsidian;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FluidClassesTest {
	private static FluidClasses classes;

	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
		// Block tags are not bound in tests, and the vanilla test for open space uses them.
		classes = new FluidClasses(TntBlast.explosionHeight(75),
				state -> state.isAir() || state.is(Blocks.SHORT_GRASS));
	}

	@Test
	void fluidsAreClassedBySourceAndKind() {
		assertEquals(FluidClasses.WATER_SOURCE, classes.of(Blocks.WATER.defaultBlockState()));
		assertEquals(FluidClasses.WATER_FLOWING, classes.of(Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 3)));
		assertEquals(FluidClasses.LAVA_SOURCE, classes.of(Blocks.LAVA.defaultBlockState()));
		assertEquals(FluidClasses.LAVA_FLOWING, classes.of(Blocks.LAVA.defaultBlockState().setValue(LiquidBlock.LEVEL, 2)));
	}

	@Test
	void blocksHoldingWaterAreSources() {
		assertEquals(FluidClasses.WATER_SOURCE, classes.of(Blocks.KELP.defaultBlockState()));
		assertEquals(FluidClasses.WATER_SOURCE, classes.of(Blocks.SEAGRASS.defaultBlockState()));
		assertEquals(FluidClasses.WATER_SOURCE,
				classes.of(Blocks.OAK_SLAB.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true)));
	}

	@Test
	void openSpaceIsWhereFlowingWaterMovesIn() {
		assertEquals(FluidClasses.OPEN, classes.of(Blocks.AIR.defaultBlockState()));
		assertEquals(FluidClasses.OPEN, classes.of(Blocks.SHORT_GRASS.defaultBlockState()));
		assertTrue(FluidClasses.isSolid(classes.of(Blocks.LADDER.defaultBlockState())));
	}

	@Test
	void waterloggableBlocksNeverTakeFlowingWater() {
		// Checked before any tag is asked.
		assertFalse(FluidClasses.holdsFlowingWater(Blocks.LADDER.defaultBlockState()));
		assertFalse(FluidClasses.holdsFlowingWater(Blocks.OAK_SLAB.defaultBlockState()));
	}

	@Test
	void solidBlocksCarryTheDeepestLayerTheBlastBreaksThemIn() {
		assertEquals(FluidClasses.solid(2), classes.of(Blocks.STONE.defaultBlockState()));
		assertEquals(FluidClasses.solid(2), classes.of(Blocks.DEEPSLATE.defaultBlockState()));
		assertEquals(FluidClasses.solid(3), classes.of(Blocks.IRON_ORE.defaultBlockState()));
		assertEquals(FluidClasses.solid(4), classes.of(Blocks.GRAVEL.defaultBlockState()));
		assertEquals(FluidClasses.SOLID, classes.of(Blocks.OBSIDIAN.defaultBlockState()));
		assertEquals(-1, FluidClasses.deepestLayer(FluidClasses.SOLID));
		assertEquals(4, FluidClasses.deepestLayer(classes.of(Blocks.DIRT.defaultBlockState())));
	}
}
