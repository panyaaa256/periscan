package com.panyaaa256.periscan.scan;

import com.panyaaa256.periscan.PeriDimension;
import com.panyaaa256.periscan.zone.ScanSettings;
import com.panyaaa256.periscan.zone.Zone;
import com.panyaaa256.periscan.zone.ZoneLayout;
import com.panyaaa256.periscan.zone.ZoneMatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Decides which blocks each zone highlights in one scan: the zone layout of the
 * perimeter and the matchers compiled from the scan settings. The client's own
 * scan and the server's both use it.
 *
 * <p>Whether a zone's matcher highlights a block depends on its state alone
 * (and, for the lane entries of the trench inner zone, on its column), so the
 * scanner works it out once for each state and keeps it (see
 * {@link #stateBits}), and scans a chunk section by section through their
 * palettes (see {@link SectionPalette}). The states are worked out again once
 * the world's tags change (see {@link #tagsChanged}). Use a scanner on one
 * thread at a time.
 */
public final class ZoneScanner {
	// Height of the bottom trench zone: the layers just above the bedrock floor
	// (PeriDimension.scanFloorY), whatever the scan's Y bounds.
	private static final int BOTTOM_TRENCH_LAYERS = 2;
	// The bits of stateBits: one for each zone whose matcher highlights the state
	// in every column (Zone#mask), and LANE_BIT when the trench inner zone's lane
	// entries take it. They are kept in a byte each, below its sign bit, so that
	// no state's bits are NOT_WORKED_OUT: at most 6 zones (checked below).
	private static final int ZONE_BITS = (1 << Zone.VALUES.length) - 1;
	private static final int LANE_BIT = 1 << Zone.VALUES.length;
	private static final int TRENCH_INNER = Zone.TRENCH_INNER.mask();
	private static final int BOTTOM_TRENCH = Zone.BOTTOM_TRENCH.mask();
	private static final byte NOT_WORKED_OUT = -1;

	static {
		if (LANE_BIT > Byte.MAX_VALUE) {
			throw new IllegalStateException(Zone.VALUES.length + " zones do not fit the byte of stateBits");
		}
	}
	// Counts the times the world's tags changed, so the scanners work their states out again.
	private static final AtomicInteger TAGS = new AtomicInteger();

	/** Receives the highlighted blocks (BlockPos longs) of each zone. */
	@FunctionalInterface
	public interface Sink {
		void add(Zone zone, long pos);
	}

	private final ZoneLayout layout;
	private final ScanSettings settings;
	private final EnumMap<Zone, ZoneMatcher> matchers = new EnumMap<>(Zone.class);
	// Whether the layers of the bottom trench zone belong to it instead of the
	// trench inner zone: not while it is disabled, nor in a dimension without a
	// known floor (see PeriDimension); the trench inner zone then covers them too.
	private final boolean bottomTrench;
	// Lowest layer of the bottom trench zone, when there is one.
	private final int bottomTrenchMinY;
	// stateBits of each block state, by its id; NOT_WORKED_OUT until it is.
	private final byte[] stateBits = new byte[Block.BLOCK_STATE_REGISTRY.size()];
	// The TAGS the states were worked out for.
	private int stateBitsTags;
	// For scanChunk: the zone bits (and LANE_BIT) each column of the chunk takes,
	// indexed (localX << 4) | localZ, the stateBits of the section's palette, and
	// the section's blocks.
	private final int[] columnBits = new int[256];
	private final int[] paletteBits = new int[SectionPalette.MAX_SIZE];
	private final SectionPalette palette = new SectionPalette();

	/**
	 * Compiles the scan of the perimeter between the given corners (chunk
	 * coordinates, outermost rectangle) in the given dimension. Unparsable
	 * config entries are appended to invalidEntries.
	 */
	public ZoneScanner(ResourceKey<Level> dimension, ChunkPos a, ChunkPos b, ScanSettings settings,
			List<String> invalidEntries) {
		this.settings = settings;
		this.layout = ZoneLayout.of(a, b, ZoneLayout.Settings.from(settings));
		PeriDimension known = PeriDimension.of(dimension);
		this.bottomTrench = settings.trenches() != null && settings.trenches().bottom() && known != null;
		this.bottomTrenchMinY = known != null ? known.scanFloorY() : 0;
		for (Zone zone : Zone.VALUES) {
			ZoneMatcher matcher = zone.compileMatcher(settings, layout, invalidEntries);
			if (matcher != null) {
				matchers.put(zone, matcher);
			}
		}
		Arrays.fill(stateBits, NOT_WORKED_OUT);
		stateBitsTags = TAGS.get();
	}

	/**
	 * The world's tags changed (data packs were reloaded, or the client got
	 * the server's): the scanners work out again which zones highlight each
	 * state, as a tag may now hold other blocks.
	 */
	public static void tagsChanged() {
		TAGS.incrementAndGet();
	}

	public ZoneLayout layout() {
		return layout;
	}

	/** The settings the scan was compiled from. */
	public ScanSettings settings() {
		return settings;
	}

	/** The zone's matcher, or null for a trench zone of a scan without trenches. */
	public ZoneMatcher matcher(Zone zone) {
		return matchers.get(zone);
	}

	/** Whether the layer belongs to the bottom trench zone (never while it is disabled). */
	public boolean inBottomTrench(int y) {
		return bottomTrench && y >= bottomTrenchMinY && y < bottomTrenchMinY + BOTTOM_TRENCH_LAYERS;
	}

	/**
	 * Marks the falling-run lines of the chunk between minY and maxY, leaving
	 * out the layers of the bottom trench zone: they are not the trench inner
	 * zone's. See {@link FallingRunTracker#markChunk} for countsOnly.
	 */
	public void markFallingRuns(FallingRunTracker runs, int chunkX, int chunkZ, int minY, int maxY,
			FallingRunTracker.BlockView view, boolean countsOnly) {
		List<ZoneLayout.TrenchStrip> strips = layout.trenchStrips();
		if (!bottomTrench) {
			runs.markChunk(strips, chunkX, chunkZ, minY, maxY, view, countsOnly);
			return;
		}
		// An empty range (min above max) marks nothing.
		runs.markChunk(strips, chunkX, chunkZ, minY, Math.min(maxY, bottomTrenchMinY - 1), view, countsOnly);
		runs.markChunk(strips, chunkX, chunkZ, Math.max(minY, bottomTrenchMinY + BOTTOM_TRENCH_LAYERS), maxY, view,
				countsOnly);
	}

	/** Marks the falling-run lines through a changed block, like {@link #markFallingRuns} does for a chunk. */
	public void markFallingRun(FallingRunTracker runs, int x, int y, int z, int minY, int maxY) {
		if (!inBottomTrench(y)) {
			runs.markPosition(layout.trenchStrips(), x, y, z, minY, maxY);
		}
	}

	/**
	 * The config entries naming tags the world does not have (usually a typo,
	 * e.g. "#minecraft:wall" for "#minecraft:walls"): such tags match nothing.
	 * On a client the server sends the world's tags on join, so only known
	 * tags are bound there too.
	 */
	public List<String> unknownTags() {
		Map<TagKey<Block>, String> tags = new LinkedHashMap<>();
		for (ZoneMatcher matcher : matchers.values()) {
			matcher.collectTags(tags);
		}
		List<String> unknown = new ArrayList<>();
		tags.forEach((tag, entry) -> {
			if (BuiltInRegistries.BLOCK.get(tag).isEmpty()) {
				unknown.add(entry);
			}
		});
		return unknown;
	}

	/** Lowest Y (inclusive) any scan covers: the bedrock floor is skipped where it is known. */
	public static int floorY(Level level) {
		PeriDimension dimension = PeriDimension.of(level.dimension());
		return dimension == null ? level.getMinY() : Math.max(level.getMinY(), dimension.scanFloorY());
	}

	/** Lowest scanned Y (inclusive), from the settings, but never below the floor. */
	public int minY(Level level) {
		return minY(floorY(level));
	}

	/** Lowest scanned Y (inclusive) above the given floor (see {@link #floorY}). */
	public int minY(int floorY) {
		return Math.max(floorY, settings.scanMinY());
	}

	/** Highest scanned Y (inclusive), from the settings. */
	public int maxY(Level level) {
		return Math.min(level.getMaxY(), settings.scanMaxY());
	}

	/** How many falling blocks in a row the trench inner zone highlights, from the settings; 0 without trenches. */
	public int fallingRunLength() {
		return settings.fallingRunLength();
	}

	/**
	 * Highlights the blocks of a chunk between minY and maxY. The sections are
	 * the chunk's, lowest first, starting at section minSectionY; a missing
	 * (null) section counts as air. Returns false if no column of the chunk
	 * belongs to a zone, so nothing was scanned.
	 */
	public boolean scanChunk(int chunkX, int chunkZ, LevelChunkSection[] sections, int minSectionY,
			int minY, int maxY, Sink sink) {
		refreshStateBits();
		int baseX = chunkX << 4;
		int baseZ = chunkZ << 4;

		int chunkBits = 0;
		for (int dx = 0; dx < 16; dx++) {
			for (int dz = 0; dz < 16; dz++) {
				int bits = columnBits(baseX + dx, baseZ + dz);
				columnBits[(dx << 4) | dz] = bits;
				chunkBits |= bits;
			}
		}
		if (chunkBits == 0) {
			return false;
		}

		for (int sectionY = minY >> 4; sectionY <= maxY >> 4; sectionY++) {
			int sectionIndex = sectionY - minSectionY;
			LevelChunkSection section = sectionIndex >= 0 && sectionIndex < sections.length ? sections[sectionIndex] : null;
			if (section == null || section.hasOnlyAir()) {
				continue;
			}
			int fromY = Math.max(minY, sectionY << 4);
			int toY = Math.min(maxY, (sectionY << 4) + 15);
			int size = palette.read(section);
			// What the section's states can match, against what its columns and layers take.
			int sectionBits = 0;
			for (int i = 0; i < size; i++) {
				int bits = stateBits(palette.state(i));
				paletteBits[i] = bits;
				sectionBits |= bits;
			}
			int sectionTakes = hasBottomTrenchLayer(fromY, toY) ? chunkBits : chunkBits & ~BOTTOM_TRENCH;
			if ((sectionBits & sectionTakes) == 0) {
				continue;
			}
			int[] indices = palette.unpackIndices();
			for (int y = fromY; y <= toY; y++) {
				int layer = (y & 15) << 8;
				for (int dx = 0; dx < 16; dx++) {
					for (int dz = 0; dz < 16; dz++) {
						int takes = columnBits[(dx << 4) | dz];
						int bits = paletteBits[indices[layer | (dz << 4) | dx]];
						if ((bits & takes) != 0) {
							addMatchingZones(bits, takes, baseX + dx, y, baseZ + dz, sink);
						}
					}
				}
			}
		}
		return true;
	}

	/** Highlights a single block like scanChunk does. */
	public void scanBlock(int x, int y, int z, BlockState state, Sink sink) {
		int zones = zonesOf(x, y, z, state);
		if (zones != 0) {
			add(zones, BlockPos.asLong(x, y, z), sink);
		}
	}

	/**
	 * The zones (as {@link Zone#mask()} bits) a single block is highlighted in,
	 * as scanChunk finds it; 0 for none.
	 */
	public int zonesOf(int x, int y, int z, BlockState state) {
		refreshStateBits();
		int mask = layout.zoneMask(x, z);
		if (mask == 0) {
			return 0;
		}
		int bits = stateBits(state);
		// The lane is only looked up for a state of the lane entries.
		int takes = (bits & LANE_BIT) != 0 ? columnBits(x, z) : mask;
		return (bits & takes) != 0 ? matchingZones(bits, takes, y) : 0;
	}

	/**
	 * The stateBits a column takes: the zones whose rects hold it, and
	 * LANE_BIT when it is in a lane of the trench inner zone's lane entries.
	 */
	private int columnBits(int x, int z) {
		int mask = layout.zoneMask(x, z);
		if ((mask & TRENCH_INNER) != 0 && matchers.get(Zone.TRENCH_INNER).laneMatters(x, z)) {
			mask |= LANE_BIT;
		}
		return mask;
	}

	/** Whether some layer from fromY to toY (inclusive) is one of the bottom trench zone's. */
	private boolean hasBottomTrenchLayer(int fromY, int toY) {
		return bottomTrench && fromY < bottomTrenchMinY + BOTTOM_TRENCH_LAYERS && toY >= bottomTrenchMinY;
	}

	/**
	 * Which zones highlight the state in every column, and LANE_BIT when the
	 * trench inner zone's lane entries take it: worked out once for each state.
	 * Air is highlighted by none.
	 */
	private int stateBits(BlockState state) {
		int id = Block.BLOCK_STATE_REGISTRY.getId(state);
		if (id < 0 || id >= stateBits.length) {
			return workOutStateBits(state);
		}
		int bits = stateBits[id];
		if (bits == NOT_WORKED_OUT) {
			bits = workOutStateBits(state);
			stateBits[id] = (byte) bits;
		}
		return bits;
	}

	private int workOutStateBits(BlockState state) {
		if (state.isAir()) {
			return 0;
		}
		int bits = 0;
		for (Map.Entry<Zone, ZoneMatcher> entry : matchers.entrySet()) {
			if (entry.getValue().matchesAnywhere(state)) {
				bits |= entry.getKey().mask();
			}
		}
		ZoneMatcher inner = matchers.get(Zone.TRENCH_INNER);
		if (inner != null && inner.matchesInLane(state)) {
			bits |= LANE_BIT;
		}
		return bits;
	}

	/** Forgets the states worked out before the world's tags last changed. */
	private void refreshStateBits() {
		int tags = TAGS.get();
		if (tags != stateBitsTags) {
			Arrays.fill(stateBits, NOT_WORKED_OUT);
			stateBitsTags = tags;
		}
	}

	/**
	 * Highlights the block in every zone its column takes whose matcher
	 * accepts its state (see stateBits and columnBits). The bottom trench zone
	 * takes its layers (see {@link #inBottomTrench}) and the trench inner zone
	 * every other layer; with the bottom trench zone disabled, the trench inner
	 * zone takes every layer.
	 */
	private void addMatchingZones(int bits, int takes, int x, int y, int z, Sink sink) {
		int zones = matchingZones(bits, takes, y);
		if (zones != 0) {
			add(zones, BlockPos.asLong(x, y, z), sink);
		}
	}

	/** The zones of a block of the state bits in a column that takes the given bits, at the layer. */
	private int matchingZones(int bits, int takes, int y) {
		int zones = bits & takes & ZONE_BITS;
		if ((bits & takes & LANE_BIT) != 0) {
			zones |= TRENCH_INNER;
		}
		return zones & (inBottomTrench(y) ? ~TRENCH_INNER : ~BOTTOM_TRENCH);
	}

	/** Passes the block to the sink once for each of the zones, in Zone.VALUES order. */
	private static void add(int zones, long pos, Sink sink) {
		for (Zone zone : Zone.VALUES) {
			if ((zones & zone.mask()) != 0) {
				sink.add(zone, pos);
			}
		}
	}
}
