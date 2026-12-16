package com.panyaaa256.periscan.network;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;

/** Registers the payload types; both sides must, before handling or sending them. */
public final class PeriPayloads {
	// Upper bound of a scan request, which carries the client's block lists. The
	// payload is split into vanilla-sized packets, so long lists still fit.
	private static final int MAX_SCAN_START_SIZE = 1 << 20;
	// Upper bound of the chunk results of one payload: the server sends a few
	// thousand highlights in one, but one chunk can hold many more. A zone whose
	// list matches the common blocks can highlight most of a chunk: 16x16 columns
	// times the scan height (up to about 4000 layers) times a byte or so, for
	// more than one zone.
	private static final int MAX_CHUNK_RESULTS_SIZE = 16 << 20;
	// Every chunk of the largest region (512 x 512) listed once, a few bytes for
	// each run of them along Z: much less when they are side by side.
	private static final int MAX_SCAN_FINISHED_SIZE = 4 << 20;
	// Changed blocks of one tick, 9 bytes each.
	private static final int MAX_BLOCK_UPDATES_SIZE = 16 << 20;
	// Run highlights of the chunks changed in one tick, 3 bytes each at most.
	private static final int MAX_FALLING_RUNS_SIZE = 16 << 20;
	// Every profile of a server, a few hundred bytes each at most.
	private static final int MAX_PROFILE_SYNC_RESPONSE_SIZE = 4 << 20;
	// Lava at risk in the chunks of one area of the prediction, 3 bytes each at
	// most: a lava lake can fill whole chunks.
	private static final int MAX_OBSIDIAN_RISK_SIZE = 16 << 20;

	private PeriPayloads() {
	}

	public static void register() {
		PayloadTypeRegistry.clientboundConfiguration().register(ProtocolPayload.TYPE, ProtocolPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().registerLarge(ScanStartPayload.TYPE, ScanStartPayload.CODEC, MAX_SCAN_START_SIZE);
		PayloadTypeRegistry.serverboundPlay().register(ScanStopPayload.TYPE, ScanStopPayload.CODEC);
		// The same as a scan request.
		PayloadTypeRegistry.serverboundPlay().registerLarge(ScanChangePayload.TYPE, ScanChangePayload.CODEC, MAX_SCAN_START_SIZE);
		PayloadTypeRegistry.clientboundPlay().register(ScanChangedPayload.TYPE, ScanChangedPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().registerLarge(ChunkResultsPayload.TYPE, ChunkResultsPayload.CODEC, MAX_CHUNK_RESULTS_SIZE);
		// Lists chunks by the thousand when a large region is mostly ungenerated.
		PayloadTypeRegistry.clientboundPlay().registerLarge(ScanFinishedPayload.TYPE, ScanFinishedPayload.CODEC, MAX_SCAN_FINISHED_SIZE);
		// A world eater or a large explosion changes thousands of blocks in one tick.
		PayloadTypeRegistry.clientboundPlay().registerLarge(BlockUpdatesPayload.TYPE, BlockUpdatesPayload.CODEC, MAX_BLOCK_UPDATES_SIZE);
		// The first flush after a scan can cover every chunk of the trench strips.
		PayloadTypeRegistry.clientboundPlay().registerLarge(FallingRunsPayload.TYPE, FallingRunsPayload.CODEC, MAX_FALLING_RUNS_SIZE);
		PayloadTypeRegistry.serverboundPlay().register(ProfileSyncRequestPayload.TYPE, ProfileSyncRequestPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().registerLarge(ProfileSyncResponsePayload.TYPE,
				ProfileSyncResponsePayload.CODEC, MAX_PROFILE_SYNC_RESPONSE_SIZE);
		PayloadTypeRegistry.clientboundPlay().register(ScanRefusedPayload.TYPE, ScanRefusedPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ObsidianRiskErrorPayload.TYPE, ObsidianRiskErrorPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().registerLarge(ObsidianRiskPayload.TYPE, ObsidianRiskPayload.CODEC, MAX_OBSIDIAN_RISK_SIZE);
		PayloadTypeRegistry.clientboundPlay().register(ObsidianRiskProgressPayload.TYPE, ObsidianRiskProgressPayload.CODEC);
	}
}
