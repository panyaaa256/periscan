package com.panyaaa256.periscan.server;

import com.panyaaa256.periscan.compat.ChunkPosCompat;
import com.panyaaa256.periscan.scan.FallingRunTracker.BlockView;
import com.panyaaa256.periscan.scan.FallingRunTracker.RunBlock;
import com.panyaaa256.periscan.scan.SectionPalette;
import com.panyaaa256.periscan.zone.ZoneLayout;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.Arrays;
import java.util.List;

/**
 * How each block of the scanned chunks takes part in falling-block runs, kept
 * by the server for the chunks the trench strips cross. Runs span the whole
 * region and most of its chunks are not loaded (they were only held while they
 * were read: see ChunkReader), so the lines are recomputed from this instead
 * of from the world.
 *
 * <p>Only the blocks of the given areas (the strips) are kept: in each chunk,
 * the columns of the smallest box around its part of them. Two bits per block,
 * by section; a section whose kept blocks all take part the same way (all air,
 * all water, all stone, ...) shares one array for that way with every other
 * such section, so it takes no room of its own.
 */
final class RunBlockCache implements BlockView {
	private static final RunBlock[] RUN_BLOCKS = RunBlock.values();
	private static final int BITS = 2;
	private static final int MASK = (1 << BITS) - 1;
	private static final int PER_WORD = Long.SIZE / BITS;
	// The section of each run block alone, shared by every section of it. Large
	// enough for the box of a whole chunk; never changed: update copies one
	// before changing a block of it.
	private static final long[][] UNIFORM = new long[RUN_BLOCKS.length][];

	static {
		for (RunBlock block : RUN_BLOCKS) {
			long word = 0;
			for (int i = 0; i < PER_WORD; i++) {
				word |= (long) block.ordinal() << (i * BITS);
			}
			long[] section = new long[SectionPalette.BLOCKS / PER_WORD];
			Arrays.fill(section, word);
			UNIFORM[block.ordinal()] = section;
		}
	}

	/**
	 * A stored chunk: the box of columns kept (in chunk coordinates, minX to
	 * minX + width - 1 and so on) and the packed run blocks of its sections,
	 * lowest first, each layer by layer, row by row (Z), block by block (X).
	 * kinds has a bit for each run block (by ordinal) a section may hold. The
	 * arrays are filled in by storeChunk and changed by update.
	 */
	private static final class Chunk {
		final int minX;
		final int minZ;
		final int width;
		final int depth;
		final long[][] sections;
		final byte[] kinds;

		Chunk(int minX, int minZ, int width, int depth, int sectionCount) {
			this.minX = minX;
			this.minZ = minZ;
			this.width = width;
			this.depth = depth;
			this.sections = new long[sectionCount][];
			this.kinds = new byte[sectionCount];
		}

		boolean keeps(int localX, int localZ) {
			return localX >= minX && localX < minX + width && localZ >= minZ && localZ < minZ + depth;
		}

		int index(int localX, int localY, int localZ) {
			return (localY * depth + localZ - minZ) * width + localX - minX;
		}

		int words() {
			return (16 * width * depth + PER_WORD - 1) / PER_WORD;
		}
	}

	private final int minY;
	private final int maxY;
	private final List<ZoneLayout.Rect> areas;
	// The sections kept for each chunk: those holding a layer from minY to maxY.
	private final int minSectionY;
	private final int sectionCount;
	// Chunk key (a ChunkPos long) to the chunk's kept blocks.
	private final Long2ObjectOpenHashMap<Chunk> chunks = new Long2ObjectOpenHashMap<>();
	// The chunk looked up last (see chunk): a recomputed line walks it block by block.
	private long lastKey = Long.MIN_VALUE;
	private Chunk lastChunk;
	// For storeChunk: the section being read and the run block of each state of its palette.
	private final SectionPalette palette = new SectionPalette();
	private final byte[] paletteBlocks = new byte[SectionPalette.MAX_SIZE];

	/** Keeps the blocks of the areas (block coordinates), from minY to maxY. */
	RunBlockCache(int minY, int maxY, List<ZoneLayout.Rect> areas) {
		this.minY = minY;
		this.maxY = maxY;
		this.areas = List.copyOf(areas);
		this.minSectionY = minY >> 4;
		// None when the minimum scanned Y is set above the maximum.
		this.sectionCount = minY > maxY ? 0 : (maxY >> 4) - minSectionY + 1;
	}

	/**
	 * Remembers the run blocks of a scanned chunk, given as its sections (lowest
	 * first, starting at section chunkMinSectionY; a null section is air). A
	 * chunk outside the areas is not stored.
	 */
	void storeChunk(int chunkX, int chunkZ, LevelChunkSection[] sections, int chunkMinSectionY) {
		long key = ChunkPosCompat.chunkKey(chunkX, chunkZ);
		Chunk chunk = box(chunkX, chunkZ);
		lastKey = Long.MIN_VALUE;
		if (chunk == null) {
			chunks.remove(key);
			return;
		}
		for (int i = 0; i < sectionCount; i++) {
			// The chunk's section at the i-th section kept here.
			int index = minSectionY + i - chunkMinSectionY;
			chunk.sections[i] = pack(chunk, i, index >= 0 && index < sections.length ? sections[index] : null);
		}
		chunks.put(key, chunk);
	}

	/** The box of the chunk's columns in the areas, with no sections yet; null if there are none. */
	private Chunk box(int chunkX, int chunkZ) {
		int originX = chunkX << 4;
		int originZ = chunkZ << 4;
		int minX = 16;
		int minZ = 16;
		int maxX = -1;
		int maxZ = -1;
		for (ZoneLayout.Rect area : areas) {
			if (area.valid() && area.intersectsChunk(originX, originZ)) {
				minX = Math.min(minX, Math.max(area.minX() - originX, 0));
				minZ = Math.min(minZ, Math.max(area.minZ() - originZ, 0));
				maxX = Math.max(maxX, Math.min(area.maxX() - originX, 15));
				maxZ = Math.max(maxZ, Math.min(area.maxZ() - originZ, 15));
			}
		}
		if (maxX < minX) {
			return null;
		}
		return new Chunk(minX, minZ, maxX - minX + 1, maxZ - minZ + 1, sectionCount);
	}

	/**
	 * The kept run blocks of a section (the chunk's i-th), as UNIFORM's shared
	 * array when they are all the same; sets the kinds of the section.
	 */
	private long[] pack(Chunk chunk, int i, LevelChunkSection section) {
		if (section == null || section.hasOnlyAir()) {
			chunk.kinds[i] = (byte) (1 << RunBlock.SKIPS.ordinal());
			return UNIFORM[RunBlock.SKIPS.ordinal()];
		}
		int size = palette.read(section);
		boolean uniform = true;
		for (int entry = 0; entry < size; entry++) {
			paletteBlocks[entry] = (byte) RunBlock.of(palette.state(entry)).ordinal();
			uniform &= paletteBlocks[entry] == paletteBlocks[0];
		}
		if (uniform) {
			chunk.kinds[i] = (byte) (1 << paletteBlocks[0]);
			return UNIFORM[paletteBlocks[0]];
		}
		int[] indices = palette.unpackIndices();
		long[] packed = new long[chunk.words()];
		int kinds = 0;
		int index = 0;
		for (int y = 0; y < 16; y++) {
			for (int z = chunk.minZ; z < chunk.minZ + chunk.depth; z++) {
				for (int x = chunk.minX; x < chunk.minX + chunk.width; x++) {
					int block = paletteBlocks[indices[SectionPalette.index(x, y, z)]];
					packed[index / PER_WORD] |= (long) block << (index % PER_WORD * BITS);
					kinds |= 1 << block;
					index++;
				}
			}
		}
		chunk.kinds[i] = (byte) kinds;
		// The palette may hold states the kept blocks do not have.
		return Integer.bitCount(kinds) == 1 ? UNIFORM[Integer.numberOfTrailingZeros(kinds)] : packed;
	}

	/** Updates a changed block of a stored chunk; other positions are ignored. */
	void update(int x, int y, int z, BlockState state) {
		Chunk chunk = chunk(x, z);
		if (chunk == null || y < minY || y > maxY || !chunk.keeps(x & 15, z & 15)) {
			return;
		}
		int section = (y >> 4) - minSectionY;
		int index = chunk.index(x & 15, y & 15, z & 15);
		int block = RunBlock.of(state).ordinal();
		long[] packed = chunk.sections[section];
		int was = get(packed, index);
		if (was == block) {
			return;
		}
		if (packed == UNIFORM[was]) {
			packed = Arrays.copyOf(packed, chunk.words());
			chunk.sections[section] = packed;
		}
		set(packed, index, block);
		// The kind it was may still be elsewhere in the section.
		chunk.kinds[section] |= (byte) (1 << block);
	}

	/**
	 * The run block at the position, or null if it is not kept: its chunk is not
	 * stored (not scanned yet), or it lies outside the areas or the height.
	 */
	@Override
	public RunBlock at(int x, int y, int z) {
		Chunk chunk = chunk(x, z);
		if (chunk == null || y < minY || y > maxY || !chunk.keeps(x & 15, z & 15)) {
			return null;
		}
		return RUN_BLOCKS[get(chunk.sections[(y >> 4) - minSectionY], chunk.index(x & 15, y & 15, z & 15))];
	}

	/** Whether the section may hold the run block: false for a stored section without one. */
	@Override
	public boolean mayHave(int x, int y, int z, RunBlock block) {
		Chunk chunk = chunk(x, z);
		if (chunk == null || y < minY || y > maxY) {
			return true;
		}
		return (chunk.kinds[(y >> 4) - minSectionY] & (1 << block.ordinal())) != 0;
	}

	/** The stored chunk holding the block column, or null; the one looked up last is kept at hand. */
	private Chunk chunk(int x, int z) {
		long key = ChunkPosCompat.chunkKey(x >> 4, z >> 4);
		if (key != lastKey) {
			lastKey = key;
			lastChunk = chunks.get(key);
		}
		return lastChunk;
	}

	private static int get(long[] packed, int index) {
		return (int) (packed[index / PER_WORD] >>> (index % PER_WORD * BITS)) & MASK;
	}

	private static void set(long[] packed, int index, int block) {
		int shift = index % PER_WORD * BITS;
		packed[index / PER_WORD] = packed[index / PER_WORD] & ~((long) MASK << shift) | ((long) block << shift);
	}
}
