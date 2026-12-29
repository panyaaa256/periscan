package com.panyaaa256.periscan.server;

import com.panyaaa256.periscan.compat.ChunkPosCompat;
import com.panyaaa256.periscan.network.ScanStartPayload;
import com.panyaaa256.periscan.scan.ObsidianRiskTracker;
import com.panyaaa256.periscan.scan.ZoneScanner;
import com.panyaaa256.periscan.server.config.ObsidianPredictionConfig;
import com.panyaaa256.periscan.zone.ScanSettings;
import com.panyaaa256.periscan.zone.Zone;
import com.panyaaa256.periscan.zone.ZoneLayout;
import it.unimi.dsi.fastutil.bytes.ByteArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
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
import java.util.UUID;

/**
 * One player's scan on the server. The chunks of the region are scanned a few
 * at a time (see scanSome): FULL chunks as they are, the others once a
 * ChunkReader has them, as the server holds them or from the save. Each
 * chunk's highlights are sent to the player in the tick it is scanned, with
 * the others of that tick (see ScanResultSender), and ScanFinishedPayload follows
 * the last. Blocks that change in scanned chunks
 * afterwards are sent each tick (see sendBlockUpdates), until the session ends
 * (see close). Falling-block runs, and the lava the world eater will turn to
 * obsidian when the scan asks for it, are worked out once the scan is done,
 * and kept up to date from then on.
 *
 * <p>When the server shares the scan of the area (see {@link SharedScan}),
 * the session scans the zones of the trenches itself and takes the eater zone
 * and the obsidian prediction from the shared scan, cut to the player's eater
 * area and scanned height. The chunks only the eater zone covers are then
 * not read at all, and a chunk is sent once the shared scan has it. Once
 * every chunk was sent, the player's settings can change without a new scan
 * when the trenches and the scanned height stay (see change): the session
 * goes on, and only the eater zone and the prediction are cut again and sent.
 */
final class ServerScanSession implements ScanWork, SharedScanListener {
	// Ticks between ObsidianRiskProgressPayloads while an area is worked out.
	private static final int RISK_PROGRESS_INTERVAL_TICKS = 20;
	// Lava-at-risk chunk entries of a shared scan sent to one player per tick: they are
	// already in memory, so a large region would otherwise be sent all at once.
	private static final int RISK_CHUNKS_PER_TICK = 256;
	// The bits of a chunk in chunks: the player has its highlights (in a
	// ChunkResultsPayload); it had its turn before the shared scan had it, and waits for it; the
	// shared scan was asked to read it again, as the session found it generated (see sharedHas).
	private static final int SENT = 1;
	private static final int WAITING = 2;
	private static final int ASKED_AGAIN = 4;

	private final UUID player;
	// Sends what the session finds, as the answer to the player's scan request or
	// their last change of settings, if any (see change).
	private final ScanResultSender sender;
	private final ResourceKey<Level> dimension;
	// The zones as the player's settings have them: which chunks the player
	// gets, and which columns' changes matter.
	private ZoneLayout layout;
	// What the session scans itself: every zone, or every zone but the
	// eater's when it takes that from the shared scan. A change of settings
	// keeps it (see canChangeTo).
	private final ZoneScanner scanner;
	// The shared scan the eater zone and the prediction come from, or null.
	private final SharedScan shared;
	// Whether the player's settings have the eater zone on.
	private boolean eaterShown;
	// Whether the scan asks for the obsidian prediction where there is one (see asksForObsidianPrediction).
	private boolean asksRisk;
	// Chunks (ChunkPos longs) of the region that have not had their turn yet:
	// after a change of settings, those of the eater zone.
	private ChunkQueue queue;
	// The chunks of the region that were not FULL at their turn, being read.
	private final ChunkReader reads = new ChunkReader();
	private final LongOpenHashSet ungenerated = new LongOpenHashSet();
	private final LongOpenHashSet unreadable = new LongOpenHashSet();
	// What the session knows of each chunk (see SENT), and how many are waiting.
	private final ChunkGrid chunks;
	private int waitingCount;
	// Whether the player has been told that every chunk of the scan request
	// has had its turn.
	private boolean finished;
	// Whether every chunk of the region has had its turn once: the zones the
	// session scans itself are sent, and stay so through a change of settings.
	private boolean scanned;
	// Positions (BlockPos longs) whose block changed this tick, in the region's zone columns
	// or, with the obsidian prediction, its eater area (see onBlockChanged).
	private final LongOpenHashSet changedBlocks = new LongOpenHashSet();
	// The falling-block runs of the trenches; like the other trench zones, the session's own.
	private final FallingRunWork fallingRuns;

	// The eater of the obsidian prediction the session works out itself, as
	// the server config had it when the scan started; null when the scan does
	// not ask for it (or is not of the Overworld), the server has it off, or
	// the prediction comes from the shared scan. The prediction itself is made
	// once the level is known (see obsidianRisk()).
	private final ObsidianPredictionConfig.On riskSettings;
	private ObsidianRiskWork risk;
	// Chunks (ChunkIndexedPositions keys) whose prediction in the shared scan changed since it was last sent.
	private final LongOpenHashSet sharedRiskChanged = new LongOpenHashSet();

	/**
	 * @param configured the server config's obsidian prediction when the scan
	 *                   starts; the scan works the prediction out only when it
	 *                   asks for it and this is {@link ObsidianPredictionConfig.On}
	 * @param shared     the shared scan of exactly the scan's area, or null;
	 *                   the session attaches itself to it
	 */
	ServerScanSession(UUID player, ScanStartPayload request, ObsidianPredictionConfig configured, SharedScan shared) {
		this.player = player;
		this.sender = new ScanResultSender(request.scanId());
		this.dimension = request.dimension();
		this.shared = shared;
		ScanSettings settings = request.settings();
		this.eaterShown = settings.eater().enabled();
		this.asksRisk = asksForObsidianPrediction(request);
		// Problems with the entries are not reported from here: the client compiles
		// the same settings itself and shows them.
		ScanSettings own = shared == null ? settings
				: settings.withEater(new ScanSettings.BlockZone(false, settings.eater().blocks(), settings.eater().waterlogged()));
		this.scanner = new ZoneScanner(request.dimension(), request.cornerA(), request.cornerB(), own, new ArrayList<>());
		this.layout = shared == null ? scanner.layout()
				: ZoneLayout.of(request.cornerA(), request.cornerB(), ZoneLayout.Settings.from(settings));
		this.fallingRuns = new FallingRunWork(scanner);
		this.riskSettings = shared == null && asksRisk && configured instanceof ObsidianPredictionConfig.On on
				? on : null;
		this.queue = new ChunkQueue(layout);
		// Every zone of the area, whatever the settings: the "outside the trench"
		// lines reach one block past the region.
		ZoneLayout.Rect region = layout.region();
		this.chunks = ChunkGrid.covering(new ZoneLayout.Rect(region.minX() - 1, region.minZ() - 1,
				region.maxX() + 1, region.maxZ() + 1));
	}

	/**
	 * Whether every chunk has had its turn, the player has been told, and the
	 * runs and the obsidian prediction the session works out are up to date.
	 */
	@Override
	public boolean done() {
		return finished && fallingRuns.idle() && (risk == null || risk.idle());
	}

	/**
	 * Whether the scan asks for the obsidian prediction where there is one: in
	 * the Overworld (see {@link ObsidianRiskTracker#appliesTo}).
	 */
	static boolean asksForObsidianPrediction(ScanStartPayload request) {
		return request.settings().obsidianRisk() && ObsidianRiskTracker.appliesTo(request.dimension());
	}

	/** Whether the player gets the obsidian prediction: the scan asks for it, and the server works it out. */
	private boolean predicts() {
		return shared != null ? asksRisk && shared.risk() != null : riskSettings != null;
	}

	/** Whether the player's settings have the eater zone on. */
	boolean eaterShown() {
		return eaterShown;
	}

	/**
	 * Whether the session can go on with the request's settings (see change):
	 * it takes the eater zone and the prediction from the shared scan the
	 * server has for the area now, every chunk has had its turn, and the
	 * request is of the same area, trenches and scanned height. Only the eater
	 * zone and the prediction may differ.
	 *
	 * @param current the shared scan of the request's area, or null
	 */
	boolean canChangeTo(ScanStartPayload request, SharedScan current) {
		return shared != null && shared == current && scanned && request.dimension() == dimension
				&& request.settings().scansTrenchesLike(scanner.settings())
				&& ZoneLayout.of(request.cornerA(), request.cornerB(), ZoneLayout.Settings.from(request.settings()))
						.region().equals(layout.region());
	}

	/**
	 * Goes on with the request's settings, for which {@link #canChangeTo}
	 * holds, and its number. The zones the session scans itself, and their
	 * runs, are not sent again: the player keeps them. Every chunk of the eater
	 * zone has its turn again, to be cut from the shared scan, and the
	 * prediction of every chunk is sent again; ScanFinishedPayload follows.
	 */
	void change(ScanStartPayload request) {
		ScanSettings settings = request.settings();
		sender.answer(request.scanId());
		this.eaterShown = settings.eater().enabled();
		this.asksRisk = asksForObsidianPrediction(request);
		ZoneLayout.Settings layoutSettings = ZoneLayout.Settings.from(settings);
		this.layout = ZoneLayout.of(request.cornerA(), request.cornerB(), layoutSettings);
		// Empty while the eater zone is off.
		this.queue = new ChunkQueue(ZoneLayout.of(request.cornerA(), request.cornerB(), layoutSettings.eaterOnly()));
		finished = false;
		// The chunks a change before this one had yet to cut are in the queue again.
		chunks.removeFlagEverywhere(WAITING);
		waitingCount = 0;
		// Chunks that are no longer the player's, and those cut again, are listed anew.
		ungenerated.removeIf(key -> !layout.intersectsChunk(ChunkPos.getX(key), ChunkPos.getZ(key)) || cutAgain(key));
		unreadable.removeIf(key -> !layout.intersectsChunk(ChunkPos.getX(key), ChunkPos.getZ(key)) || cutAgain(key));
		sharedRiskChanged.clear();
		if (asksRisk && shared.risk() != null) {
			sharedRiskChanged.addAll(shared.risk().highlights().chunkKeys());
		}
	}

	/**
	 * Whether a change of settings gives the chunk (a ChunkPos long) its turn
	 * again: the player gets the shared scan's eater zone in it, and the
	 * session does not scan it or has sent the zones it scans there. The
	 * chunks whose zones the session could not scan stay as they were.
	 */
	private boolean cutAgain(long chunkKey) {
		int chunkX = ChunkPos.getX(chunkKey);
		int chunkZ = ChunkPos.getZ(chunkKey);
		return needsShared(chunkX, chunkZ)
				&& ((chunks.get(chunkKey) & SENT) != 0 || !scanner.layout().intersectsChunk(chunkX, chunkZ));
	}

	/**
	 * Remembers a block change in this session's dimension, in its zone columns
	 * or its eater area when it works out the obsidian prediction (see LevelChunkMixin).
	 */
	void onBlockChanged(ResourceKey<Level> level, BlockPos pos) {
		if (level == dimension && (layout.containsColumn(pos.getX(), pos.getZ())
				|| riskSettings != null && layout.eaterArea().contains(pos.getX(), pos.getZ()))) {
			changedBlocks.add(pos.asLong());
		}
	}

	/** The server could not load a chunk from the save (see MinecraftServerMixin). */
	void onChunkLoadFailure(ResourceKey<Level> level, ChunkPos pos) {
		if (level == dimension) {
			reads.onLoadFailure(pos);
			if (risk != null) {
				risk.onChunkLoadFailure(pos);
			}
		}
	}

	/** Ends the session: the chunks it still reads lose their tickets, and the shared scan lets it go. */
	void close(MinecraftServer server) {
		ServerLevel level = server.getLevel(dimension);
		reads.close(level);
		if (risk != null) {
			risk.close(level);
		}
		if (shared != null) {
			shared.detach(this);
		}
	}

	/**
	 * The shared scan has had the chunk's turn (a ChunkPos long): if it waits
	 * for that, the chunk has its turn again, before the others.
	 */
	@Override
	public void sharedChunkDone(long chunkKey) {
		if (chunks.removeFlag(chunkKey, WAITING)) {
			waitingCount--;
			queue.enqueueFirst(chunkKey);
		}
	}

	/** Marks the chunk (a ChunkPos long) as waiting for the shared scan. */
	private void waitForShared(long chunkKey) {
		if (chunks.addFlag(chunkKey, WAITING)) {
			waitingCount++;
		}
	}

	/** The shared scan's prediction changed in the chunk (a ChunkIndexedPositions key). */
	@Override
	public void sharedRiskChanged(long chunkKey) {
		if (asksRisk) {
			sharedRiskChanged.add(chunkKey);
		}
	}

	/**
	 * The shared scan the session takes its results from was made again or
	 * ended: the session keeps it, and the player is told to scan again.
	 */
	@Override
	public void sharedScanRetired(MinecraftServer server, String profile) {
		ServerPlayer target = server.getPlayerList().getPlayer(player);
		if (target != null) {
			target.sendSystemMessage(ScanMessages.retiredMessage(profile));
		}
	}

	/**
	 * Sends the zones of the blocks that changed this tick in scanned chunks.
	 * Chunks not scanned yet show their blocks as they are when they are. The
	 * shared scan, if any, has taken this tick's changes in already.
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
		ObsidianRiskWork risk = obsidianRisk(level);
		long tick = server.getTickCount();
		boolean sharedEater = shared != null && eaterShown;
		ZoneLayout.Rect eaterArea = layout.eaterArea();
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
			if (pos.getY() < minY || pos.getY() > maxY || !layout.containsColumn(pos.getX(), pos.getZ())
					|| (chunks.get(chunkX, chunkZ) & SENT) == 0) {
				continue;
			}
			int mask = scanner.zonesOf(pos.getX(), pos.getY(), pos.getZ(), state);
			if (sharedEater && eaterArea.contains(pos.getX(), pos.getZ()) && shared.foundAt(key)) {
				mask |= Zone.EATER.mask();
			}
			positions.add(key);
			zoneMasks.add((byte) mask);
			fallingRuns.onBlockChanged(pos.getX(), pos.getY(), pos.getZ(), state, minY, maxY);
		}
		changedBlocks.clear();
		sender.sendBlockUpdates(target, positions.toLongArray(), zoneMasks.toByteArray());
		// Lava that stopped being lava is no longer at risk right away.
		if (risk != null) {
			sender.sendObsidianRisk(target, risk.highlights());
		}
	}

	/**
	 * Scans chunks until there are none left to scan right now or
	 * System.nanoTime() reaches the deadline. Does nothing while the player or
	 * the dimension is missing (the session ends when the player leaves).
	 *
	 * @return the number of chunks scanned
	 */
	@Override
	public int scanSome(MinecraftServer server, long deadline) {
		ServerPlayer target = server.getPlayerList().getPlayer(player);
		ServerLevel level = server.getLevel(dimension);
		if (target == null || level == null) {
			return 0;
		}
		sender.startTick();
		int minY = scanner.minY(level);
		int maxY = scanner.maxY(level);

		reads.poll(level, deadline, (chunkX, chunkZ, state, chunk) -> {
			switch (state) {
				case GENERATED -> scan(target, chunkX, chunkZ, chunk.getSections(), chunk.getMinSectionY(), minY, maxY);
				case UNGENERATED -> ungenerated.add(ChunkPosCompat.chunkKey(chunkX, chunkZ));
				case UNREADABLE -> unreadable.add(ChunkPosCompat.chunkKey(chunkX, chunkZ));
			}
		});

		// The chunks the shared scan has had since their turn are back in the
		// queue, before the others (see sharedChunkDone).
		while (!queue.isEmpty() && System.nanoTime() < deadline && !sender.tickFull()) {
			long key = queue.first();
			int chunkX = ChunkPos.getX(key);
			int chunkZ = ChunkPos.getZ(key);
			if (shared != null && needsShared(chunkX, chunkZ)) {
				// After a change of settings (see change), the chunks whose zones the
				// session could not scan stay listed as they were.
				if (scanned && !cutAgain(key)) {
					queue.dequeue();
					continue;
				}
				SharedScan.ChunkState state = shared.state(key);
				if (state == SharedScan.ChunkState.PENDING) {
					queue.dequeue();
					waitForShared(key);
					continue;
				}
				// Only the eater zone covers it, or the player has the other zones of
				// it from before the settings changed: nothing to read.
				boolean scansItself = scanner.layout().intersectsChunk(chunkX, chunkZ);
				if (scanned || !scansItself) {
					queue.dequeue();
					if (state == SharedScan.ChunkState.SCANNED) {
						addResult(target, chunkX, chunkZ, new long[Zone.VALUES.length][], minY, maxY);
					} else if (scansItself) {
						// The session found it generated (see sharedHas).
						askSharedAgain(key, state);
					} else {
						(state == SharedScan.ChunkState.UNGENERATED ? ungenerated : unreadable).add(key);
					}
					continue;
				}
			}
			LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
			if (chunk != null) {
				queue.dequeue();
				scan(target, chunkX, chunkZ, chunk.getSections(), chunk.getMinSectionY(), minY, maxY);
			} else if (reads.hasRoom()) {
				queue.dequeue();
				reads.read(level, chunkX, chunkZ);
			} else {
				break;
			}
		}
		reads.start(level);
		// Before ScanFinishedPayload, which tells the client every other chunk was sent.
		sender.flushChunks(target);

		if (!finished && queue.isEmpty() && reads.isEmpty() && waitingCount == 0) {
			finished = true;
			scanned = true;
			sender.sendFinished(target, ungenerated, unreadable, predicts());
		}

		// A run spans the whole region, so its line is only worked out once the
		// scan is done: recomputing it each time a chunk along it was scanned
		// would redo the same lines over and over. A change of settings keeps them.
		if (scanned && !fallingRuns.idle()) {
			fallingRuns.step(minY, maxY, deadline);
			sender.sendFallingRuns(target, fallingRuns.runs());
		}
		// Like the runs, the prediction waits for the scan: it reads the same chunks again.
		if (scanned && obsidianRisk(level) != null && risk.step(server, level, deadline)) {
			sender.sendObsidianRisk(target, risk.highlights());
		}
		return sender.chunksThisTick();
	}

	/** Whether the player gets the shared scan's eater zone in the chunk. */
	private boolean needsShared(int chunkX, int chunkZ) {
		ZoneLayout.Rect eaterArea = layout.eaterArea();
		return eaterShown && eaterArea.valid() && eaterArea.intersectsChunk(chunkX << 4, chunkZ << 4);
	}

	/**
	 * The obsidian prediction of the player's eater area the session works
	 * out itself, made once the level is known; null when it does not work
	 * one out, or the trenches leave no eater area.
	 */
	private ObsidianRiskWork obsidianRisk(ServerLevel level) {
		if (risk == null && riskSettings != null) {
			risk = ObsidianRiskWork.of(riskSettings, layout.eaterArea(), scanner.minY(level), level);
		}
		return risk;
	}

	/**
	 * Tells the player, every RISK_PROGRESS_INTERVAL_TICKS, that an area of the
	 * obsidian prediction is being worked out, and the pass the solver is on.
	 * Nothing is sent while the areas wait for their blocks to settle.
	 */
	void sendObsidianRiskProgress(MinecraftServer server) {
		ObsidianRiskWork work = shared == null ? risk : predicts() ? shared.risk() : null;
		if (work == null || !work.working() || server.getTickCount() % RISK_PROGRESS_INTERVAL_TICKS != 0) {
			return;
		}
		ServerPlayer target = server.getPlayerList().getPlayer(player);
		if (target != null) {
			sender.sendObsidianRiskProgress(target, work.passY());
		}
	}

	/**
	 * Sends the shared scan's lava at risk, cut to the player's eater area and
	 * scanned height, of every chunk whose prediction changed since the last call.
	 */
	void sendSharedRisk(MinecraftServer server) {
		if (sharedRiskChanged.isEmpty()) {
			return;
		}
		ServerPlayer target = server.getPlayerList().getPlayer(player);
		ServerLevel level = server.getLevel(dimension);
		if (target == null || level == null) {
			return;
		}
		ZoneLayout.Rect eaterArea = layout.eaterArea();
		int minY = scanner.minY(level);
		LongArrayList changed = new LongArrayList();
		LongIterator it = sharedRiskChanged.iterator();
		while (it.hasNext() && changed.size() < RISK_CHUNKS_PER_TICK) {
			changed.add(it.nextLong());
			it.remove();
		}
		sender.sendObsidianRisk(target, changed,
				key -> SharedScan.cut(shared.riskPositions(key), eaterArea, minY, Integer.MAX_VALUE));
	}

	/** Scans the zones of the chunk the session scans itself, and sends the chunk once the shared scan has it too. */
	private void scan(ServerPlayer target, int chunkX, int chunkZ, LevelChunkSection[] sections, int minSectionY,
			int minY, int maxY) {
		if (shared != null && needsShared(chunkX, chunkZ) && !sharedHas(chunkX, chunkZ)) {
			return;
		}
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
		addResult(target, chunkX, chunkZ, positions, minY, maxY);
		fallingRuns.putChunk(chunkX, chunkZ, sections, minSectionY, minY, maxY);
	}

	/**
	 * Whether the shared scan has scanned the chunk, which the session found
	 * generated. When the shared scan found it ungenerated or unreadable (it
	 * was generated since, for example), the shared scan is asked to read it
	 * again, once, and the chunk waits for it; when it still cannot, the chunk
	 * is counted as the shared scan has it. Either way it is not sent without
	 * its eater zone.
	 */
	private boolean sharedHas(int chunkX, int chunkZ) {
		long key = ChunkPosCompat.chunkKey(chunkX, chunkZ);
		SharedScan.ChunkState state = shared.state(key);
		switch (state) {
			case SCANNED -> {
				return true;
			}
			case PENDING -> waitForShared(key);
			default -> askSharedAgain(key, state);
		}
		return false;
	}

	/**
	 * The shared scan found the chunk (a ChunkPos long) ungenerated or
	 * unreadable, and the session found it generated: the shared scan is asked
	 * to read it again, once, and the chunk waits for it. When it still
	 * cannot, the chunk is listed as the shared scan has it.
	 */
	private void askSharedAgain(long key, SharedScan.ChunkState state) {
		if (chunks.addFlag(key, ASKED_AGAIN)) {
			shared.readAgain(key);
			waitForShared(key);
		} else {
			(state == SharedScan.ChunkState.UNGENERATED ? ungenerated : unreadable).add(key);
		}
	}

	/**
	 * Adds the chunk's highlights, given by zone (null for none), to the
	 * results of the tick, with the shared scan's eater zone where the player
	 * gets it.
	 */
	private void addResult(ServerPlayer target, int chunkX, int chunkZ, long[][] positions, int minY, int maxY) {
		long key = ChunkPosCompat.chunkKey(chunkX, chunkZ);
		if (shared != null && needsShared(chunkX, chunkZ)) {
			positions[Zone.EATER.ordinal()] = shared.found(key, layout.eaterArea(), minY, maxY);
		}
		sender.addChunk(target, chunkX, chunkZ, positions);
		chunks.addFlag(key, SENT);
	}
}
