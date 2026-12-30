package com.panyaaa256.periscan.scan;

import com.panyaaa256.periscan.compat.ChunkPosCompat;
import com.panyaaa256.periscan.network.BlockUpdatesPayload;
import com.panyaaa256.periscan.network.ChunkResultsPayload;
import com.panyaaa256.periscan.network.FallingRunsPayload;
import com.panyaaa256.periscan.network.ObsidianRiskErrorPayload;
import com.panyaaa256.periscan.network.ObsidianRiskPayload;
import com.panyaaa256.periscan.network.ObsidianRiskProgressPayload;
import com.panyaaa256.periscan.network.ScanChangePayload;
import com.panyaaa256.periscan.network.ScanChangedPayload;
import com.panyaaa256.periscan.network.ScanFinishedPayload;
import com.panyaaa256.periscan.network.ScanStartPayload;
import com.panyaaa256.periscan.network.ScanStopPayload;
import com.panyaaa256.periscan.network.ServerPeriScan;
import com.panyaaa256.periscan.zone.ScanSettings;
import com.panyaaa256.periscan.zone.Zone;
import com.panyaaa256.periscan.zone.ZoneLayout;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.level.ChunkPos;

import java.util.function.Consumer;

/**
 * A scan the server does, as it has PeriScan: it scans the region itself,
 * whether this client has the chunks loaded or not, and sends the results.
 * This numbers the requests, and takes the results of the last one the server
 * answered. The chunks stay pending until their results arrive.
 */
final class RemoteScan extends ClientScan {
	private static final int ALL_ZONES = (1 << Zone.VALUES.length) - 1;

	// Number of the last scan request sent to the server, whichever scan sent
	// it. Above scanId while the server has yet to answer a change of settings
	// (see change): until it does, the results of the scan before it are taken.
	private static int requestedScanId;

	/** A request sent to the server: whether it asks for the obsidian prediction, and when it was sent (System.nanoTime()). */
	private record Request(boolean asksObsidianRisk, long sentNanos) {
	}

	private final Consumer<CustomPacketPayload> send;
	// Number of the server's scan whose results are taken; results of older ones are dropped.
	private int scanId;
	// The zones (Zone masks) the server's chunk results carry: every zone, or the
	// eater zone alone when the server went on with a change of settings.
	private int resultZones = ALL_ZONES;
	// The request the server answers (scanId).
	private Request answered;
	// The last request: a change of settings until the server answers it, else the answered one.
	private Request requested;
	// Whether the server said it scans without the prediction as its config is wrong (ObsidianRiskErrorPayload).
	private boolean obsidianRiskError;

	/** @param send sends a payload to the server */
	RemoteScan(ScanRegion region, ZoneScanner scanner, ScanResults results, Consumer<CustomPacketPayload> send) {
		super(region, scanner, results);
		this.send = send;
	}

	/**
	 * Whether the server can scan. A server of another version would not read
	 * the request (see ServerPeriScan).
	 */
	static boolean available() {
		return ServerPeriScan.canSend(ScanStartPayload.TYPE);
	}

	@Override
	void start() {
		ScanStartPayload request = request();
		scanId = request.scanId();
		answered = requested;
		send.accept(request);
	}

	/** The next request, of the scanner's settings. */
	private ScanStartPayload request() {
		ScanSettings settings = scanner().settings();
		requested = new Request(settings.obsidianRisk() && ObsidianRiskTracker.appliesTo(region.dimension()),
				System.nanoTime());
		return new ScanStartPayload(++requestedScanId, region.dimension(), region.cornerA(), region.cornerB(), settings);
	}

	/**
	 * Whether the settings differ from the scan's in the eater zone and the
	 * obsidian prediction alone, and the server takes changes: it can then go
	 * on with the scan, and only send those again.
	 */
	@Override
	boolean canChangeTo(ScanSettings settings) {
		return settings.scansTrenchesLike(scanner().settings()) && ServerPeriScan.canSend(ScanChangePayload.TYPE);
	}

	/**
	 * Asks the server to go on with the settings. The highlights stay as they
	 * are until the server answers (onScanChanged): when it took the change,
	 * the trench zones and the falling-block runs are kept, and the eater zone
	 * and the prediction come again; otherwise every chunk does, as after start.
	 */
	@Override
	void change(ZoneScanner scanner) {
		super.change(scanner);
		send.accept(new ScanChangePayload(request()));
	}

	/**
	 * The server's answer to a change of settings. The results of the scan
	 * before it were taken until now; the scan's own follow. An answer to a
	 * change made before the last one is taken as well, so the results
	 * numbered with it are: the server sends them before the next answer.
	 */
	void onScanChanged(ScanChangedPayload changed) {
		if (changed.scanId() <= scanId || changed.scanId() > requestedScanId) {
			return; // a change of a scan replaced since
		}
		scanId = changed.scanId();
		answered = requested;
		obsidianRiskError = false;
		if (changed.kept()) {
			resultZones = Zone.EATER.mask();
			results.obsidianRisk().clear();
			results.pendingChunks().clear();
			results.zone(Zone.EATER).clear();
			results.addPendingChunks(ZoneLayout.of(region.cornerA(), region.cornerB(),
					ZoneLayout.Settings.from(scanner().settings()).eaterOnly()));
		} else {
			resultZones = ALL_ZONES;
			results.clear();
			results.addPendingChunks(scanner().layout());
		}
	}

	@Override
	void stop() {
		if (ServerPeriScan.canSend(ScanStopPayload.TYPE)) {
			send.accept(ScanStopPayload.INSTANCE);
		}
	}

	/** The server scans every chunk on its own. */
	@Override
	String pendingMessageKey() {
		return "periscan.msg.remote_pending_chunks";
	}

	/** Whether a payload of the number belongs to this scan, not to one stopped or replaced since. */
	boolean takes(int scanId) {
		return scanId == this.scanId;
	}

	/** Chunks the server scanned: their highlights replace what the chunks had. */
	void onChunkResults(ChunkResultsPayload found) {
		if (!takes(found.scanId())) {
			return; // results of a scan stopped or replaced since
		}
		// The falling-block runs of the chunks come separately (onFallingRuns).
		// After a change of settings the server kept, the other zones are as they were.
		for (long key : found.emptyChunks()) {
			results.pendingChunks().remove(key);
			for (Zone zone : Zone.VALUES) {
				if ((resultZones & zone.mask()) != 0) {
					results.zone(zone).removeChunk(ChunkPos.getX(key), ChunkPos.getZ(key));
				}
			}
		}
		for (ChunkResultsPayload.ChunkHighlights chunk : found.chunks()) {
			results.pendingChunks().remove(ChunkPosCompat.chunkKey(chunk.chunkX(), chunk.chunkZ()));
			for (Zone zone : Zone.VALUES) {
				if ((resultZones & zone.mask()) != 0) {
					replaceChunk(results.zone(zone), chunk.chunkX(), chunk.chunkZ(), chunk.positions()[zone.ordinal()]);
				}
			}
		}
	}

	/** Falling-block runs the server worked out, for the chunks whose runs changed. */
	void onFallingRuns(FallingRunsPayload runs) {
		if (!takes(runs.scanId())) {
			return;
		}
		for (FallingRunsPayload.ChunkRuns chunk : runs.chunks()) {
			results.fallingRuns().replaceChunk(true, chunk.chunkX(), chunk.chunkZ(), chunk.alongX());
			results.fallingRuns().replaceChunk(false, chunk.chunkX(), chunk.chunkZ(), chunk.alongZ());
		}
	}

	/** The obsidian prediction of the server, for the chunks whose prediction changed. */
	void onObsidianRisk(ObsidianRiskPayload risk) {
		if (!takes(risk.scanId())) {
			return;
		}
		for (ObsidianRiskPayload.ChunkLava chunk : risk.chunks()) {
			replaceChunk(results.obsidianRisk(), chunk.chunkX(), chunk.chunkZ(), chunk.positions());
		}
	}

	/**
	 * The server is working out an area of the obsidian prediction. It comes
	 * about once a second, and the message fades out a few seconds after the last.
	 */
	void onObsidianRiskProgress(ObsidianRiskProgressPayload progress) {
		if (takes(progress.scanId())) {
			ScanNotices.obsidianRiskProgress(progress.passY());
		}
	}

	private static void replaceChunk(ChunkIndexedPositions set, int chunkX, int chunkZ, long[] positions) {
		set.removeChunk(chunkX, chunkZ);
		for (long pos : positions) {
			set.add(pos);
		}
	}

	/** Blocks of scanned chunks that changed on the server, with their zones now. */
	void onBlockUpdates(BlockUpdatesPayload updates) {
		if (!takes(updates.scanId())) {
			return;
		}
		long[] positions = updates.positions();
		byte[] zoneMasks = updates.zoneMasks();
		for (int i = 0; i < positions.length; i++) {
			for (Zone zone : Zone.VALUES) {
				ChunkIndexedPositions set = results.zone(zone);
				if ((zoneMasks[i] & zone.mask()) != 0) {
					set.add(positions[i]);
				} else {
					set.remove(positions[i]);
				}
			}
		}
	}

	/**
	 * The server has scanned every chunk it could. The chunks it could not
	 * scan are no longer pending, so they show no box; the chat says how many
	 * there are.
	 */
	void onScanFinished(ScanFinishedPayload finished) {
		if (!takes(finished.scanId())) {
			return;
		}
		for (long key : finished.ungenerated()) {
			results.pendingChunks().remove(key);
		}
		for (long key : finished.unreadable()) {
			results.pendingChunks().remove(key);
		}
		ScanNotices.finished((System.nanoTime() - answered.sentNanos()) / 1e9,
				finished.ungenerated().length, finished.unreadable().length);
		// When the server's config is wrong, the player was told so when the scan started.
		if (answered.asksObsidianRisk() && !finished.obsidianRisk() && !obsidianRiskError) {
			ScanNotices.obsidianRiskOff();
		}
	}

	/**
	 * The server scans without the obsidian prediction, as its config is
	 * wrong. The rest of the scan goes on; /peri scan reload asks for the
	 * prediction again once the server's admin has fixed the config.
	 */
	void onObsidianRiskError(ObsidianRiskErrorPayload error) {
		if (takes(error.scanId())) {
			obsidianRiskError = true;
			ScanNotices.obsidianRiskConfigWarning(error.reason());
		}
	}
}
