package com.panyaaa256.periscan.scan;

import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import net.minecraft.util.BitStorage;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;

import java.util.Arrays;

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
 * <p>A section on the global palette (an index for every state of the game:
 * too many to work out one by one for each section) is given a palette of its
 * own, of the states its blocks have, read block by block. Such a section
 * holds more than 256 states, which natural terrain hardly ever does, so that
 * slower read is rare; the callers read every section the same way.
 *
 * <p>It keeps what it read last: use one for each thread.
 */
public final class SectionPalette {
	/** The blocks of a section, indexed (y << 8) | (z << 4) | x with coordinates inside the section. */
	public static final int BLOCKS = 4096;
	/** The most states a palette read here holds: one for each block, for a section read block by block. */
	public static final int MAX_SIZE = BLOCKS;
	// The largest palette a section keeps of its own (8 bits a block). A larger
	// one is the global palette.
	private static final int MAX_SECTION_PALETTE = 256;

	// Grown to MAX_SIZE the first time a section is read block by block.
	private BlockState[] states = new BlockState[MAX_SECTION_PALETTE];
	private final int[] indices = new int[BLOCKS];
	// The indices of the section read last, still packed; null when read
	// block by block, as indices already holds them then.
	private BitStorage storage;
	// For a section read block by block: the index each of its states was given.
	private Reference2IntOpenHashMap<BlockState> stateIndices;

	/** The index of the block in {@link #unpackIndices}, with coordinates inside the section. */
	public static int index(int x, int y, int z) {
		return (y << 8) | (z << 4) | x;
	}

	/** Reads the palette of the section. Returns the number of its states (see {@link #state}), at least 1. */
	public int read(LevelChunkSection section) {
		// One read of the field, so the palette and the indices go together.
		PalettedContainer.Data<BlockState> data = section.getStates().data;
		Palette<BlockState> palette = data.palette();
		int size = palette.getSize();
		if (size > MAX_SECTION_PALETTE || data.storage().getSize() != BLOCKS) {
			storage = null;
			return readBlocks(section);
		}
		for (int i = 0; i < size; i++) {
			states[i] = palette.valueFor(i);
		}
		storage = data.storage();
		return size;
	}

	/** Gives the section a palette of the states its blocks have, and fills the indices. */
	private int readBlocks(LevelChunkSection section) {
		if (stateIndices == null) {
			stateIndices = new Reference2IntOpenHashMap<>();
			stateIndices.defaultReturnValue(-1);
			states = Arrays.copyOf(states, MAX_SIZE);
		}
		stateIndices.clear();
		int size = 0;
		for (int i = 0; i < BLOCKS; i++) {
			BlockState state = section.getBlockState(i & 15, i >> 8, (i >> 4) & 15);
			int index = stateIndices.getInt(state);
			if (index < 0) {
				index = size++;
				stateIndices.put(state, index);
				states[index] = state;
			}
			indices[i] = index;
		}
		return size;
	}

	/** The state at an index of the palette read last. */
	public BlockState state(int index) {
		return states[index];
	}

	/**
	 * The palette index of every block of the section read last (see
	 * {@link #index}), unpacked from the section into an array that the next
	 * call reuses: call it once for each section.
	 */
	public int[] unpackIndices() {
		if (storage != null) {
			storage.unpack(indices);
		}
		return indices;
	}
}
