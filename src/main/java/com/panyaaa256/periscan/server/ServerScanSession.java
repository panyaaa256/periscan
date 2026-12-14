package com.panyaaa256.periscan.server;

import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.compat.ChunkPosCompat;
import com.panyaaa256.periscan.network.BlockUpdatesPayload;
import com.panyaaa256.periscan.network.ChunkResultPayload;
import com.panyaaa256.periscan.network.FallingRunsPayload;
import com.panyaaa256.periscan.network.ObsidianRiskPayload;
import com.panyaaa256.periscan.network.ObsidianRiskProgressPayload;
import com.panyaaa256.periscan.network.ScanFinishedPayload;
import com.panyaaa256.periscan.network.ScanStartPayload;
import com.panyaaa256.periscan.obsidian.FluidClasses;
import com.panyaaa256.periscan.obsidian.ObsidianRiskSolver;
import com.panyaaa256.periscan.obsidian.TntBlast;
import com.panyaaa256.periscan.scan.ChunkIndexedPositions;
import com.panyaaa256.periscan.scan.FallingRunTracker;
import com.panyaaa256.periscan.scan.ObsidianRiskTracker;
import com.panyaaa256.periscan.scan.ZoneScanner;
import com.panyaaa256.periscan.zone.Zone;
import com.panyaaa256.periscan.zone.ZoneLayout;
import it.unimi.dsi.fastutil.bytes.ByteArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * One player's scan on the server. The chunks of the region are scanned a few
 * at a time (see scanSome): loaded chunks as they are in memory, the others
 * from the save, read in the background. Each chunk's highlights are sent to
 * the player as soon as it is scanned, and ScanFinishedPayload follows the last.
 * Blocks that change in scanned chunks afterwards are sent each tick (see
 * sendBlockUpdates), until the session ends. Falling-block runs, and the lava
 * the world eater will turn to obsidian when the scan asks for it, are worked
 * out once the scan is done, and kept up to date from then on.
 */
final class ServerScanSession {
	// Chunks being read from the save at once, so a large region does not flood
	// the chunk IO the world itself needs.
	private static final int MAX_READS_IN_FLIGHT = 32;
	// Chunks per FallingRunsPayload, so the first flush of a large region is split.
	private static final int RUN_CHUNKS_PER_PAYLOAD = 256;
	// Lava positions per ObsidianRiskPayload (8 bytes each), well below its size limit.
	private static final int RISK_POSITIONS_PER_PAYLOAD = 1 << 20;
	// Ticks between ObsidianRiskProgressPayloads while an area is worked out.
	private static final int RISK_PROGRESS_INTERVAL_TICKS = 20;
	// riskPassY while no pass of the area has started.
	private static final int NO_PASS = Integer.MIN_VALUE;
	// Works out the obsidian prediction's areas, one at a time for all sessions,
	// so a large region does not take the server's cores. Made on first use and
	// stopped with the server (see stopObsidianRisk); only touched on the server thread.
	private static ExecutorService riskSolver;
	// The classes of the eater the sessions work out, shared by them: the server
	// config has one eater (see sharedClasses).
	private static FluidClasses riskClasses;

	private final UUID player;
	private final int scanId;
	private final ResourceKey<Level> dimension;
	private final ZoneScanner scanner;
	// Chunks (ChunkPos longs) of the region that have not had their turn yet.
	private final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
	// Reads finished in the background, waiting for the server thread to scan them.
	private final Queue<SavedChunk> readChunks = new ConcurrentLinkedQueue<>();
	private int readsInFlight;
	private final LongArrayList ungenerated = new LongArrayList();
	private final LongArrayList unreadable = new LongArrayList();
	private boolean finished;
	// Chunks whose highlights the player has (ChunkResultPayload sent).
	private final LongOpenHashSet scanned = new LongOpenHashSet();
	// Positions (BlockPos longs) whose block changed this tick, in the region's zone columns
	// or, with the obsidian prediction, its eater area (see onBlockChanged).
	private final LongOpenHashSet changedBlocks = new LongOpenHashSet();
	private final int fallingRunLength;
	private final FallingRunTracker fallingRuns = new FallingRunTracker();
	// Made once the level, and so the scanned height, is known (see runBlocks()).
	private RunBlockCache runBlocks;

	// The eater of the obsidian prediction, as the server config had it when the
	// scan started; null when the scan does not ask for it (or is not of the
	// Overworld) or the server has it off. The prediction itself is made once the
	// level is known (see obsidianRisk()).
	private final ObsidianPredictionConfig.On riskSettings;
	private ObsidianRiskTracker risk;
	// The area being worked out (-1 for none), the chunks it still needs, the
	// ones being read from the save, and the solver's result once it runs.
	private long riskArea = -1;
	private final LongArrayList riskMissing = new LongArrayList();
	private final LongOpenHashSet riskReading = new LongOpenHashSet();
	private final Queue<RiskChunk> riskRead = new ConcurrentLinkedQueue<>();
	private CompletableFuture<LongOpenHashSet> riskSolving;
	// The Y of the highest layer of the pass the solver is on, or NO_PASS; set by the solver's thread.
	private volatile int riskPassY = NO_PASS;

	/** A chunk's classes read from the save (null: no blocks), keyed as the tracker keys chunks. */
	private record RiskChunk(long key, byte[] classes) {
	}

	/**
	 * @param configured the server config's obsidian prediction when the scan
	 *                   starts; the scan works the prediction out only when it
	 *                   asks for it and this is {@link ObsidianPredictionConfig.On}
	 */
	ServerScanSession(UUID player, ScanStartPayload request, ObsidianPredictionConfig configured) {
		this.player = player;
		this.scanId = request.scanId();
		this.dimension = request.dimension();
		// Problems with the entries are not reported from here: the client compiles
		// the same settings itself and shows them.
		this.scanner = new ZoneScanner(request.cornerA(), request.cornerB(), request.settings(), new ArrayList<>());
		this.fallingRunLength = request.settings().fallingRunLength();
		this.riskSettings = asksForObsidianPrediction(request) && configured instanceof ObsidianPredictionConfig.On on
				? on : null;
		for (ChunkPos chunk : scanner.layout().chunks()) {
			queue.enqueue(ChunkPosCompat.chunkKey(chunk));
		}
	}

	/**
	 * Whether every chunk has had its turn, the player has been told, and the
	 * runs and the obsidian prediction are up to date.
	 */
	boolean done() {
		return finished && !fallingRuns.hasDirtyLines()
				&& (risk == null || !risk.hasPendingAreas() && riskArea == -1 && riskSolving == null);
	}

	/**
	 * Whether the scan asks for the obsidian prediction where there is one: in
	 * the Overworld (see {@link ObsidianRiskTracker#appliesTo}).
	 */
	static boolean asksForObsidianPrediction(ScanStartPayload request) {
		return request.settings().obsidianRisk() && ObsidianRiskTracker.appliesTo(request.dimension());
	}

	/**
	 * Remembers a block change in this session's dimension, in its zone columns
	 * or its eater area when it works out the obsidian prediction (see LevelChunkMixin).
	 */
	void onBlockChanged(ResourceKey<Level> level, BlockPos pos) {
		if (level == dimension && (scanner.layout().containsColumn(pos.getX(), pos.getZ())
				|| riskSettings != null && scanner.layout().eaterArea().contains(pos.getX(), pos.getZ()))) {
			changedBlocks.add(pos.asLong());
		}
	}

	/**
	 * Sends the zones of the blocks that changed this tick in scanned chunks.
	 * Chunks not scanned yet show their blocks as they are when they are.
	 */
	void sendBlockUpdates(MinecraftServer server) {
		if (changedBlocks.isEmpty()) {
			return;
		}
		ServerPlayer target = server.getPlayerList().getPlayer(player);
		ServerLevel level = server.getLevel(dimension);
		if (target == null || level == null) {
			changedBlocks.clear();
			return;
		}
		int minY = scanner.minY(level);
		int maxY = scanner.maxY(level);
		ObsidianRiskTracker risk = obsidianRisk(level);
		long tick = server.getTickCount();
		LongArrayList positions = new LongArrayList();
		ByteArrayList zoneMasks = new ByteArrayList();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		LongIterator it = changedBlocks.iterator();
		while (it.hasNext()) {
			long key = it.nextLong();
			pos.set(BlockPos.getX(key), BlockPos.getY(key), BlockPos.getZ(key));
			int chunkX = pos.getX() >> 4;
			int chunkZ = pos.getZ() >> 4;
			LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
			if (chunk == null) {
				continue;
			}
			BlockState state = chunk.getBlockState(pos);
			if (risk != null) {
				risk.onBlockChanged(pos.getX(), pos.getY(), pos.getZ(), state, tick);
			}
			if (pos.getY() < minY || pos.getY() > maxY || !scanner.layout().containsColumn(pos.getX(), pos.getZ())
					|| !scanned.contains(ChunkPosCompat.chunkKey(new ChunkPos(chunkX, chunkZ)))) {
				continue;
			}
			int[] mask = {0};
			scanner.scanBlock(pos.getX(), pos.getY(), pos.getZ(), state, minY,
					(zone, ignored) -> mask[0] |= zone.mask());
			positions.add(key);
			zoneMasks.add((byte) mask[0]);
			runBlocks(level).update(pos.getX(), pos.getY(), pos.getZ(), state);
			fallingRuns.markPosition(scanner.layout().trenchStrips(), pos.getX(), pos.getY(), pos.getZ(),
					minY + scanner.bottomTrenchLayers(), maxY);
		}
		changedBlocks.clear();
		if (!positions.isEmpty()) {
			ServerPlayNetworking.send(target, new BlockUpdatesPayload(scanId, positions.toLongArray(), zoneMasks.toByteArray()));
		}
		// Lava that stopped being lava is no longer at risk right away.
		if (risk != null) {
			sendObsidianRisk(target);
		}
	}

	/**
	 * Scans chunks until there are none left to scan right now or
	 * System.nanoTime() reaches the deadline. Does nothing while the player or
	 * the dimension is missing (the session ends when the player leaves).
	 *
	 * @return the number of chunks scanned
	 */
	int scanSome(MinecraftServer server, long deadline) {
		ServerPlayer target = server.getPlayerList().getPlayer(player);
		ServerLevel level = server.getLevel(dimension);
		if (target == null || level == null) {
			return 0;
		}
		int scannedBefore = scanned.size();
		int minY = scanner.minY(level);
		int maxY = scanner.maxY(level);
		runBlocks(level);

		SavedChunk saved;
		while (System.nanoTime() < deadline && (saved = readChunks.poll()) != null) {
			readsInFlight--;
			int chunkX = ChunkPos.getX(saved.key());
			int chunkZ = ChunkPos.getZ(saved.key());
			// Loaded since it was read: the chunk in memory may have changed already.
			LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
			if (chunk != null) {
				scan(target, chunkX, chunkZ, chunk.getSections(), chunk.getMinSectionY(), minY, maxY);
				continue;
			}
			switch (saved.state()) {
				case GENERATED -> scan(target, chunkX, chunkZ, saved.sections(), level.getMinSectionY(), minY, maxY);
				case UNGENERATED -> ungenerated.add(saved.key());
				case UNREADABLE -> unreadable.add(saved.key());
			}
		}

		while (!queue.isEmpty() && System.nanoTime() < deadline) {
			long key = queue.firstLong();
			int chunkX = ChunkPos.getX(key);
			int chunkZ = ChunkPos.getZ(key);
			LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
			if (chunk != null) {
				queue.dequeueLong();
				scan(target, chunkX, chunkZ, chunk.getSections(), chunk.getMinSectionY(), minY, maxY);
			} else if (readsInFlight < MAX_READS_IN_FLIGHT) {
				queue.dequeueLong();
				read(level, key);
			} else {
				break;
			}
		}

		if (!finished && queue.isEmpty() && readsInFlight == 0) {
			finished = true;
			ServerPlayNetworking.send(target, new ScanFinishedPayload(scanId,
					ungenerated.toLongArray(), unreadable.toLongArray(), riskSettings != null));
		}

		// A run spans the whole region, so its line is only worked out once the
		// scan is done: recomputing it each time a chunk along it was scanned
		// would redo the same lines over and over.
		if (finished && fallingRuns.hasDirtyLines()) {
			fallingRuns.flush(runBlocks, scanner.layout().region(), fallingRunLength, deadline);
			sendFallingRuns(target);
		}
		// Like the runs, the prediction waits for the scan: it reads the same chunks again.
		if (finished && obsidianRisk(level) != null) {
			stepObsidianRisk(server, level, target, deadline);
		}
		return scanned.size() - scannedBefore;
	}

	/**
	 * The obsidian prediction of the eater area, made once the level is known;
	 * null when the scan does not ask for it, or the trenches leave no eater area.
	 */
	private ObsidianRiskTracker obsidianRisk(ServerLevel level) {
		ZoneLayout.Rect area = scanner.layout().eaterArea();
		if (risk == null && riskSettings != null && area.valid()) {
			FluidClasses classes = sharedClasses(TntBlast.explosionHeight(riskSettings.tntHeight()));
			ObsidianRiskSolver.Settings settings = ObsidianRiskSolver.Settings.of(
					riskSettings.layersPerPass(), riskSettings.sweeperY(),
					scanner.minY(level), classes);
			risk = new ObsidianRiskTracker(area.minX(), area.minZ(), area.maxX(), area.maxZ(),
					classes, settings, level.getMinY(), level.getMaxY());
		}
		return risk;
	}

	/** The classes for an eater whose blast is at the given height, shared while the config keeps it. */
	private static FluidClasses sharedClasses(double blastHeight) {
		if (riskClasses == null || riskClasses.blastHeight() != blastHeight) {
			riskClasses = new FluidClasses(blastHeight);
		}
		return riskClasses;
	}

	/** Stops the obsidian prediction's work when the server stops: a new server starts it again. */
	static void stopObsidianRisk() {
		if (riskSolver != null) {
			riskSolver.shutdownNow();
			riskSolver = null;
		}
		riskClasses = null;
	}

	private static ExecutorService riskSolver() {
		if (riskSolver == null) {
			riskSolver = Executors.newSingleThreadExecutor(task -> {
				Thread thread = new Thread(task, "PeriScan obsidian prediction");
				thread.setDaemon(true);
				return thread;
			});
		}
		return riskSolver;
	}

	/**
	 * Moves the obsidian prediction on: takes the result of the area worked out
	 * last, loads the chunks of the next area due (the loaded ones here, the
	 * others from the save in the background) and hands it to the solver.
	 */
	private void stepObsidianRisk(MinecraftServer server, ServerLevel level, ServerPlayer target, long deadline) {
		ObsidianRiskTracker risk = this.risk;
		if (riskSolving != null) {
			if (!riskSolving.isDone()) {
				return;
			}
			try {
				risk.apply(riskArea, riskSolving.join());
			} catch (RuntimeException e) {
				PeriScan.LOGGER.warn("PeriScan: could not work out the obsidian prediction of an area", e);
			}
			riskSolving = null;
			riskArea = -1;
			riskPassY = NO_PASS;
			sendObsidianRisk(target);
		}
		RiskChunk read;
		while ((read = riskRead.poll()) != null) {
			riskReading.remove(read.key());
			risk.putChunk(read.key(), read.classes());
		}
		if (riskArea == -1) {
			riskArea = risk.nextArea(server.getTickCount());
			if (riskArea == -1) {
				return;
			}
			riskMissing.clear();
			riskMissing.addAll(risk.missingChunks(riskArea));
		}
		while (!riskMissing.isEmpty() && System.nanoTime() < deadline) {
			long key = riskMissing.popLong();
			int chunkX = ChunkIndexedPositions.chunkX(key);
			int chunkZ = ChunkIndexedPositions.chunkZ(key);
			LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
			if (chunk != null) {
				risk.putChunk(key, risk.extract(chunk.getSections(), chunk.getMinSectionY()));
			} else if (riskReading.size() < MAX_READS_IN_FLIGHT) {
				readRiskChunk(level, risk, key, chunkX, chunkZ);
			} else {
				riskMissing.add(key);
				break;
			}
		}
		if (riskMissing.isEmpty() && riskReading.isEmpty()) {
			ObsidianRiskTracker.AreaWork work = risk.volume(riskArea);
			riskSolving = CompletableFuture.supplyAsync(() -> work.solve(y -> riskPassY = y), riskSolver());
		}
	}

	/** Reads a chunk the server has not loaded from the save, and classes its blocks, in the background. */
	private void readRiskChunk(ServerLevel level, ObsidianRiskTracker risk, long key, int chunkX, int chunkZ) {
		riskReading.add(key);
		ChunkPos pos = new ChunkPos(chunkX, chunkZ);
		level.getChunkSource().chunkMap.readChunk(pos)
				.thenApply(tag -> {
					SavedChunk saved = SavedChunk.parse(level, ChunkPosCompat.chunkKey(pos), tag);
					return saved.state() == SavedChunk.State.GENERATED
							? risk.extract(saved.sections(), level.getMinSectionY()) : null;
				})
				.exceptionally(e -> {
					PeriScan.LOGGER.warn("PeriScan: could not read chunk {} for the obsidian prediction", pos, e);
					return null;
				})
				.thenAccept(classes -> riskRead.add(new RiskChunk(key, classes)));
	}

	/**
	 * Tells the player, every RISK_PROGRESS_INTERVAL_TICKS, that an area of the
	 * obsidian prediction is being worked out, and the pass the solver is on.
	 * Nothing is sent while the areas wait for their blocks to settle.
	 */
	void sendObsidianRiskProgress(MinecraftServer server) {
		if (risk == null || riskArea == -1 && riskSolving == null
				|| server.getTickCount() % RISK_PROGRESS_INTERVAL_TICKS != 0) {
			return;
		}
		ServerPlayer target = server.getPlayerList().getPlayer(player);
		if (target == null || !ServerPlayNetworking.canSend(target, ObsidianRiskProgressPayload.TYPE)) {
			return;
		}
		int passY = riskPassY;
		ServerPlayNetworking.send(target, new ObsidianRiskProgressPayload(scanId,
				passY == NO_PASS ? OptionalInt.empty() : OptionalInt.of(passY)));
	}

	/** Sends the lava at risk of every chunk whose prediction changed since the last call. */
	private void sendObsidianRisk(ServerPlayer target) {
		ChunkIndexedPositions highlights = risk.highlights();
		List<ObsidianRiskPayload.ChunkLava> chunks = new ArrayList<>();
		int[] positionCount = {0};
		highlights.drainDirty(key -> {
			long[] positions = positionsIn(highlights, key);
			if (!chunks.isEmpty() && positionCount[0] + positions.length > RISK_POSITIONS_PER_PAYLOAD) {
				ServerPlayNetworking.send(target, new ObsidianRiskPayload(scanId, List.copyOf(chunks)));
				chunks.clear();
				positionCount[0] = 0;
			}
			chunks.add(new ObsidianRiskPayload.ChunkLava(ChunkIndexedPositions.chunkX(key),
					ChunkIndexedPositions.chunkZ(key), positions));
			positionCount[0] += positions.length;
		});
		if (!chunks.isEmpty()) {
			ServerPlayNetworking.send(target, new ObsidianRiskPayload(scanId, chunks));
		}
	}

	private RunBlockCache runBlocks(ServerLevel level) {
		if (runBlocks == null) {
			runBlocks = new RunBlockCache(scanner.minY(level), scanner.maxY(level));
		}
		return runBlocks;
	}

	/** Sends the run highlights of every chunk whose runs changed since the last call. */
	private void sendFallingRuns(ServerPlayer target) {
		LongOpenHashSet changed = new LongOpenHashSet();
		fallingRuns.alongXIndex().drainDirty(changed::add);
		fallingRuns.alongZIndex().drainDirty(changed::add);
		List<FallingRunsPayload.ChunkRuns> chunks = new ArrayList<>();
		LongIterator it = changed.iterator();
		while (it.hasNext()) {
			long key = it.nextLong();
			chunks.add(new FallingRunsPayload.ChunkRuns(ChunkIndexedPositions.chunkX(key), ChunkIndexedPositions.chunkZ(key),
					positionsIn(fallingRuns.alongXIndex(), key), positionsIn(fallingRuns.alongZIndex(), key)));
			if (chunks.size() == RUN_CHUNKS_PER_PAYLOAD) {
				ServerPlayNetworking.send(target, new FallingRunsPayload(scanId, chunks));
				chunks = new ArrayList<>();
			}
		}
		if (!chunks.isEmpty()) {
			ServerPlayNetworking.send(target, new FallingRunsPayload(scanId, chunks));
		}
	}

	private static long[] positionsIn(ChunkIndexedPositions set, long chunkKey) {
		LongOpenHashSet positions = set.chunkPositions(chunkKey);
		return positions == null ? new long[0] : positions.toLongArray();
	}

	/** Reads a chunk the server has not loaded from the save, in the background. */
	private void read(ServerLevel level, long key) {
		readsInFlight++;
		level.getChunkSource().chunkMap.readChunk(new ChunkPos(ChunkPos.getX(key), ChunkPos.getZ(key)))
				.thenApply(tag -> SavedChunk.parse(level, key, tag))
				.exceptionally(e -> {
					PeriScan.LOGGER.warn("PeriScan: could not read chunk {} for a scan",
							new ChunkPos(ChunkPos.getX(key), ChunkPos.getZ(key)), e);
					return SavedChunk.failed(key);
				})
				.thenAccept(readChunks::add);
	}

	private void scan(ServerPlayer target, int chunkX, int chunkZ, LevelChunkSection[] sections, int minSectionY,
			int minY, int maxY) {
		LongArrayList[] found = new LongArrayList[Zone.VALUES.length];
		for (int i = 0; i < found.length; i++) {
			found[i] = new LongArrayList();
		}
		scanner.scanChunk(chunkX, chunkZ, sections, minSectionY, minY, maxY,
				(zone, pos) -> found[zone.ordinal()].add(pos));
		long[][] positions = new long[found.length][];
		for (int i = 0; i < found.length; i++) {
			positions[i] = found[i].toLongArray();
		}
		ServerPlayNetworking.send(target, new ChunkResultPayload(scanId, chunkX, chunkZ, positions));
		scanned.add(ChunkPosCompat.chunkKey(new ChunkPos(chunkX, chunkZ)));

		List<ZoneLayout.TrenchStrip> strips = scanner.layout().trenchStrips();
		if (strips.stream().anyMatch(strip -> strip.rect().intersectsChunk(chunkX << 4, chunkZ << 4))) {
			runBlocks.storeChunk(chunkX, chunkZ, sections, minSectionY);
			// The lowest layers belong to the bottom trench zone (when enabled), not the trench inner.
			fallingRuns.markChunk(strips, chunkX, chunkZ, minY + scanner.bottomTrenchLayers(), maxY, runBlocks);
		}
	}
}
