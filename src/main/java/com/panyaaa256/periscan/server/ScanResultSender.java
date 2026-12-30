package com.panyaaa256.periscan.server;

import com.panyaaa256.periscan.compat.ChunkPosCompat;
import com.panyaaa256.periscan.network.BlockUpdatesPayload;
import com.panyaaa256.periscan.network.ChunkResultsPayload;
import com.panyaaa256.periscan.network.FallingRunsPayload;
import com.panyaaa256.periscan.network.ObsidianRiskPayload;
import com.panyaaa256.periscan.network.ObsidianRiskProgressPayload;
import com.panyaaa256.periscan.network.ScanFinishedPayload;
import com.panyaaa256.periscan.scan.ChunkIndexedPositions;
import com.panyaaa256.periscan.scan.FallingRunTracker;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongCollection;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.function.LongFunction;

/**
 * Sends what a player's scan finds: numbers the payloads with the scan request
 * they answer, puts results that belong together into one payload and splits
 * what is too large for one, and says when a tick has sent enough. What is
 * found, and when, is up to {@link ServerScanSession}.
 */
final class ScanResultSender {
	// Chunks per FallingRunsPayload, so the first flush of a large region is split.
	private static final int RUN_CHUNKS_PER_PAYLOAD = 256;
	// Lava positions per ObsidianRiskPayload (3 bytes each at most), well below its size limit.
	private static final int RISK_POSITIONS_PER_PAYLOAD = 1 << 20;
	// Chunk results sent to one player per tick, and the highlights in them (a
	// byte or so each): a shared scan's chunks are already in memory, so a large
	// region would otherwise be sent all at once. A chunk without highlights
	// takes a few bits of its ChunkResultsPayload, so the count lets most of a
	// region through in seconds; the highlights bound what a tick sends. They
	// are checked before each chunk taken from the queue, so a tick goes over
	// them by its last chunk; the chunks read in the background (see
	// ChunkReader) are taken in as they arrive, whatever the tick holds.
	private static final int CHUNKS_PER_TICK = 4096;
	private static final int HIGHLIGHTS_PER_TICK = 16384;
	// The results gathered in a tick are sent at its end (see flushChunks), or
	// before, once they hold this many highlights. Being above
	// HIGHLIGHTS_PER_TICK, it only splits a tick that went far over that: by a
	// chunk with many highlights (a zone of common blocks can fill a chunk), or
	// by the chunks read in the background. Each payload so stays well below
	// its size limit.
	private static final int HIGHLIGHTS_PER_PAYLOAD = 1 << 16;

	// The scan request the results answer, as numbered by the client.
	private int scanId;
	// The chunk results and the highlights in them of this tick (see CHUNKS_PER_TICK).
	private int chunksThisTick;
	private int highlightsThisTick;
	// Chunk results not sent yet, to go together in one ChunkResultsPayload (see
	// flushChunks): the chunks without highlights (ChunkPos longs), those with
	// some, and how many they hold.
	private final LongArrayList emptyResults = new LongArrayList();
	private final List<ChunkResultsPayload.ChunkHighlights> results = new ArrayList<>();
	private int pendingHighlights;

	ScanResultSender(int scanId) {
		this.scanId = scanId;
	}

	/** The results sent from now on answer the scan request of this number. */
	void answer(int scanId) {
		this.scanId = scanId;
	}

	/** Starts counting the chunk results of a tick (see tickFull). */
	void startTick() {
		chunksThisTick = 0;
		highlightsThisTick = 0;
	}

	/** Whether the tick has as many chunk results as it should send. */
	boolean tickFull() {
		return chunksThisTick >= CHUNKS_PER_TICK || highlightsThisTick >= HIGHLIGHTS_PER_TICK;
	}

	/** The number of chunk results of the tick. */
	int chunksThisTick() {
		return chunksThisTick;
	}

	/**
	 * Adds the chunk's highlights, given by zone (null for none), to the
	 * results of the tick. They are sent with the others (see flushChunks).
	 */
	void addChunk(ServerPlayer target, int chunkX, int chunkZ, long[][] positions) {
		int highlights = 0;
		for (int i = 0; i < positions.length; i++) {
			if (positions[i] == null) {
				positions[i] = new long[0];
			}
			highlights += positions[i].length;
		}
		if (highlights == 0) {
			emptyResults.add(ChunkPosCompat.chunkKey(chunkX, chunkZ));
		} else {
			results.add(new ChunkResultsPayload.ChunkHighlights(chunkX, chunkZ, positions));
			highlightsThisTick += highlights;
			pendingHighlights += highlights;
		}
		chunksThisTick++;
		if (pendingHighlights >= HIGHLIGHTS_PER_PAYLOAD) {
			flushChunks(target);
		}
	}

	/** Sends the chunk results gathered, if any, in one payload. */
	void flushChunks(ServerPlayer target) {
		if (emptyResults.isEmpty() && results.isEmpty()) {
			return;
		}
		ServerPlayNetworking.send(target, new ChunkResultsPayload(scanId, emptyResults.toLongArray(), List.copyOf(results)));
		emptyResults.clear();
		results.clear();
		pendingHighlights = 0;
	}

	/** Tells the player that every chunk had its turn, after the results of the last (see flushChunks). */
	void sendFinished(ServerPlayer target, LongCollection ungenerated, LongCollection unreadable, boolean predicts) {
		ServerPlayNetworking.send(target, new ScanFinishedPayload(scanId,
				ungenerated.toLongArray(), unreadable.toLongArray(), predicts));
	}

	/** Sends the changed blocks (BlockPos longs) with their zones now (Zone masks), if any. */
	void sendBlockUpdates(ServerPlayer target, long[] positions, byte[] zoneMasks) {
		if (positions.length > 0) {
			ServerPlayNetworking.send(target, new BlockUpdatesPayload(scanId, positions, zoneMasks));
		}
	}

	/** Tells the player the pass the prediction is on, if their game knows the payload. */
	void sendObsidianRiskProgress(ServerPlayer target, OptionalInt passY) {
		if (ServerPlayNetworking.canSend(target, ObsidianRiskProgressPayload.TYPE)) {
			ServerPlayNetworking.send(target, new ObsidianRiskProgressPayload(scanId, passY));
		}
	}

	/** Sends the lava at risk of every chunk whose prediction changed since the last call. */
	void sendObsidianRisk(ServerPlayer target, ChunkIndexedPositions highlights) {
		LongArrayList changed = new LongArrayList();
		highlights.drainDirty(changed::add);
		sendObsidianRisk(target, changed, key -> positionsIn(highlights, key));
	}

	/** Sends the lava at risk of the chunks (ChunkIndexedPositions keys), split so no payload is too large. */
	void sendObsidianRisk(ServerPlayer target, LongArrayList chunkKeys, LongFunction<long[]> lavaIn) {
		List<ObsidianRiskPayload.ChunkLava> chunks = new ArrayList<>();
		int positionCount = 0;
		for (int i = 0; i < chunkKeys.size(); i++) {
			long key = chunkKeys.getLong(i);
			long[] positions = lavaIn.apply(key);
			if (!chunks.isEmpty() && positionCount + positions.length > RISK_POSITIONS_PER_PAYLOAD) {
				ServerPlayNetworking.send(target, new ObsidianRiskPayload(scanId, List.copyOf(chunks)));
				chunks.clear();
				positionCount = 0;
			}
			chunks.add(new ObsidianRiskPayload.ChunkLava(ChunkIndexedPositions.chunkX(key),
					ChunkIndexedPositions.chunkZ(key), positions));
			positionCount += positions.length;
		}
		if (!chunks.isEmpty()) {
			ServerPlayNetworking.send(target, new ObsidianRiskPayload(scanId, chunks));
		}
	}

	/** Sends the run highlights of every chunk whose runs changed since the last call. */
	void sendFallingRuns(ServerPlayer target, FallingRunTracker fallingRuns) {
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
}
