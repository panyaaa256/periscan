package com.panyaaa256.periscan.obsidian;

import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

import java.util.Arrays;
import java.util.function.Predicate;

/**
 * What a block is to the obsidian prediction, as one byte: open space water
 * can flow into, water, lava, or a solid block with the deepest layer the
 * eater's blast breaks it in (see {@link TntBlast#deepestLayer}).
 *
 * <p>Classes depend only on the block state and the blast height, so they are
 * worked out once per state and kept. Safe to use from any thread: a state
 * worked out twice at once gets the same class both times.
 */
public final class FluidClasses {
	/** Space flowing water can move into (air, grass, torches, ...). */
	public static final byte OPEN = 0;
	/** A water source, a waterlogged block, kelp, seagrass or a bubble column. */
	public static final byte WATER_SOURCE = 1;
	/** Flowing water: open space that already holds water. */
	public static final byte WATER_FLOWING = 2;
	public static final byte LAVA_SOURCE = 3;
	/** Flowing lava. Turns to cobblestone or stone, not obsidian, when water reaches it. */
	public static final byte LAVA_FLOWING = 4;
	/** A block of a chunk not read: nothing flows through it and it holds no lava. */
	public static final byte UNKNOWN = 5;
	/**
	 * Solid blocks are {@code SOLID + 1 + deepest layer}, so SOLID itself is a
	 * block the blast cannot break in any layer.
	 */
	public static final byte SOLID = 16;

	private static final byte NOT_WORKED_OUT = -1;

	private final double blastHeight;
	private final Predicate<BlockState> holdsFlowingWater;
	// Class by block state id, filled in on first use.
	private final byte[] byStateId;

	/** Classes for an eater whose explosions happen the given height above the plane's top surface. */
	public FluidClasses(double blastHeight) {
		this(blastHeight, FluidClasses::holdsFlowingWater);
	}

	/**
	 * Classes deciding with the given test whether flowing water moves into a
	 * block. For tests, where block tags (which the vanilla test uses) are not
	 * bound.
	 */
	public FluidClasses(double blastHeight, Predicate<BlockState> holdsFlowingWater) {
		this.blastHeight = blastHeight;
		this.holdsFlowingWater = holdsFlowingWater;
		this.byStateId = new byte[Block.BLOCK_STATE_REGISTRY.size()];
		Arrays.fill(byStateId, NOT_WORKED_OUT);
	}

	public double blastHeight() {
		return blastHeight;
	}

	/** The class of the block state. */
	public byte of(BlockState state) {
		int id = Block.BLOCK_STATE_REGISTRY.getId(state);
		if (id < 0 || id >= byStateId.length) {
			return classify(state);
		}
		byte cls = byStateId[id];
		if (cls == NOT_WORKED_OUT) {
			cls = classify(state);
			byStateId[id] = cls;
		}
		return cls;
	}

	private byte classify(BlockState state) {
		FluidState fluid = state.getFluidState();
		if (fluid.getType().isSame(Fluids.WATER)) {
			return fluid.isSource() ? WATER_SOURCE : WATER_FLOWING;
		}
		if (fluid.getType().isSame(Fluids.LAVA)) {
			return fluid.isSource() ? LAVA_SOURCE : LAVA_FLOWING;
		}
		if (holdsFlowingWater.test(state)) {
			return OPEN;
		}
		int deepest = TntBlast.deepestLayer(blastHeight, state.getBlock().getExplosionResistance());
		return solid(deepest);
	}

	/** The class of a solid block the blast breaks down to the given layer (-1: in none). */
	public static byte solid(int deepestLayer) {
		return (byte) (SOLID + 1 + Math.min(deepestLayer, TntBlast.MAX_LAYER));
	}

	/** Whether the class is a solid block. */
	public static boolean isSolid(byte cls) {
		return cls >= SOLID;
	}

	/** The deepest layer the blast breaks a solid block of this class in, or -1 for none. */
	public static int deepestLayer(byte cls) {
		return cls - SOLID - 1;
	}

	/** Whether the class holds water: a source or flowing water. */
	public static boolean isWater(byte cls) {
		return cls == WATER_SOURCE || cls == WATER_FLOWING;
	}

	/**
	 * Whether flowing water can move into the block, as vanilla's
	 * FlowingFluid#canHoldFluid decides. Blocks that hold a fluid (waterloggable
	 * blocks, kelp, ...) only take a water source, never flowing water. Water
	 * and lava themselves are classed before this is asked.
	 */
	static boolean holdsFlowingWater(BlockState state) {
		if (state.getBlock() instanceof LiquidBlockContainer) {
			return false;
		}
		// 26.3 listed the blocks fluids wash away in a tag.
		//? if >=26.3 {
		return state.is(BlockTags.WASHED_AWAY_BY_FLUIDS);
		//?} else {
		/*if (state.blocksMotion()) {
			return false;
		}
		return !(state.getBlock() instanceof net.minecraft.world.level.block.DoorBlock)
				&& !state.is(BlockTags.SIGNS)
				&& !state.is(net.minecraft.world.level.block.Blocks.LADDER)
				&& !state.is(net.minecraft.world.level.block.Blocks.SUGAR_CANE)
				&& !state.is(net.minecraft.world.level.block.Blocks.BUBBLE_COLUMN)
				&& !state.is(net.minecraft.world.level.block.Blocks.NETHER_PORTAL)
				&& !state.is(net.minecraft.world.level.block.Blocks.END_PORTAL)
				&& !state.is(net.minecraft.world.level.block.Blocks.END_GATEWAY)
				&& !state.is(net.minecraft.world.level.block.Blocks.STRUCTURE_VOID);
		*///?}
	}
}
