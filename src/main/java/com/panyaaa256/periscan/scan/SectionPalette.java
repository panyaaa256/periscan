package com.panyaaa256.periscan.scan;

import net.minecraft.util.BitStorage;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;

/**
 * Reads a chunk section's blocks as the section keeps them: a palette of the
 * states it holds, and each block's index into it. What a scan makes of a
 * block depends only on its state, so it is worked out once for each state of
 * the palette instead of once for each of the 4096 blocks, and a section
 * whose palette holds nothing a scan looks for is passed over without reading
 * its blocks at all.
 *
 * <p>A palette can keep states none of the section's blocks has any more, so
 * a state in it is only a state the section may have.
 *
 * <p>It keeps what it read last: use one for each thread.
 */
public final class SectionPalette {
	/** The blocks of a section, indexed (y << 8) | (z << 4) | x with coordinates inside the section. */
	public static final int BLOCKS = 4096;
	// The largest palette a section has of its own (8 bits a block). A larger one
	// is the global palette, an index for every state of the game: too many to
	// work out one by one for each section.
	private static final int MAX_SIZE = 256;

	private final BlockState[] states = new BlockState[MAX_SIZE];
	private final int[] indices = new int[BLOCKS];
	private BitStorage storage;

	/** The index of the block in {@link #indices}, with coordinates inside the section. */
	public static int index(int x, int y, int z) {
		return (y << 8) | (z << 4) | x;
	}

	/**
	 * Reads the palette of the section. Returns the number of its states (see
	 * {@link #state}), or -1 when the section uses the global palette: read its
	 * blocks one by one then (LevelChunkSection#getBlockState).
	 */
	public int read(LevelChunkSection section) {
		// One read of the field, so the palette and the indices go together.
		PalettedContainer.Data<BlockState> data = section.getStates().data;
		Palette<BlockState> palette = data.palette();
		int size = palette.getSize();
		if (size > MAX_SIZE || data.storage().getSize() != BLOCKS) {
			storage = null;
			return -1;
		}
		for (int i = 0; i < size; i++) {
			states[i] = palette.valueFor(i);
		}
		storage = data.storage();
		return size;
	}

	/** The state at an index of the palette read last. */
	public BlockState state(int index) {
		return states[index];
	}

	/**
	 * The palette index of every block of the section read last (see
	 * {@link #index}). The array is reused by the next call.
	 */
	public int[] indices() {
		storage.unpack(indices);
		return indices;
	}
}
