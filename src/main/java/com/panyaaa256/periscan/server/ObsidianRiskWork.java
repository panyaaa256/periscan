package com.panyaaa256.periscan.server;

import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.obsidian.FluidClasses;
import com.panyaaa256.periscan.obsidian.ObsidianRiskSolver;
import com.panyaaa256.periscan.obsidian.TntBlast;
import com.panyaaa256.periscan.scan.ChunkIndexedPositions;
import com.panyaaa256.periscan.scan.ObsidianRiskTracker;
import com.panyaaa256.periscan.zone.ZoneLayout;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Works out the obsidian prediction of an eater area on the server, for a
 * player's scan or a shared scan: one area at a time, it loads the chunks of
 * the area due (FULL ones here, the others through a ChunkReader), hands them
 * to the solver's thread and takes the result in. Only touched on the server
 * thread, but the solver's.
 */
final class ObsidianRiskWork {
	// Chunks read at once, so a large area does not flood the chunk loading the world itself needs.
	private static final int MAX_READS_IN_FLIGHT = 32;
	// passY while no pass of the area has started.
	private static final int NO_PASS = Integer.MIN_VALUE;
	// Works out the areas, one at a time for every scan, so a large region does
	// not take the server's cores. Made on first use and stopped with the
	// server (see stopAll); only touched on the server thread.
	private static ExecutorService solver;
	// The classes of the eater the scans work out, shared by them: the server
	// config has one eater (see sharedClasses).
	private static FluidClasses sharedClasses;

	private final ObsidianRiskTracker tracker;
	// The area being worked out (-1 for none), the chunks it still needs, the
	// ones being read, and the solver's result once it runs.
	private long area = -1;
	private final LongArrayList missing = new LongArrayList();
	private final ChunkReader reads = new ChunkReader();
	private CompletableFuture<LongOpenHashSet> solving;
	// The Y of the highest layer of the pass the solver is on, or NO_PASS; set by the solver's thread.
	private volatile int passY = NO_PASS;

	private ObsidianRiskWork(ObsidianRiskTracker tracker) {
		this.tracker = tracker;
	}

	/**
	 * The prediction of the eater area for the eater of the config, or null
	 * when the area is empty (the trenches leave no room).
	 *
	 * @param minLavaY the lowest lava that matters, and the last pass
	 */
	static ObsidianRiskWork of(ObsidianPredictionConfig.On eater, ZoneLayout.Rect area, int minLavaY,
			ServerLevel level) {
		if (!area.valid()) {
			return null;
		}
		FluidClasses classes = sharedClasses(TntBlast.explosionHeight(eater.tntHeight()));
		ObsidianRiskSolver.Settings settings = ObsidianRiskSolver.Settings.of(
				eater.layersPerPass(), eater.sweeperY(), minLavaY, classes);
		return new ObsidianRiskWork(new ObsidianRiskTracker(area.minX(), area.minZ(), area.maxX(), area.maxZ(),
				classes, settings, level.getMinY(), level.getMaxY()));
	}

	/** The classes for an eater whose blast is at the given height, shared while the config keeps it. */
	private static FluidClasses sharedClasses(double blastHeight) {
		if (sharedClasses == null || sharedClasses.blastHeight() != blastHeight) {
			sharedClasses = new FluidClasses(blastHeight);
		}
		return sharedClasses;
	}

	private static ExecutorService solver() {
		if (solver == null) {
			solver = Executors.newSingleThreadExecutor(task -> {
				Thread thread = new Thread(task, "PeriScan obsidian prediction");
				thread.setDaemon(true);
				return thread;
			});
		}
		return solver;
	}

	/** Stops the work of every scan when the server stops: a new server starts it again. */
	static void stopAll() {
		if (solver != null) {
			solver.shutdownNow();
			solver = null;
		}
		sharedClasses = null;
	}

	ObsidianRiskTracker tracker() {
		return tracker;
	}

	/** The lava sources at risk, with their per-chunk index and change record. */
	ChunkIndexedPositions highlights() {
		return tracker.highlights();
	}

	/** Whether the prediction is up to date: no area waits, is loaded or is worked out. */
	boolean idle() {
		return !tracker.hasPendingAreas() && area == -1 && solving == null;
	}

	/** Whether an area is being loaded or worked out (not merely waiting for its blocks to settle). */
	boolean working() {
		return area != -1 || solving != null;
	}

	/** The Y of the highest layer of the pass the solver is on, if it is on one. */
	OptionalInt passY() {
		int y = passY;
		return y == NO_PASS ? OptionalInt.empty() : OptionalInt.of(y);
	}

	/** Takes in a changed block (see {@link ObsidianRiskTracker#onBlockChanged}). */
	void onBlockChanged(int x, int y, int z, BlockState state, long tick) {
		tracker.onBlockChanged(x, y, z, state, tick);
	}

	/** The server could not load a chunk from the save (see MinecraftServerMixin). */
	void onChunkLoadFailure(ChunkPos pos) {
		reads.onLoadFailure(pos);
	}

	/** Ends the work: the chunks it still reads lose their tickets. */
	void close(ServerLevel level) {
		reads.close(level);
	}

	/**
	 * Moves the prediction on: takes the result of the area worked out last,
	 * loads the chunks of the next area due and hands it to the solver.
	 *
	 * @return whether the highlights took in the result of an area
	 */
	boolean step(MinecraftServer server, ServerLevel level, long deadline) {
		boolean applied = false;
		if (solving != null) {
			if (!solving.isDone()) {
				return false;
			}
			try {
				tracker.apply(area, solving.join());
			} catch (RuntimeException e) {
				PeriScan.LOGGER.warn("PeriScan: could not work out the obsidian prediction of an area", e);
			}
			solving = null;
			area = -1;
			passY = NO_PASS;
			applied = true;
		}
		// Classed here, from the blocks as they are now: a change since the read
		// started is in them, though the tracker did not have the chunk to take it in.
		reads.poll(level, deadline, (chunkX, chunkZ, state, chunk) -> tracker.putChunk(
				ChunkIndexedPositions.chunkKey(chunkX, chunkZ),
				state == ChunkReader.State.GENERATED ? tracker.extract(chunk.getSections(), chunk.getMinSectionY()) : null));
		if (area == -1) {
			area = tracker.nextArea(server.getTickCount());
			if (area == -1) {
				return applied;
			}
			missing.clear();
			missing.addAll(tracker.missingChunks(area));
		}
		while (!missing.isEmpty() && System.nanoTime() < deadline) {
			long key = missing.popLong();
			int chunkX = ChunkIndexedPositions.chunkX(key);
			int chunkZ = ChunkIndexedPositions.chunkZ(key);
			LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
			if (chunk != null) {
				tracker.putChunk(key, tracker.extract(chunk.getSections(), chunk.getMinSectionY()));
			} else if (reads.size() < MAX_READS_IN_FLIGHT) {
				reads.read(level, chunkX, chunkZ);
			} else {
				missing.add(key);
				break;
			}
		}
		reads.start(level);
		if (missing.isEmpty() && reads.isEmpty()) {
			// The solver's thread copies the blocks into its volume too: that takes
			// milliseconds for an area, too long for the server thread.
			ObsidianRiskTracker.AreaWork work = tracker.work(area);
			solving = CompletableFuture.supplyAsync(() -> work.solve(y -> passY = y), solver());
		}
		return applied;
	}
}
