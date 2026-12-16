package com.panyaaa256.periscan.scan;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;

import java.util.ArrayList;
import java.util.List;

/** Chunk sections for tests, without a world. Call once the game is bootstrapped. */
public final class TestSections {
	private TestSections() {
	}

	/** An empty section (only air), without biomes. */
	public static LevelChunkSection empty() {
		return new LevelChunkSection(new PalettedContainer<>(Blocks.AIR.defaultBlockState(),
				Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY)), null);
	}

	/** Empty sections for a chunk. */
	public static LevelChunkSection[] chunk(int sections) {
		LevelChunkSection[] chunk = new LevelChunkSection[sections];
		for (int i = 0; i < sections; i++) {
			chunk[i] = empty();
		}
		return chunk;
	}

	/** A section with more states than a palette of its own holds, so it uses the global one. */
	public static LevelChunkSection global() {
		LevelChunkSection section = empty();
		List<BlockState> states = new ArrayList<>();
		for (BlockState state : Block.BLOCK_STATE_REGISTRY) {
			if (!state.isAir()) {
				states.add(state);
			}
			if (states.size() == 600) {
				break;
			}
		}
		for (int i = 0; i < states.size(); i++) {
			section.setBlockState(i & 15, i >> 8, (i >> 4) & 15, states.get(i), false);
		}
		return section;
	}
}
