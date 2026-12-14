package com.panyaaa256.periscan.obsidian;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;

import java.util.function.IntConsumer;

/**
 * Finds the lava sources a world eater turns to obsidian, in one box of
 * blocks ({@link RiskVolume}).
 *
 * <p>The eater digs {@link Settings#layersPerPass} layers (its plane) per
 * pass, from {@link Settings#sweeperY} down. In each pass its TNT breaks the
 * plane and, below it, the blocks its blast reaches; water then flows until
 * it settles, and the eater's fluid sweeper clears the plane. Each pass is
 * worked out on its own, from the blocks as they are now:
 * <ul>
 * <li>Water flows from every water source in the plane and the layers below
 * it the blast can open, by vanilla's rules: down when it can, sideways up
 * to 7 blocks otherwise, and 7 again after each fall. It does not prefer the
 * way to the nearest hole, so it can reach farther than in the game.</li>
 * <li>Water that reaches a block with two sources beside it and a solid
 * block or a source below turns into a source, as with the default
 * waterSourceConversion rule. A block the blast opens in the pass is not
 * solid; lava (which water turns to stone) and unknown blocks are.</li>
 * <li>Water falling below those layers (into a cave) is not followed.</li>
 * <li>Lava is solid to water: a lava source turns to obsidian and flowing lava
 * to stone where water reaches them.</li>
 * </ul>
 * A lava source is at risk when water reaches the block above it or beside
 * it in some pass, or touches it already (see {@link #solve}).
 *
 * <p>The result is an estimate, which can be off either way: besides the
 * above, the sources water makes in one pass are not carried into the next,
 * and water comes only from as far as the volume reaches.
 */
public final class ObsidianRiskSolver {
	/**
	 * How the eater digs.
	 *
	 * @param layersPerPass layers dug in one pass (at least 1)
	 * @param sweeperY      the highest Y of the layers whose liquids the
	 *                      eater's sweeper clears: the top layer of the first pass
	 * @param minLavaY      lowest Y (inclusive) of the lava sources that matter
	 * @param deepestLayer  deepest layer, counted from the plane's highest (0),
	 *                      that the blast can open for any block
	 */
	public record Settings(int layersPerPass, int sweeperY, int minLavaY, int deepestLayer) {
		public Settings {
			if (layersPerPass < 1) {
				throw new IllegalArgumentException("layersPerPass < 1");
			}
			deepestLayer = Math.max(deepestLayer, layersPerPass - 1);
		}

		/** Settings for the blast of the given classes: the deepest layer is the one it opens for weightless blocks. */
		public static Settings of(int layersPerPass, int sweeperY, int minLavaY, FluidClasses classes) {
			return new Settings(layersPerPass, sweeperY, minLavaY,
					TntBlast.deepestLayer(classes.blastHeight(), 0.0F));
		}

		/** Lowest Y a pass can need a block of: below its deepest open layer, for the last pass. */
		public int lowestY() {
			return minLavaY - deepestLayer - 1;
		}
	}

	// Amount of water a source or falling water has; one less per block sideways.
	private static final int SOURCE_AMOUNT = 8;

	// What the block below a cell is during a pass.
	private static final int BELOW_SOURCE = 0; // a water source, or one water made
	private static final int BELOW_WATER = 1; // flowing water
	private static final int BELOW_OPEN = 2; // water falls into it
	private static final int BELOW_SOLID = 3; // holds the water up

	private final RiskVolume volume;
	private final Settings settings;
	private final int sizeX;
	private final int sizeZ;
	// Cells in one layer: the columns of the volume.
	private final int plane;
	private final int layers;
	// Water amount of each cell of the current pass, indexed by cellOf(layer, x, z).
	private final byte[] amount;
	// Cells of the current pass that water turned into sources, by the same index.
	private final boolean[] madeSource;
	private final IntArrayList touched = new IntArrayList();
	// Cells to spread from, by water amount.
	private final IntArrayList[] queue = new IntArrayList[SOURCE_AMOUNT + 1];
	// Water source columns (z * sizeX + x) of each Y of the volume.
	private final IntArrayList[] sourcesByY;

	private int coreMinX;
	private int coreMinZ;
	private int coreMaxX;
	private int coreMaxZ;
	private LongOpenHashSet result;

	private ObsidianRiskSolver(RiskVolume volume, Settings settings) {
		this.volume = volume;
		this.settings = settings;
		this.sizeX = volume.sizeX();
		this.sizeZ = volume.sizeZ();
		this.plane = sizeX * sizeZ;
		this.layers = settings.deepestLayer() + 1;
		this.amount = new byte[plane * layers];
		this.madeSource = new boolean[amount.length];
		for (int i = 0; i < queue.length; i++) {
			queue[i] = new IntArrayList();
		}
		this.sourcesByY = new IntArrayList[volume.maxY() - volume.minY() + 1];
		for (int y = volume.minY(); y <= volume.maxY(); y++) {
			IntArrayList sources = null;
			for (int z = 0; z < sizeZ; z++) {
				for (int x = 0; x < sizeX; x++) {
					if (volume.get(volume.minX() + x, y, volume.minZ() + z) == FluidClasses.WATER_SOURCE) {
						if (sources == null) {
							sources = new IntArrayList();
						}
						sources.add(z * sizeX + x);
					}
				}
			}
			sourcesByY[y - volume.minY()] = sources;
		}
	}

	/**
	 * The lava sources at risk inside the core (block bounds, inclusive) of the
	 * volume, as BlockPos longs. The volume should reach past the core far
	 * enough for water to come from (7 blocks per open layer below the plane)
	 * and span the heights from {@link Settings#sweeperY} down to {@link Settings#lowestY()}.
	 */
	public static LongOpenHashSet solve(RiskVolume volume, Settings settings,
			int coreMinX, int coreMinZ, int coreMaxX, int coreMaxZ) {
		return solve(volume, settings, coreMinX, coreMinZ, coreMaxX, coreMaxZ, top -> {
		});
	}

	/**
	 * {@link #solve(RiskVolume, Settings, int, int, int, int)}, telling
	 * onPass the Y of each pass's highest layer as the pass starts, from
	 * {@link Settings#sweeperY} down.
	 */
	public static LongOpenHashSet solve(RiskVolume volume, Settings settings,
			int coreMinX, int coreMinZ, int coreMaxX, int coreMaxZ, IntConsumer onPass) {
		ObsidianRiskSolver solver = new ObsidianRiskSolver(volume, settings);
		solver.coreMinX = coreMinX;
		solver.coreMinZ = coreMinZ;
		solver.coreMaxX = coreMaxX;
		solver.coreMaxZ = coreMaxZ;
		solver.result = new LongOpenHashSet();
		solver.addTouchingWater();
		for (int top = settings.sweeperY(); top >= settings.minLavaY(); top -= settings.layersPerPass()) {
			onPass.accept(top);
			solver.pass(top);
		}
		return solver.result;
	}

	/** Lava sources that already touch water above or beside them: any block update next to them turns them. */
	private void addTouchingWater() {
		for (int y = volume.minY(); y <= volume.maxY(); y++) {
			for (int z = volume.minZ(); z <= volume.maxZ(); z++) {
				for (int x = volume.minX(); x <= volume.maxX(); x++) {
					if (isTrackedLava(x, y, z)
							&& (FluidClasses.isWater(volume.get(x, y + 1, z))
							|| FluidClasses.isWater(volume.get(x - 1, y, z))
							|| FluidClasses.isWater(volume.get(x + 1, y, z))
							|| FluidClasses.isWater(volume.get(x, y, z - 1))
							|| FluidClasses.isWater(volume.get(x, y, z + 1)))) {
						result.add(BlockPos.asLong(x, y, z));
					}
				}
			}
		}
	}

	/** Works out the pass whose plane's highest layer is at Y top. */
	private void pass(int top) {
		for (int layer = 0; layer < layers; layer++) {
			int y = top - layer;
			if (y < volume.minY() || y > volume.maxY()) {
				continue;
			}
			IntArrayList sources = sourcesByY[y - volume.minY()];
			if (sources == null) {
				continue;
			}
			for (int i = 0; i < sources.size(); i++) {
				raise(layer * plane + sources.getInt(i), SOURCE_AMOUNT);
			}
		}
		for (int level = SOURCE_AMOUNT; level >= 1; ) {
			IntArrayList cells = queue[level];
			if (cells.isEmpty()) {
				level--;
				continue;
			}
			int cell = cells.popInt();
			if (amount[cell] == level) {
				flow(top, cell, level);
				// Falling water may have queued cells at a higher amount.
				level = SOURCE_AMOUNT;
			}
		}
		for (int i = 0; i < touched.size(); i++) {
			int cell = touched.getInt(i);
			amount[cell] = 0;
			madeSource[cell] = false;
		}
		touched.clear();
	}

	private void flow(int top, int cell, int level) {
		int column = cell % plane;
		int layer = cell / plane;
		int lx = column % sizeX;
		int lz = column / sizeX;
		int x = volume.minX() + lx;
		int z = volume.minZ() + lz;
		int y = top - layer;

		checkLava(x - 1, y, z);
		checkLava(x + 1, y, z);
		checkLava(x, y, z - 1);
		checkLava(x, y, z + 1);
		checkLava(x, y - 1, z);

		int below = below(layer, lx, lz, y);
		boolean source = isSource(layer, lx, lz, y);
		// Water turns into a source, as vanilla's FlowingFluid#getNewLiquid
		// decides, with two sources beside it and a source or a solid block below.
		if (!source && (below == BELOW_SOURCE || below == BELOW_SOLID) && sourceNeighbors(layer, lx, lz, y) >= 2) {
			source = true;
			madeSource[cell] = true;
			amount[cell] = SOURCE_AMOUNT;
			level = SOURCE_AMOUNT;
			requeueAround(layer, lx, lz);
		}
		boolean spreadSideways = switch (below) {
			// Over water, only a source spreads sideways.
			case BELOW_SOURCE, BELOW_WATER -> source;
			case BELOW_OPEN -> {
				// Falls; water falling below the layers the blast opens is not followed.
				if (layer + 1 < layers) {
					raise(cell + plane, SOURCE_AMOUNT);
				}
				// Falling water spreads sideways too when three sources are beside it.
				yield sourceNeighbors(layer, lx, lz, y) >= 3;
			}
			default -> true;
		};
		if (!spreadSideways || level < 2) {
			return;
		}
		int next = level - 1;
		if (lx > 0) {
			spreadTo(cell - 1, x - 1, y, z, layer, next);
		}
		if (lx < sizeX - 1) {
			spreadTo(cell + 1, x + 1, y, z, layer, next);
		}
		if (lz > 0) {
			spreadTo(cell - sizeX, x, y, z - 1, layer, next);
		}
		if (lz < sizeZ - 1) {
			spreadTo(cell + sizeX, x, y, z + 1, layer, next);
		}
	}

	private void spreadTo(int cell, int x, int y, int z, int layer, int level) {
		if (passable(volume.get(x, y, z), layer)) {
			raise(cell, level);
		}
	}

	private void raise(int cell, int level) {
		if (amount[cell] < level) {
			if (amount[cell] == 0) {
				touched.add(cell);
			}
			amount[cell] = (byte) level;
			queue[level].add(cell);
		}
	}

	/** Whether water can be in a block of the class during a pass, in the given layer. */
	private boolean passable(byte cls, int layer) {
		if (cls == FluidClasses.OPEN || FluidClasses.isWater(cls)) {
			return true;
		}
		if (!FluidClasses.isSolid(cls)) {
			return false; // lava and unknown blocks
		}
		int deepest = FluidClasses.deepestLayer(cls);
		// The eater clears its whole plane, apart from what the blast cannot break at all.
		return layer < settings.layersPerPass() ? deepest >= 0 : deepest >= layer;
	}

	/**
	 * Whether the block at the column (lx, lz) of the given layer, at Y y, is a
	 * water source in the current pass: one already there, or one water made.
	 * Layers past the ones worked out only have the sources already there.
	 */
	private boolean isSource(int layer, int lx, int lz, int y) {
		if (lx < 0 || lx >= sizeX || lz < 0 || lz >= sizeZ) {
			return false;
		}
		if (volume.get(volume.minX() + lx, y, volume.minZ() + lz) == FluidClasses.WATER_SOURCE) {
			return true;
		}
		return layer < layers && madeSource[cellOf(layer, lx, lz)];
	}

	private int cellOf(int layer, int lx, int lz) {
		return layer * plane + lz * sizeX + lx;
	}

	private int sourceNeighbors(int layer, int lx, int lz, int y) {
		int count = 0;
		count += isSource(layer, lx - 1, lz, y) ? 1 : 0;
		count += isSource(layer, lx + 1, lz, y) ? 1 : 0;
		count += isSource(layer, lx, lz - 1, y) ? 1 : 0;
		count += isSource(layer, lx, lz + 1, y) ? 1 : 0;
		return count;
	}

	/**
	 * What the block below the column (lx, lz) of the given layer, at Y y, is
	 * in the current pass. A block the blast opens in the pass is open; lava
	 * (which water turns to stone) and unknown blocks hold the water up.
	 */
	private int below(int layer, int lx, int lz, int y) {
		if (isSource(layer + 1, lx, lz, y - 1)) {
			return BELOW_SOURCE;
		}
		byte cls = volume.get(volume.minX() + lx, y - 1, volume.minZ() + lz);
		if (FluidClasses.isWater(cls)) {
			return BELOW_WATER;
		}
		boolean open = layer + 1 < layers ? passable(cls, layer + 1) : cls == FluidClasses.OPEN;
		return open ? BELOW_OPEN : BELOW_SOLID;
	}

	/**
	 * Works out again the cells with water whose turning into a source, or
	 * spreading, depends on the source just made in the column (lx, lz): the
	 * four beside it, and the one above.
	 */
	private void requeueAround(int layer, int lx, int lz) {
		int cell = cellOf(layer, lx, lz);
		if (lx > 0) {
			requeue(cell - 1);
		}
		if (lx < sizeX - 1) {
			requeue(cell + 1);
		}
		if (lz > 0) {
			requeue(cell - sizeX);
		}
		if (lz < sizeZ - 1) {
			requeue(cell + sizeX);
		}
		if (layer > 0) {
			requeue(cell - plane);
		}
	}

	private void requeue(int cell) {
		if (amount[cell] > 0) {
			queue[amount[cell]].add(cell);
		}
	}

	private void checkLava(int x, int y, int z) {
		if (isTrackedLava(x, y, z)) {
			result.add(BlockPos.asLong(x, y, z));
		}
	}

	/** Whether the block is a lava source the result covers: in the core, from minLavaY up to sweeperY. */
	private boolean isTrackedLava(int x, int y, int z) {
		return x >= coreMinX && x <= coreMaxX && z >= coreMinZ && z <= coreMaxZ
				&& y >= settings.minLavaY() && y <= settings.sweeperY()
				&& volume.get(x, y, z) == FluidClasses.LAVA_SOURCE;
	}
}
