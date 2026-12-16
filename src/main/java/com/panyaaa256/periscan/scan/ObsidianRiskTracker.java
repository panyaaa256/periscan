package com.panyaaa256.periscan.scan;

import com.panyaaa256.periscan.obsidian.FluidClasses;
import com.panyaaa256.periscan.obsidian.ObsidianRiskSolver;
import com.panyaaa256.periscan.obsidian.RiskVolume;
import com.panyaaa256.periscan.zone.ZoneLayout;
import it.unimi.dsi.fastutil.longs.Long2LongLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * Keeps the obsidian prediction of the eater area up to date.
 *
 * <p>Only the eater area matters: the eater digs nothing else, so blocks
 * outside it are left out ({@link FluidClasses#UNKNOWN}, which water does not
 * flow through) and its changes are not taken in. The eater area is worked
 * out in square areas of {@link #AREA_CHUNKS} chunks. An area's lava depends
 * on the blocks around it as far as water can come from (its margin), so
 * working out an area needs the chunks of the area and its margin, as
 * {@link FluidClasses} (see {@link #extract}). The tracker
 * keeps the most recently used chunks; the caller loads the others (see
 * {@link #missingChunks}) and runs the solver ({@link #work}, then
 * {@link #apply}), off the server thread if it likes.
 *
 * <p>A block change marks the areas around it to be worked out again, once
 * the changes there have settled for a while: a running eater changes blocks
 * all the time.
 *
 * <p>Use a tracker on one thread at a time, but {@link #extract}: it changes
 * nothing in the tracker, so chunks may be classed on any thread. It reads
 * their sections through palettes kept for each thread (where the scanners
 * keep one each, as they are used on one thread).
 */
public final class ObsidianRiskTracker {
	/** Side of an area, in chunks. */
	public static final int AREA_CHUNKS = 16;
	// An area waits until no block around it changed for this long...
	private static final long QUIET_TICKS = 60;
	// ...or until it has waited this long since its first change.
	private static final long MAX_WAIT_TICKS = 600;
	private static final byte[] NO_DATA = new byte[0];
	// For extract, which may run on any thread (see the class comment): the
	// section being read, and the class of each state of its palette.
	private static final ThreadLocal<SectionPalette> PALETTE = ThreadLocal.withInitial(SectionPalette::new);
	private static final ThreadLocal<byte[]> PALETTE_CLASSES = ThreadLocal.withInitial(() -> new byte[SectionPalette.MAX_SIZE]);

	// The eater area, in blocks (inclusive).
	private final int minX;
	private final int minZ;
	private final int maxX;
	private final int maxZ;
	private final FluidClasses classes;
	private final ObsidianRiskSolver.Settings settings;
	// Heights of the blocks kept for each chunk (inclusive).
	private final int minY;
	private final int maxY;
	private final int cacheCapacity;

	private final ChunkIndexedPositions highlights = new ChunkIndexedPositions();
	// Classes of the most recently used chunks (chunk key to 256 bytes per layer
	// from minY), or NO_DATA for chunks that have none (not generated).
	private final Long2ObjectLinkedOpenHashMap<byte[]> chunks = new Long2ObjectLinkedOpenHashMap<>();
	// The classes of the kept chunks the area taken last reads, until its result
	// is applied: a block change copies them before changing them (see work).
	private final ReferenceOpenHashSet<byte[]> frozen = new ReferenceOpenHashSet<>();
	// Areas to work out (area key), with the tick of their first and last change.
	private final Long2LongLinkedOpenHashMap firstChange = new Long2LongLinkedOpenHashMap();
	private final Long2LongLinkedOpenHashMap lastChange = new Long2LongLinkedOpenHashMap();

	/**
	 * @param minX      the eater area's blocks (inclusive)
	 * @param levelMinY lowest Y of the level
	 * @param levelMaxY highest Y of the level
	 */
	public ObsidianRiskTracker(int minX, int minZ, int maxX, int maxZ,
			FluidClasses classes, ObsidianRiskSolver.Settings settings, int levelMinY, int levelMaxY) {
		if (minX > maxX || minZ > maxZ) {
			throw new IllegalArgumentException("empty eater area");
		}
		this.minX = minX;
		this.minZ = minZ;
		this.maxX = maxX;
		this.maxZ = maxZ;
		this.classes = classes;
		this.settings = settings;
		this.minY = Math.max(levelMinY, settings.lowestY());
		this.maxY = Math.min(levelMaxY, Math.max(settings.sweeperY(), minY));
		int side = AREA_CHUNKS + 2 * marginChunks();
		// The chunks of an area and its margin, and those of the next area beside it.
		this.cacheCapacity = 2 * side * side;
		markAll();
	}

	/**
	 * Whether the prediction is worked out for scans of the dimension: only in
	 * the Overworld can the eater's water turn lava to obsidian.
	 */
	public static boolean appliesTo(ResourceKey<Level> dimension) {
		return Level.OVERWORLD.equals(dimension);
	}

	/** Lava sources at risk (BlockPos longs), with their per-chunk index and change record. */
	public ChunkIndexedPositions highlights() {
		return highlights;
	}

	public FluidClasses classes() {
		return classes;
	}

	/** Lowest Y (inclusive) of the layers {@link #extract} keeps. */
	public int minY() {
		return minY;
	}

	/** Highest Y (inclusive) of the layers {@link #extract} keeps. */
	public int maxY() {
		return maxY;
	}

	/** Whether the column is in the eater area, the only one the tracker takes changes of. */
	public boolean containsColumn(int x, int z) {
		return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
	}

	/** Marks every area of the eater area to be worked out now. */
	public void markAll() {
		for (int areaX = 0; areaX <= (maxChunkX() - minChunkX()) / AREA_CHUNKS; areaX++) {
			for (int areaZ = 0; areaZ <= (maxChunkZ() - minChunkZ()) / AREA_CHUNKS; areaZ++) {
				long key = key(areaX, areaZ);
				firstChange.put(key, Long.MIN_VALUE / 2);
				lastChange.put(key, Long.MIN_VALUE / 2);
			}
		}
	}

	/** Whether some area waits to be worked out. */
	public boolean hasPendingAreas() {
		return !firstChange.isEmpty();
	}

	/**
	 * Takes in a changed block: the kept chunk is updated, lava that is no
	 * longer lava stops being highlighted right away, and the areas whose
	 * water could reach the block are marked to be worked out again.
	 */
	public void onBlockChanged(int x, int y, int z, BlockState state, long tick) {
		// Blocks above the first pass, below the kept layers or outside the eater area change nothing.
		if (y < minY || y > maxY || !containsColumn(x, z)) {
			return;
		}
		int chunkX = x >> 4;
		int chunkZ = z >> 4;
		byte cls = classes.of(state);
		long pos = BlockPos.asLong(x, y, z);
		if (cls != FluidClasses.LAVA_SOURCE) {
			highlights.remove(pos);
		}
		long chunk = chunkKey(chunkX, chunkZ);
		byte[] data = chunks.get(chunk);
		if (data != null && data != NO_DATA) {
			int index = index(x, y, z);
			if (data[index] == cls) {
				return; // nothing water cares about changed
			}
			if (frozen.contains(data)) {
				// The solver may be reading these classes: change a copy.
				data = data.clone();
				chunks.put(chunk, data);
			}
			data[index] = cls;
		}
		markAround(chunkX, chunkZ, tick);
	}

	/**
	 * Takes in a chunk whose blocks may all have changed, such as a chunk that
	 * was not generated when it was read: its kept classes are dropped, so the
	 * chunk is read again, and the areas its water could reach are marked to
	 * be worked out again. Chunks outside the eater area change nothing.
	 */
	public void chunkChanged(int chunkX, int chunkZ, long tick) {
		if (chunkX < minChunkX() || chunkX > maxChunkX() || chunkZ < minChunkZ() || chunkZ > maxChunkZ()) {
			return;
		}
		// The area being worked out keeps the classes it took (see work).
		chunks.remove(chunkKey(chunkX, chunkZ));
		markAround(chunkX, chunkZ, tick);
	}

	/** Marks the areas whose water could reach the chunk to be worked out again. */
	private void markAround(int chunkX, int chunkZ, long tick) {
		int fromX = Math.floorDiv(Math.max(chunkX - marginChunks(), minChunkX()) - minChunkX(), AREA_CHUNKS);
		int toX = Math.floorDiv(Math.min(chunkX + marginChunks(), maxChunkX()) - minChunkX(), AREA_CHUNKS);
		int fromZ = Math.floorDiv(Math.max(chunkZ - marginChunks(), minChunkZ()) - minChunkZ(), AREA_CHUNKS);
		int toZ = Math.floorDiv(Math.min(chunkZ + marginChunks(), maxChunkZ()) - minChunkZ(), AREA_CHUNKS);
		for (int areaX = fromX; areaX <= toX; areaX++) {
			for (int areaZ = fromZ; areaZ <= toZ; areaZ++) {
				long key = key(areaX, areaZ);
				firstChange.putIfAbsent(key, tick);
				lastChange.put(key, tick);
			}
		}
	}

	/**
	 * Takes the next area due to be worked out, or returns -1 when none is due.
	 * A change around it after this marks it again.
	 */
	public long nextArea(long tick) {
		for (var it = firstChange.long2LongEntrySet().fastIterator(); it.hasNext(); ) {
			var entry = it.next();
			long key = entry.getLongKey();
			if (tick - lastChange.get(key) >= QUIET_TICKS || tick - entry.getLongValue() >= MAX_WAIT_TICKS) {
				it.remove();
				lastChange.remove(key);
				return key;
			}
		}
		return -1;
	}

	/** The chunks (chunk keys) the area needs that are not kept. */
	public LongArrayList missingChunks(long area) {
		LongArrayList missing = new LongArrayList();
		forEachChunk(area, true, (chunkX, chunkZ) -> {
			long key = chunkKey(chunkX, chunkZ);
			byte[] data = chunks.getAndMoveToLast(key);
			if (data == null) {
				missing.add(key);
			}
		});
		return missing;
	}

	/**
	 * Keeps a chunk's classes, as {@link #extract} made them, or null for a
	 * chunk without blocks (not generated, or unreadable).
	 */
	public void putChunk(long chunkKey, byte[] data) {
		chunks.putAndMoveToLast(chunkKey, data == null ? NO_DATA : data);
		while (chunks.size() > cacheCapacity) {
			chunks.removeFirst();
		}
	}

	/**
	 * The classes of a chunk's blocks between {@link #minY} and {@link #maxY},
	 * 256 bytes per layer. The sections are the chunk's, lowest first, starting
	 * at section minSectionY; a missing section is air. Only reads the
	 * sections, so it can run off the server thread on sections no one else
	 * changes.
	 */
	public byte[] extract(LevelChunkSection[] sections, int minSectionY) {
		byte[] data = new byte[(maxY - minY + 1) << 8];
		SectionPalette palette = PALETTE.get();
		byte[] paletteClasses = PALETTE_CLASSES.get();
		for (int sectionY = minY >> 4; sectionY <= maxY >> 4; sectionY++) {
			int index = sectionY - minSectionY;
			LevelChunkSection section = index >= 0 && index < sections.length ? sections[index] : null;
			if (section == null || section.hasOnlyAir()) {
				continue; // OPEN is 0
			}
			// The section's layers between minY and maxY.
			int fromY = Math.max(minY, sectionY << 4);
			int toY = Math.min(maxY, (sectionY << 4) + 15);
			int size = palette.read(section);
			boolean uniform = true;
			for (int i = 0; i < size; i++) {
				paletteClasses[i] = classes.of(palette.state(i));
				uniform &= paletteClasses[i] == paletteClasses[0];
			}
			if (uniform) {
				Arrays.fill(data, (fromY - minY) << 8, (toY - minY + 1) << 8, paletteClasses[0]);
				continue;
			}
			// A layer of the section and of the data are both indexed (z << 4) | x.
			int[] indices = palette.unpackIndices();
			for (int y = fromY; y <= toY; y++) {
				int base = (y - minY) << 8;
				int layer = (y & 15) << 8;
				for (int i = 0; i < 256; i++) {
					data[base | i] = paletteClasses[indices[layer | i]];
				}
			}
		}
		return data;
	}

	/** A kept chunk's classes, as {@link #extract} made them. */
	private record ChunkClasses(int chunkX, int chunkZ, byte[] classes) {
	}

	/**
	 * The work of one area, for {@link ObsidianRiskSolver#solve}: the classes of
	 * the kept chunks in the box of the area and its margin (cut to the eater
	 * area), between minY and maxY, and the core whose lava it finds. The
	 * classes stay as they were when the area was taken (see {@link #work}), so
	 * it can be worked out off the server thread. They are the tracker's own,
	 * so the work does not hand them out: a change to them would get past the
	 * copy a block change makes.
	 */
	public static final class AreaWork {
		private final long area;
		private final ObsidianRiskSolver.Settings settings;
		private final ZoneLayout.Rect box;
		private final ZoneLayout.Rect core;
		private final int minY;
		private final int maxY;
		private final List<ChunkClasses> chunks;

		private AreaWork(long area, ObsidianRiskSolver.Settings settings, ZoneLayout.Rect box, ZoneLayout.Rect core,
				int minY, int maxY, List<ChunkClasses> chunks) {
			this.area = area;
			this.settings = settings;
			this.box = box;
			this.core = core;
			this.minY = minY;
			this.maxY = maxY;
			this.chunks = chunks;
		}

		/** The area worked out (area key, as {@link #nextArea} returns it). */
		public long area() {
			return area;
		}

		/** {@link #solve(IntConsumer)}, without being told of the passes. */
		public LongOpenHashSet solve() {
			return solve(top -> {
			});
		}

		/**
		 * The lava sources at risk in the core, as BlockPos longs, telling onPass
		 * the Y of each pass's highest layer as the pass starts.
		 */
		public LongOpenHashSet solve(IntConsumer onPass) {
			return ObsidianRiskSolver.solve(buildVolume(), settings,
					core.minX(), core.minZ(), core.maxX(), core.maxZ(), onPass);
		}

		/**
		 * Copies the classes into a new volume of the box, the parts without a
		 * kept chunk {@link FluidClasses#UNKNOWN}. It copies the whole box each
		 * time, so {@link #solve} makes it once, on the solver's thread.
		 */
		RiskVolume buildVolume() {
			RiskVolume volume = new RiskVolume(box.minX(), minY, box.minZ(),
					box.maxX() - box.minX() + 1, maxY - minY + 1, box.maxZ() - box.minZ() + 1);
			for (ChunkClasses chunk : chunks) {
				volume.putChunk(chunk.chunkX(), chunk.chunkZ(), minY, chunk.classes());
			}
			return volume;
		}

		/** The core whose lava the work finds, in blocks (inclusive). */
		ZoneLayout.Rect core() {
			return core;
		}
	}

	/**
	 * Takes the area's blocks for the solver, once none is missing (chunks
	 * dropped since count as having no blocks). Nothing is copied here: the
	 * work reads the kept chunks' classes, and until {@link #apply}, a block
	 * change copies its chunk's classes before changing them. One area is
	 * worked out at a time: taking an area ends the work of the one before,
	 * so take it once that work is done.
	 */
	public AreaWork work(long area) {
		int areaMinChunkX = minChunkX() + areaX(area) * AREA_CHUNKS;
		int areaMinChunkZ = minChunkZ() + areaZ(area) * AREA_CHUNKS;
		int areaMaxChunkX = Math.min(areaMinChunkX + AREA_CHUNKS - 1, maxChunkX());
		int areaMaxChunkZ = Math.min(areaMinChunkZ + AREA_CHUNKS - 1, maxChunkZ());
		int margin = marginChunks();
		// The area and its margin, cut to the eater area: the parts of its chunks outside stay UNKNOWN.
		ZoneLayout.Rect box = blocksOf(areaMinChunkX - margin, areaMinChunkZ - margin,
				areaMaxChunkX + margin, areaMaxChunkZ + margin);
		ZoneLayout.Rect core = blocksOf(areaMinChunkX, areaMinChunkZ, areaMaxChunkX, areaMaxChunkZ);
		frozen.clear();
		List<ChunkClasses> kept = new ArrayList<>();
		forEachChunk(area, true, (chunkX, chunkZ) -> {
			byte[] data = chunks.get(chunkKey(chunkX, chunkZ));
			if (data != null && data != NO_DATA) {
				frozen.add(data);
				kept.add(new ChunkClasses(chunkX, chunkZ, data));
			}
		});
		return new AreaWork(area, settings, box, core, minY, maxY, List.copyOf(kept));
	}

	/** The blocks of the chunks from (fromChunkX, fromChunkZ) to (toChunkX, toChunkZ), cut to the eater area. */
	private ZoneLayout.Rect blocksOf(int fromChunkX, int fromChunkZ, int toChunkX, int toChunkZ) {
		return new ZoneLayout.Rect(Math.max(fromChunkX << 4, minX), Math.max(fromChunkZ << 4, minZ),
				Math.min((toChunkX << 4) + 15, maxX), Math.min((toChunkZ << 4) + 15, maxZ));
	}

	/**
	 * Replaces the highlights of the area's chunks with the lava sources the
	 * work of the area found there, and ends that work. The work saw the blocks
	 * as they were when the area was taken: lava gone since is left out, as
	 * {@link #onBlockChanged} took its highlight away.
	 */
	public void apply(long area, LongOpenHashSet lava) {
		frozen.clear();
		forEachChunk(area, false, (chunkX, chunkZ) -> highlights.removeChunk(chunkX, chunkZ));
		LongIterator it = lava.iterator();
		while (it.hasNext()) {
			long pos = it.nextLong();
			if (isLavaSource(pos)) {
				highlights.add(pos);
			}
		}
	}

	/** Whether the kept chunks have a lava source at the position. */
	private boolean isLavaSource(long pos) {
		int x = BlockPos.getX(pos);
		int y = BlockPos.getY(pos);
		int z = BlockPos.getZ(pos);
		if (y < minY || y > maxY) {
			return false; // not in the kept layers, so not in the classes either
		}
		byte[] data = chunks.get(chunkKey(x >> 4, z >> 4));
		return data != null && data != NO_DATA && data[index(x, y, z)] == FluidClasses.LAVA_SOURCE;
	}

	/** The index of a block in its chunk's classes (see {@link #extract}). */
	private int index(int x, int y, int z) {
		return ((y - minY) << 8) | ((z & 15) << 4) | (x & 15);
	}

	@FunctionalInterface
	private interface ChunkVisitor {
		void visit(int chunkX, int chunkZ);
	}

	/** Visits the area's chunks that hold some of the eater area, with its margin or without. */
	private void forEachChunk(long area, boolean withMargin, ChunkVisitor visitor) {
		int margin = withMargin ? marginChunks() : 0;
		int areaMinChunkX = minChunkX() + areaX(area) * AREA_CHUNKS;
		int areaMinChunkZ = minChunkZ() + areaZ(area) * AREA_CHUNKS;
		int fromX = Math.max(areaMinChunkX - margin, minChunkX());
		int fromZ = Math.max(areaMinChunkZ - margin, minChunkZ());
		int toX = Math.min(areaMinChunkX + AREA_CHUNKS - 1 + margin, maxChunkX());
		int toZ = Math.min(areaMinChunkZ + AREA_CHUNKS - 1 + margin, maxChunkZ());
		for (int chunkX = fromX; chunkX <= toX; chunkX++) {
			for (int chunkZ = fromZ; chunkZ <= toZ; chunkZ++) {
				visitor.visit(chunkX, chunkZ);
			}
		}
	}

	// The eater area's chunks (inclusive).
	private int minChunkX() {
		return minX >> 4;
	}

	private int minChunkZ() {
		return minZ >> 4;
	}

	private int maxChunkX() {
		return maxX >> 4;
	}

	private int maxChunkZ() {
		return maxZ >> 4;
	}

	/** How many chunks around an area its water can come from. */
	private int marginChunks() {
		// Water spreads 7 blocks, and again after each fall into a layer the blast opened.
		int reach = 7 * (settings.deepestLayer() + 1);
		return (reach + 15) / 16;
	}

	private static long key(int areaX, int areaZ) {
		return ((long) areaX << 32) | (areaZ & 0xFFFFFFFFL);
	}

	private static int areaX(long key) {
		return (int) (key >> 32);
	}

	private static int areaZ(long key) {
		return (int) key;
	}

	/** Chunk keys as ChunkIndexedPositions and ChunkPos use them. */
	private static long chunkKey(int chunkX, int chunkZ) {
		return ((long) chunkX << 32) | (chunkZ & 0xFFFFFFFFL);
	}
}
