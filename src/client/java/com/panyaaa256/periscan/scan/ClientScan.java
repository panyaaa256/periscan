package com.panyaaa256.periscan.scan;

import com.panyaaa256.periscan.zone.ScanSettings;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * The active scan: how the highlights of its region get into the
 * {@link ScanResults}. {@link LocalScan} finds them in the chunks this client
 * has loaded; {@link RemoteScan} has the server find them. {@link ScanManager}
 * picks one when a scan starts, and passes it what happens in the scan's
 * dimension. A scan's object is dropped when the scan ends.
 */
abstract class ClientScan {
	protected final ScanRegion region;
	protected final ScanResults results;
	// Replaced when the scan goes on with other settings (see change).
	private ZoneScanner scanner;

	ClientScan(ScanRegion region, ZoneScanner scanner, ScanResults results) {
		this.region = region;
		this.scanner = scanner;
		this.results = results;
	}

	final ScanRegion region() {
		return region;
	}

	/** The scanner, which holds the zones and the settings of the scan. */
	final ZoneScanner scanner() {
		return scanner;
	}

	/** Starts the scan; the results hold nothing but the region's chunks, all pending. */
	abstract void start();

	/** Whether the scan can go on with the settings, rather than start anew. */
	boolean canChangeTo(ScanSettings settings) {
		return false;
	}

	/** Goes on with the settings of the scanner, for which {@link #canChangeTo} holds. */
	void change(ZoneScanner scanner) {
		this.scanner = scanner;
	}

	/** Ends the scan at the player's wish. Not called when another scan replaces it or the player leaves. */
	void stop() {
	}

	/** A chunk of the scan's dimension was loaded. */
	void onChunkLoad(ClientLevel level, LevelChunk chunk) {
	}

	/** A block of the scan's dimension changed. */
	void onBlockChanged(BlockPos pos) {
	}

	/** Called at the end of each tick the player is in the scan's dimension. */
	void tick(ClientLevel level) {
	}

	/** The translation key of the message telling how many chunks are left to scan. */
	abstract String pendingMessageKey();
}
