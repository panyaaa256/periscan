package com.panyaaa256.periscan.server;

import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.compat.ChunkPosCompat;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Reads the chunks a session needs that the server does not have at FULL, as
 * the server holds them. A ticket of PeriScan's own, at the level that loads
 * no more than a chunk's saved data (ChunkStatus.EMPTY), has the server keep
 * the chunk it has in memory, or load it from the save. Nothing is generated,
 * and the chunks around are not loaded.
 *
 * <p>Reading the save itself would miss the changes of a chunk the server
 * still holds below FULL (around the loaded area, or waiting to be unloaded):
 * they are saved a while later, and not at all while saving is off. Blocks
 * only change in FULL chunks, through LevelChunk#setBlockState (see
 * LevelChunkMixin), so what a read finds stays right until a change the
 * sessions see.
 *
 * <p>A chunk keeps its ticket until the sink has had it. Only touched on the
 * server thread.
 */
final class ChunkReader {
	// Chunks one reader reads at once, so a large region or area does not flood
	// the chunk loading the world itself needs.
	private static final int MAX_READS_IN_FLIGHT = 32;
	// Loads a chunk without generating it, and is not saved with the world.
	// Tickets are told apart by the identity of their type, so it is PeriScan's alone.
	private static final TicketType TICKET = new TicketType(TicketType.NO_TIMEOUT, TicketType.FLAG_LOADING);
	// The readers holding each chunk's ticket, by dimension: tickets of the same
	// type and level are one, however many sessions read the chunk.
	private static final Map<ResourceKey<Level>, Long2IntOpenHashMap> HOLDERS = new HashMap<>();

	/** What a read found. */
	enum State {
		GENERATED,
		// No data, or a chunk whose generation has not finished (not FULL).
		UNGENERATED,
		// The server could not load the chunk from the save (see the server log).
		UNREADABLE
	}

	/** Takes the chunks whose read is done. */
	@FunctionalInterface
	interface Sink {
		/**
		 * @param chunk the chunk when it is GENERATED, else null; its ticket is
		 *              taken off after the call, so use it only during the call
		 */
		void read(int chunkX, int chunkZ, State state, ChunkAccess chunk);
	}

	// The chunks being read (ChunkPos longs), in the order they were asked
	// for, with their load (null until start schedules it).
	private final Long2ObjectLinkedOpenHashMap<CompletableFuture<ChunkResult<ChunkAccess>>> reads =
			new Long2ObjectLinkedOpenHashMap<>();
	private final LongArrayList unscheduled = new LongArrayList();
	// Reads of chunks the server failed to load from the save (see onLoadFailure).
	private final LongOpenHashSet failed = new LongOpenHashSet();

	/** Registers the ticket type, so it has a name in the server's debug output. Call once, when the mod starts. */
	static void register() {
		Registry.register(BuiltInRegistries.TICKET_TYPE, PeriScan.id("scan_read"), TICKET);
	}

	/** Forgets the tickets of the server that stopped: a new server has none of them. */
	static void serverStopped() {
		HOLDERS.clear();
	}

	/** Whether another read may start now (see MAX_READS_IN_FLIGHT); the callers wait for one to be done otherwise. */
	boolean hasRoom() {
		return reads.size() < MAX_READS_IN_FLIGHT;
	}

	boolean isEmpty() {
		return reads.isEmpty();
	}

	/**
	 * Starts reading the chunk: its ticket goes on now, and its load is
	 * scheduled by {@link #start}. Does nothing while it is being read.
	 */
	void read(ServerLevel level, int chunkX, int chunkZ) {
		ChunkPos pos = new ChunkPos(chunkX, chunkZ);
		long key = ChunkPosCompat.chunkKey(pos);
		if (reads.containsKey(key)) {
			return;
		}
		Long2IntOpenHashMap holders = HOLDERS.computeIfAbsent(level.dimension(), dimension -> new Long2IntOpenHashMap());
		if (holders.addTo(key, 1) == 0) {
			level.getChunkSource().addTicketWithRadius(TICKET, pos, ticketRadius());
		}
		reads.put(key, null);
		unscheduled.add(key);
	}

	/**
	 * Schedules the loads of the chunks asked for since the last call. Their
	 * tickets take effect first, as for vanilla's own getChunk. A chunk the
	 * server holds already is done at once.
	 */
	void start(ServerLevel level) {
		if (unscheduled.isEmpty()) {
			return;
		}
		ServerChunkCache chunks = level.getChunkSource();
		chunks.runDistanceManagerUpdates();
		int left = 0;
		for (int i = 0; i < unscheduled.size(); i++) {
			long key = unscheduled.getLong(i);
			ChunkHolder holder = chunks.chunkMap.getUpdatingChunkIfPresent(key);
			if (holder == null) {
				// The ticket made one, so this should not happen; tried again next time.
				unscheduled.set(left++, key);
				continue;
			}
			reads.put(key, holder.scheduleChunkGenerationTask(ChunkStatus.EMPTY, chunks.chunkMap));
		}
		unscheduled.size(left);
	}

	/**
	 * Hands the chunks whose read is done to the sink, in the order they were
	 * asked for, until there are none left or System.nanoTime() reaches the
	 * deadline, and takes their tickets off. The sink must not start reads.
	 */
	void poll(ServerLevel level, long deadline, Sink sink) {
		ServerChunkCache chunks = level.getChunkSource();
		var it = reads.long2ObjectEntrySet().fastIterator();
		while (it.hasNext() && System.nanoTime() < deadline) {
			var entry = it.next();
			CompletableFuture<ChunkResult<ChunkAccess>> load = entry.getValue();
			if (load == null || !load.isDone()) {
				continue;
			}
			long key = entry.getLongKey();
			it.remove();
			int chunkX = ChunkPos.getX(key);
			int chunkZ = ChunkPos.getZ(key);
			boolean loadFailed = failed.remove(key);
			// FULL by now (a player came by, or generated it): as the server has it.
			ChunkAccess chunk = chunks.getChunkNow(chunkX, chunkZ);
			State state;
			if (chunk != null) {
				state = State.GENERATED;
			} else {
				chunk = loaded(load, chunkX, chunkZ);
				if (chunk == null || loadFailed) {
					// The server logged why when it failed (MinecraftServer#reportChunkLoadFailure).
					state = State.UNREADABLE;
					chunk = null;
				} else if (chunk.getPersistedStatus() == ChunkStatus.FULL) {
					state = State.GENERATED;
				} else {
					state = State.UNGENERATED;
					chunk = null;
				}
			}
			try {
				sink.read(chunkX, chunkZ, state, chunk);
			} finally {
				release(level, key);
			}
		}
	}

	/** The chunk the load got, or null (logged) when it got none. */
	private static ChunkAccess loaded(CompletableFuture<ChunkResult<ChunkAccess>> load, int chunkX, int chunkZ) {
		try {
			ChunkResult<ChunkAccess> result = load.join();
			ChunkAccess chunk = result.orElse(null);
			if (chunk == null) {
				PeriScan.LOGGER.warn("PeriScan: could not load chunk [{}, {}] for a scan: {}", chunkX, chunkZ, result.getError());
			}
			return chunk;
		} catch (CompletionException | CancellationException e) {
			PeriScan.LOGGER.warn("PeriScan: could not load chunk [{}, {}] for a scan", chunkX, chunkZ, e);
			return null;
		}
	}

	/**
	 * The server could not load the chunk from the save, and logged why: a
	 * read of it finds no blocks, as the server goes on with an empty chunk.
	 */
	void onLoadFailure(ChunkPos pos) {
		long key = ChunkPosCompat.chunkKey(pos);
		if (reads.containsKey(key)) {
			failed.add(key);
		}
	}

	/**
	 * Ends the reads left, taking their tickets off; their chunks are not handed
	 * out. With no level (the dimension is gone), only forgets them.
	 */
	void close(ServerLevel level) {
		if (level != null) {
			LongIterator it = reads.keySet().iterator();
			while (it.hasNext()) {
				release(level, it.nextLong());
			}
		}
		reads.clear();
		unscheduled.clear();
		failed.clear();
	}

	/** Lets go of the chunk's ticket, which goes off once no reader holds it. */
	private static void release(ServerLevel level, long key) {
		Long2IntOpenHashMap holders = HOLDERS.get(level.dimension());
		if (holders == null || !holders.containsKey(key)) {
			return;
		}
		if (holders.addTo(key, -1) <= 1) {
			holders.remove(key);
			level.getChunkSource().removeTicketWithRadius(TICKET, new ChunkPos(ChunkPos.getX(key), ChunkPos.getZ(key)),
					ticketRadius());
		}
	}

	/**
	 * The ticket's level as the radius addTicketWithRadius takes, which counts
	 * down from FULL's level: negative, as the level is above it.
	 */
	private static int ticketRadius() {
		return ChunkLevel.byStatus(FullChunkStatus.FULL) - ChunkLevel.byStatus(ChunkStatus.EMPTY);
	}
}
