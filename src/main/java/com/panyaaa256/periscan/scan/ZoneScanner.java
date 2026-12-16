package com.panyaaa256.periscan.scan;

import com.panyaaa256.periscan.PeriDimension;
import com.panyaaa256.periscan.zone.Zone;
import com.panyaaa256.periscan.zone.ZoneLayout;
import com.panyaaa256.periscan.zone.ZoneMatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Decides which blocks each zone highlights in one scan: the zone layout of the
 * perimeter and the matchers compiled from the scan settings. The client's own
 * scan and the server's both use it.
 */
public final class ZoneScanner {
	// Height of the bottom trench zone: the layers just above the bedrock floor
	// (PeriDimension.scanFloorY), whatever the scan's Y bounds.
	private static final int BOTTOM_TRENCH_LAYERS = 2;

	/** Receives the highlighted blocks (BlockPos longs) of each zone. */
	@FunctionalInterface
	public interface Sink {
		void add(Zone zone, long pos);
	}

	private final ZoneLayout layout;
	private final ScanSettings settings;
	private final ZoneMatcher.WaterloggedExclusions exclusions;
	private final EnumMap<Zone, ZoneMatcher> matchers = new EnumMap<>(Zone.class);
	// Whether the layers of the bottom trench zone belong to it instead of the
	// trench inner zone: not while it is disabled, nor in a dimension without a
	// known floor (see PeriDimension); the trench inner zone then covers them too.
	private final boolean bottomTrench;
	// Lowest layer of the bottom trench zone, when there is one.
	private final int bottomTrenchMinY;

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
		this.exclusions = ZoneMatcher.WaterloggedExclusions.compile(
				settings.waterloggedBlacklist(), settings.waterloggedExcludePushDestroy(), invalidEntries);
		for (Zone zone : Zone.VALUES) {
			ZoneMatcher matcher = zone.compileMatcher(settings, layout, exclusions, invalidEntries);
			if (matcher != null) {
				matchers.put(zone, matcher);
			}
		}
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
	 * out the layers of the bottom trench zone: they are not the trench inner zone's.
	 */
	public void markFallingRuns(FallingRunTracker runs, int chunkX, int chunkZ, int minY, int maxY,
			FallingRunTracker.BlockView view) {
		List<ZoneLayout.TrenchStrip> strips = layout.trenchStrips();
		if (!bottomTrench) {
			runs.markChunk(strips, chunkX, chunkZ, minY, maxY, view);
			return;
		}
		// An empty range (min above max) marks nothing.
		runs.markChunk(strips, chunkX, chunkZ, minY, Math.min(maxY, bottomTrenchMinY - 1), view);
		runs.markChunk(strips, chunkX, chunkZ, Math.max(minY, bottomTrenchMinY + BOTTOM_TRENCH_LAYERS), maxY, view);
	}

	/** Marks the falling-run lines through a changed block, like {@link #markFallingRuns} does for a chunk. */
	public void markFallingRun(FallingRunTracker runs, int x, int y, int z, int minY, int maxY) {
		if (!inBottomTrench(y)) {
			runs.markPosition(layout.trenchStrips(), x, y, z, minY, maxY);
		}
	}

	/** Collects the tags named by the config entries, mapped to the entry naming them. */
	public void collectTags(Map<TagKey<Block>, String> tags) {
		exclusions.collectTags(tags);
		for (ZoneMatcher matcher : matchers.values()) {
			matcher.collectTags(tags);
		}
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
		int baseX = chunkX << 4;
		int baseZ = chunkZ << 4;

		byte[] columnMasks = new byte[256];
		boolean anyColumn = false;
		for (int dx = 0; dx < 16; dx++) {
			for (int dz = 0; dz < 16; dz++) {
				int mask = layout.zoneMask(baseX + dx, baseZ + dz);
				columnMasks[(dx << 4) | dz] = (byte) mask;
				anyColumn |= mask != 0;
			}
		}
		if (!anyColumn) {
			return false;
		}

		for (int y = minY; y <= maxY; y++) {
			LevelChunkSection section = sections[(y >> 4) - minSectionY];
			if (section == null || section.hasOnlyAir()) {
				// Jump to the end of this section.
				y = (((y >> 4) + 1) << 4) - 1;
				continue;
			}
			int localY = y & 15;
			for (int dx = 0; dx < 16; dx++) {
				for (int dz = 0; dz < 16; dz++) {
					int mask = columnMasks[(dx << 4) | dz];
					if (mask == 0) {
						continue;
					}
					BlockState state = section.getBlockState(dx, localY, dz);
					if (state.isAir()) {
						continue;
					}
					addMatchingZones(mask, baseX + dx, y, baseZ + dz, state, sink);
				}
			}
		}
		return true;
	}

	/** Highlights a single block like scanChunk does. */
	public void scanBlock(int x, int y, int z, BlockState state, Sink sink) {
		int mask = layout.zoneMask(x, z);
		if (mask != 0 && !state.isAir()) {
			addMatchingZones(mask, x, y, z, state, sink);
		}
	}

	/**
	 * Highlights the block in every zone of the column mask whose matcher accepts it.
	 * The bottom trench zone takes its layers (see {@link #inBottomTrench}) and
	 * the trench inner zone every other layer; with the bottom trench zone
	 * disabled, the trench inner zone takes every layer.
	 */
	private void addMatchingZones(int mask, int x, int y, int z, BlockState state, Sink sink) {
		boolean bottomLayer = inBottomTrench(y);
		for (Zone zone : Zone.VALUES) {
			if ((mask & zone.mask()) == 0) {
				continue;
			}
			if (zone == Zone.BOTTOM_TRENCH ? !bottomLayer : zone == Zone.TRENCH_INNER && bottomLayer) {
				continue;
			}
			if (matchers.get(zone).matches(state, x, z)) {
				sink.add(zone, BlockPos.asLong(x, y, z));
			}
		}
	}
}
