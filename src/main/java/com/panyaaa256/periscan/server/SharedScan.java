package com.panyaaa256.periscan.server;

import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.compat.ChunkPosCompat;
import com.panyaaa256.periscan.persist.PeriProfile;
import com.panyaaa256.periscan.scan.ScanSettings;
import com.panyaaa256.periscan.scan.ZoneScanner;
import com.panyaaa256.periscan.zone.ZoneLayout;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongCollection;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * The scan of a server profile that the server config shares (see
 * {@link SharedScanConfig}): the server keeps it from the time it starts,
 * whether players look or not, and the sessions of the players who scan the
 * profile's area take their eater zone and obsidian prediction from it
 * instead of working them out again (see ServerScanSession).
 *
 * <p>It does not know the players' trenches or scanned heights: it finds the
 * blocks of the server's list in every column of the profile and every layer
 * of the dimension, and works the prediction out for the whole profile. Each
 * session cuts out the part its player's settings show (see {@link #cut}).
 *
 * <p>Its chunks are scanned like a session's, a few at a time (see
 * {@link #scanSome}), and the blocks that change in them afterwards are taken
 * in each tick (see {@link #applyBlockChanges}). Only touched on the server thread.
 */
final class SharedScan implements ScanWork {
	// Chunks read at once, so a large region does not flood the chunk loading
	// the world itself needs.
	private static final int MAX_READS_IN_FLIGHT = 32;

	/** What the scan knows of a chunk of the profile. */
	enum ChunkState {
		/** Not scanned yet. */
		PENDING,
		SCANNED,
		UNGENERATED,
		/** The server could not load it from the save. */
		UNREADABLE;

		private static final ChunkState[] VALUES = values();
	}

	// The bits of a chunk in states: its ChunkState's ordinal, and whether it is
	// read again after it was found ungenerated or unreadable (see attach). The
	// ordinal takes the bits of STATE: at most 4 states (checked below).
	private static final int STATE = 3;
	private static final int RETRIED = 4;

	static {
		if (ChunkState.VALUES.length > STATE + 1) {
			throw new IllegalStateException(ChunkState.VALUES.length + " chunk states do not fit the bits of STATE");
		}
	}

	private final String name;
	private final ResourceKey<Level> dimension;
	private final ZoneLayout.Rect region;
	private final ScanSettings settings;
	// The eater the prediction is worked out for, or null for none.
	private final ObsidianPredictionConfig.On prediction;
	private final ZoneScanner scanner;
	private final int minY;
	private final int maxY;

	// Chunks (ChunkPos longs) of the profile that have not had their turn yet.
	private final ChunkQueue queue;
	// The chunks of the profile that were not FULL at their turn, being read.
	private final ChunkReader reads = new ChunkReader();
	// What the scan knows of each chunk (see STATE and RETRIED), and how many are in each state.
	private final ChunkGrid states;
	private final int[] stateCounts = new int[ChunkState.VALUES.length];
	// The blocks of the server's list in the scanned chunks, as last scanned.
	private final FoundBlocks found;
	// For scan: the blocks of the server's list in the chunk being scanned (BlockPos longs).
	private final LongArrayList inChunk = new LongArrayList();
	// Positions (BlockPos longs) of the profile's columns whose block changed this tick.
	private final LongOpenHashSet changedBlocks = new LongOpenHashSet();
	// Null without a prediction.
	private final ObsidianRiskWork risk;
	// The sessions taking their eater zone and prediction from this scan.
	private final List<ServerScanSession> sessions = new ArrayList<>();
	// Problems of the server's block list, for the players who use this scan.
	private final List<Component> warnings;
	private final long startNanos = System.nanoTime();
	private boolean reported;
	// Whether the scan was done once (see caughtUp).
	private boolean caughtUp;

	/**
	 * Starts the scan of the profile. Unparsable entries of the server's list
	 * are appended to invalidEntries.
	 *
	 * @param prediction the eater to work the prediction out for, or null for none
	 */
	SharedScan(String name, PeriProfile area, ServerLevel level, ScanSettings settings,
			ObsidianPredictionConfig.On prediction, List<String> invalidEntries) {
		this.name = name;
		this.dimension = level.dimension();
		this.settings = settings;
		this.prediction = prediction;
		this.scanner = new ZoneScanner(dimension, area.minChunk(), area.maxChunk(), settings, invalidEntries);
		this.warnings = configWarnings(this.scanner, invalidEntries);
		this.region = scanner.layout().region();
		this.minY = scanner.minY(level);
		this.maxY = scanner.maxY(level);
		this.found = new FoundBlocks(minY);
		// The eater area is the whole profile (see SharedScanConfig.scanSettings).
		this.risk = prediction == null ? null
				: ObsidianRiskWork.of(prediction, scanner.layout().eaterArea(), minY, level);
		this.queue = new ChunkQueue(scanner.layout());
		this.states = ChunkGrid.covering(scanner.layout().scanBounds());
		scanner.layout().forEachChunk(key -> stateCounts[ChunkState.PENDING.ordinal()]++);
	}

	/** The name of the server profile. */
	String name() {
		return name;
	}

	ZoneScanner scanner() {
		return scanner;
	}

	/** The problems of the server's block list, as messages for the players. */
	List<Component> warnings() {
		return warnings;
	}

	/** Reports the server's list's unusable entries and unknown tags, in the log and for the players. */
	private static List<Component> configWarnings(ZoneScanner scanner, List<String> invalidEntries) {
		List<Component> warnings = new ArrayList<>();
		for (String entry : invalidEntries) {
			PeriScan.LOGGER.warn("PeriScan: {}: \"{}\" is neither a block nor a tag; ignored", SharedScanConfig.KEY, entry);
			warnings.add(Component.translatableWithFallback("periscan.msg.shared_invalid_entry",
					"PeriScan: the server's shared scan ignores \"%s\", which is neither a block nor a tag.", entry));
		}
		Map<TagKey<Block>, String> tags = new LinkedHashMap<>();
		scanner.collectTags(tags);
		tags.forEach((tag, entry) -> {
			if (BuiltInRegistries.BLOCK.get(tag).isEmpty()) {
				PeriScan.LOGGER.warn("PeriScan: {}: the world has no block tag {}; it matches nothing",
						SharedScanConfig.KEY, entry);
				warnings.add(Component.translatableWithFallback("periscan.msg.shared_unknown_tag",
						"PeriScan: this world has no tag %s, so it matches nothing in the server's shared scan. Check the spelling.",
						entry));
			}
		});
		return List.copyOf(warnings);
	}

	/** The number of chunks of the profile. */
	int chunkCount() {
		int count = 0;
		for (int stateCount : stateCounts) {
			count += stateCount;
		}
		return count;
	}

	private int count(ChunkState state) {
		return stateCounts[state.ordinal()];
	}

	/** Moves the chunk to the state, and tells the sessions when it has had its turn. */
	private void setState(long chunkKey, ChunkState state, boolean retried) {
		ChunkState was = state(chunkKey);
		stateCounts[was.ordinal()]--;
		stateCounts[state.ordinal()]++;
		states.set(chunkKey, state.ordinal() | (retried ? RETRIED : 0));
		if (state != ChunkState.PENDING) {
			for (ServerScanSession session : sessions) {
				session.sharedChunkDone(chunkKey);
			}
		}
	}

	/** Whether the scan is of exactly this area (chunk coordinates, inclusive). */
	boolean covers(ResourceKey<Level> dimension, int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ) {
		return this.dimension == dimension && region.minX() == minChunkX << 4 && region.minZ() == minChunkZ << 4
				&& region.maxX() == (maxChunkX << 4) + 15 && region.maxZ() == (maxChunkZ << 4) + 15;
	}

	/** Whether the scan is the one the server config and the profile ask for now. */
	boolean sameAs(ServerLevel level, PeriProfile area, ScanSettings settings, ObsidianPredictionConfig.On prediction) {
		return covers(level.dimension(), area.minX(), area.minZ(), area.maxX(), area.maxZ())
				&& this.settings.equals(settings) && Objects.equals(this.prediction, prediction);
	}

	/**
	 * Gives the session the scan's results from now on. The chunks found
	 * ungenerated or unreadable are read again, as a player's own scan reads
	 * every chunk again when it starts: generating them, then scanning again,
	 * gets them scanned.
	 */
	void attach(ServerScanSession session) {
		sessions.add(session);
		if (risk != null) {
			LongIterator it = risk.highlights().chunkKeys().iterator();
			while (it.hasNext()) {
				session.sharedRiskChanged(it.nextLong());
			}
		}
		retry(ChunkState.UNGENERATED);
		retry(ChunkState.UNREADABLE);
	}

	private void retry(ChunkState state) {
		if (count(state) == 0) {
			return;
		}
		LongArrayList chunks = new LongArrayList(count(state));
		states.forEach(state.ordinal(), chunks::add);
		for (int i = 0; i < chunks.size(); i++) {
			long key = chunks.getLong(i);
			setState(key, ChunkState.PENDING, true);
			queue.enqueue(key);
		}
	}

	/**
	 * Reads the chunk again, before the others, when the scan found it
	 * ungenerated or unreadable: a session found it generated since.
	 */
	void readAgain(long chunkKey) {
		ChunkState state = state(chunkKey);
		if (state == ChunkState.UNGENERATED || state == ChunkState.UNREADABLE) {
			setState(chunkKey, ChunkState.PENDING, true);
			queue.enqueueFirst(chunkKey);
		}
	}

	void detach(ServerScanSession session) {
		sessions.remove(session);
	}

	/** The sessions taking their results from this scan. Do not modify. */
	List<ServerScanSession> sessions() {
		return sessions;
	}

	/** Whether some session takes its results from this scan. */
	boolean watched() {
		return !sessions.isEmpty();
	}

	/** What the scan knows of the chunk (a ChunkPos long); PENDING outside the profile. */
	ChunkState state(long chunkKey) {
		return ChunkState.VALUES[states.get(chunkKey) & STATE];
	}

	/**
	 * The blocks of the server's list in the scanned chunk (a ChunkPos long),
	 * in the columns of the area and the layers from minY to maxY (inclusive):
	 * what a player whose settings have that area and those layers sees of them.
	 */
	long[] found(long chunkKey, ZoneLayout.Rect area, int minY, int maxY) {
		return found.cut(chunkKey, area, minY, maxY);
	}

	/** Whether the block (a BlockPos long) is of the server's list, as last scanned. */
	boolean foundAt(long pos) {
		return found.contains(pos);
	}

	/** The obsidian prediction, or null when the scan does not work one out. */
	ObsidianRiskWork risk() {
		return risk;
	}

	/**
	 * The positions (BlockPos longs) in the columns of the area and the
	 * layers from minY to maxY (inclusive): what a player whose settings have
	 * that area and those layers sees of them.
	 */
	static long[] cut(LongCollection positions, ZoneLayout.Rect area, int minY, int maxY) {
		if (positions == null || positions.isEmpty() || !area.valid()) {
			return new long[0];
		}
		LongArrayList kept = new LongArrayList(positions.size());
		LongIterator it = positions.iterator();
		while (it.hasNext()) {
			long pos = it.nextLong();
			int y = BlockPos.getY(pos);
			if (y >= minY && y <= maxY && area.contains(BlockPos.getX(pos), BlockPos.getZ(pos))) {
				kept.add(pos);
			}
		}
		return kept.toLongArray();
	}

	/** Remembers a block change in the profile's columns (see LevelChunkMixin). */
	void onBlockChanged(ResourceKey<Level> level, BlockPos pos) {
		if (level == dimension && region.contains(pos.getX(), pos.getZ())) {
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

	/** Ends the scan: the chunks it still reads lose their tickets. */
	void close(MinecraftServer server) {
		ServerLevel level = server.getLevel(dimension);
		reads.close(level);
		if (risk != null) {
			risk.close(level);
		}
		sessions.clear();
	}

	/**
	 * Takes in the blocks that changed this tick: those of scanned chunks are
	 * checked against the server's list again, and the prediction takes in
	 * every one. Chunks not scanned yet show their blocks as they are when they are.
	 */
	void applyBlockChanges(MinecraftServer server) {
		if (changedBlocks.isEmpty()) {
			return;
		}
		ServerLevel level = server.getLevel(dimension);
		if (level == null) {
			changedBlocks.clear();
			return;
		}
		long tick = server.getTickCount();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		LongIterator it = changedBlocks.iterator();
		while (it.hasNext()) {
			long key = it.nextLong();
			pos.set(BlockPos.getX(key), BlockPos.getY(key), BlockPos.getZ(key));
			LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
			if (chunk == null) {
				continue;
			}
			BlockState state = chunk.getBlockState(pos);
			if (risk != null) {
				risk.onBlockChanged(pos.getX(), pos.getY(), pos.getZ(), state, tick);
			}
			long chunkKey = chunkKeyOf(key);
			if (pos.getY() < minY || pos.getY() > maxY || state(chunkKey) != ChunkState.SCANNED) {
				continue;
			}
			found.update(key, scanner.zonesOf(pos.getX(), pos.getY(), pos.getZ(), state) != 0);
		}
		changedBlocks.clear();
	}

	/**
	 * Passes the chunks (ChunkIndexedPositions keys) whose prediction changed
	 * since the last call to the sessions.
	 */
	void publishRisk() {
		if (risk != null) {
			risk.highlights().drainDirty(key -> {
				for (ServerScanSession session : sessions) {
					session.sharedRiskChanged(key);
				}
			});
		}
	}

	/** Whether every chunk has had its turn and the prediction is up to date. */
	@Override
	public boolean done() {
		return queue.isEmpty() && reads.isEmpty() && (risk == null || risk.idle());
	}

	/**
	 * Whether the scan was done once: every chunk had its turn and the
	 * prediction was worked out. It stays so through later block changes,
	 * which a world with machines running in the profile may never stop.
	 */
	boolean caughtUp() {
		if (!caughtUp && done()) {
			caughtUp = true;
		}
		return caughtUp;
	}

	/**
	 * Scans chunks until there are none left to scan right now or
	 * System.nanoTime() reaches the deadline, then moves the prediction on.
	 *
	 * @return the number of chunks scanned
	 */
	@Override
	public int scanSome(MinecraftServer server, long deadline) {
		ServerLevel level = server.getLevel(dimension);
		if (level == null) {
			return 0;
		}
		int scannedBefore = count(ChunkState.SCANNED);
		long tick = server.getTickCount();
		reads.poll(level, deadline, (chunkX, chunkZ, state, chunk) -> {
			long key = ChunkPosCompat.chunkKey(chunkX, chunkZ);
			switch (state) {
				case GENERATED -> scan(chunkX, chunkZ, chunk.getSections(), chunk.getMinSectionY(), tick);
				case UNGENERATED -> setState(key, ChunkState.UNGENERATED, false);
				case UNREADABLE -> setState(key, ChunkState.UNREADABLE, false);
			}
		});
		while (!queue.isEmpty() && System.nanoTime() < deadline) {
			long key = queue.first();
			int chunkX = ChunkPos.getX(key);
			int chunkZ = ChunkPos.getZ(key);
			LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
			if (chunk != null) {
				queue.dequeue();
				scan(chunkX, chunkZ, chunk.getSections(), chunk.getMinSectionY(), tick);
			} else if (reads.size() < MAX_READS_IN_FLIGHT) {
				queue.dequeue();
				reads.read(level, chunkX, chunkZ);
			} else {
				break;
			}
		}
		reads.start(level);
		boolean scannedAll = queue.isEmpty() && reads.isEmpty();
		if (scannedAll && !reported) {
			reported = true;
			PeriScan.LOGGER.info("PeriScan: scanned server profile {} for everyone in {} s: {} chunks, {} not generated, {} unreadable",
					name, String.format(Locale.ROOT, "%.1f", (System.nanoTime() - startNanos) / 1e9),
					count(ChunkState.SCANNED), count(ChunkState.UNGENERATED), count(ChunkState.UNREADABLE));
		}
		// The prediction waits for the scan, as a player's does: it reads the same chunks again.
		if (scannedAll && risk != null) {
			risk.step(server, level, deadline);
		}
		return count(ChunkState.SCANNED) - scannedBefore;
	}

	private void scan(int chunkX, int chunkZ, LevelChunkSection[] sections, int minSectionY, long tick) {
		long key = ChunkPosCompat.chunkKey(chunkX, chunkZ);
		inChunk.clear();
		scanner.scanChunk(chunkX, chunkZ, sections, minSectionY, minY, maxY, (zone, pos) -> inChunk.add(pos));
		found.putChunk(chunkX, chunkZ, inChunk);
		boolean retried = (states.get(key) & RETRIED) != 0;
		setState(key, ChunkState.SCANNED, false);
		// A chunk generated since it was found ungenerated: the prediction around it read it without blocks.
		if (retried && risk != null) {
			risk.tracker().chunkChanged(chunkX, chunkZ, tick);
		}
	}

	/** The lava at risk in the chunk (a ChunkIndexedPositions key), or null for none. Do not modify. */
	LongOpenHashSet riskPositions(long chunkKey) {
		return risk == null ? null : risk.highlights().chunkPositions(chunkKey);
	}

	private static long chunkKeyOf(long pos) {
		return ChunkPosCompat.chunkKey(BlockPos.getX(pos) >> 4, BlockPos.getZ(pos) >> 4);
	}
}
