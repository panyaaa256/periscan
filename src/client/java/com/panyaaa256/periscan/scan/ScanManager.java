package com.panyaaa256.periscan.scan;

import com.panyaaa256.periscan.config.PeriScanConfig;
import com.panyaaa256.periscan.network.BlockUpdatesPayload;
import com.panyaaa256.periscan.network.ChunkResultsPayload;
import com.panyaaa256.periscan.network.FallingRunsPayload;
import com.panyaaa256.periscan.network.ObsidianRiskErrorPayload;
import com.panyaaa256.periscan.network.ObsidianRiskPayload;
import com.panyaaa256.periscan.network.ObsidianRiskProgressPayload;
import com.panyaaa256.periscan.network.ScanChangedPayload;
import com.panyaaa256.periscan.network.ScanFinishedPayload;
import com.panyaaa256.periscan.network.ScanRefusedPayload;
import com.panyaaa256.periscan.zone.ScanSettings;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * This client's scan, at most one: starts and ends it, picks who scans (see
 * {@link ClientScan}) and passes the game's events and the server's payloads
 * on to it. The commands, keys, settings screen and renderer only use this and
 * the {@link ScanResults}, and do not know who scans.
 */
public final class ScanManager {
	public static final ScanManager INSTANCE = new ScanManager();

	// Ticks between the messages telling how many chunks are left to scan.
	private static final int PENDING_MESSAGE_INTERVAL_TICKS = 20;

	private final ScanResults results = new ScanResults();
	// Null while no scan is active.
	private ClientScan scan;
	private int tickCounter;

	/** The scanner compiled from the settings, and messages about config entries the player should fix. */
	private record Compiled(ZoneScanner scanner, List<Component> problems) {

		static Compiled of(ScanRegion region, ScanSettings settings) {
			List<String> invalidEntries = new ArrayList<>();
			ZoneScanner scanner = new ZoneScanner(region.dimension(), region.cornerA(), region.cornerB(), settings,
					invalidEntries);
			List<Component> problems = new ArrayList<>();
			for (String entry : invalidEntries) {
				problems.add(Component.translatable("periscan.msg.invalid_entry", entry));
			}
			for (String entry : scanner.unknownTags()) {
				problems.add(Component.translatable("periscan.msg.unknown_tag", entry));
			}
			return new Compiled(scanner, problems);
		}
	}

	private ScanManager() {
	}

	public void init() {
		ClientChunkEvents.CHUNK_LOAD.register(this::onChunkLoad);
		ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
		// The server ends the scan itself when the player leaves.
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clear());
		receive(ChunkResultsPayload.TYPE, RemoteScan::onChunkResults);
		receive(ScanFinishedPayload.TYPE, RemoteScan::onScanFinished);
		receive(ScanChangedPayload.TYPE, RemoteScan::onScanChanged);
		receive(ScanRefusedPayload.TYPE, this::onScanRefused);
		receive(ObsidianRiskErrorPayload.TYPE, RemoteScan::onObsidianRiskError);
		receive(BlockUpdatesPayload.TYPE, RemoteScan::onBlockUpdates);
		receive(FallingRunsPayload.TYPE, RemoteScan::onFallingRuns);
		receive(ObsidianRiskPayload.TYPE, RemoteScan::onObsidianRisk);
		receive(ObsidianRiskProgressPayload.TYPE, RemoteScan::onObsidianRiskProgress);
	}

	/** Passes the server's payloads of the type to the active scan; those that come while the server does not scan are dropped. */
	private <P extends CustomPacketPayload> void receive(CustomPacketPayload.Type<P> type,
			BiConsumer<RemoteScan, P> handler) {
		ClientPlayNetworking.registerGlobalReceiver(type, (payload, context) -> {
			if (scan instanceof RemoteScan remote) {
				handler.accept(remote, payload);
			}
		});
	}

	public boolean isActive() {
		return scan != null;
	}

	/** Dimension the region belongs to; scanning, validation and rendering only happen there. Null while no scan is active. */
	public ResourceKey<Level> dimension() {
		return scan == null ? null : scan.region().dimension();
	}

	/**
	 * The scanner of the active scan, which holds the settings the scan
	 * started with; null while no scan is active.
	 */
	public ZoneScanner scanner() {
		return scan == null ? null : scan.scanner();
	}

	/** What the active scan has found; empty while no scan is active. */
	public ScanResults results() {
		return results;
	}

	/**
	 * Activates highlighting for the given perimeter (chunk coordinates, outermost
	 * rectangle) in the given dimension. Returns messages about config entries
	 * that could not be parsed or name tags this world does not have.
	 */
	public List<Component> activate(ResourceKey<Level> dimension, ChunkPos a, ChunkPos b) {
		if (!PeriScanConfig.anyZoneEnabled()) {
			// Nothing to scan; a later /peri scan reload starts from the saved profile.
			deactivate();
			return List.of();
		}
		return start(new ScanRegion(dimension, a, b), PeriScanConfig.get().scanSettings());
	}

	/** Starts a scan in place of the active one, if any. The server scans when it can, else this client does. */
	private List<Component> start(ScanRegion region, ScanSettings settings) {
		Compiled compiled = Compiled.of(region, settings);
		results.clear();
		results.addPendingChunks(compiled.scanner().layout());
		scan = RemoteScan.available()
				? new RemoteScan(region, compiled.scanner(), results, ClientPlayNetworking::send)
				: new LocalScan(region, compiled.scanner(), results);
		scan.start();
		return compiled.problems();
	}

	/**
	 * Re-derives zones/matchers from current config and rescans, keeping the
	 * region, when the settings the scan depends on changed. Colors and what
	 * is shown are read as the highlights are drawn, so changing only those
	 * keeps the scan and what it found, the server's obsidian prediction too.
	 * The scan goes on with the new settings when it can (see
	 * {@link ClientScan#canChangeTo}), else it starts anew.
	 */
	public List<Component> rescan() {
		if (!isActive()) {
			return List.of();
		}
		if (!PeriScanConfig.anyZoneEnabled()) {
			// All zones were just disabled: stop scanning (/peri scan reload starts it again).
			deactivate();
			ScanNotices.allZonesDisabled();
			return List.of();
		}
		ScanSettings settings = PeriScanConfig.get().scanSettings();
		if (settings.equals(scan.scanner().settings())) {
			return List.of();
		}
		if (scan.canChangeTo(settings)) {
			Compiled compiled = Compiled.of(scan.region(), settings);
			scan.change(compiled.scanner());
			return compiled.problems();
		}
		return start(scan.region(), settings);
	}

	/** Ends the active scan, if any. */
	public void deactivate() {
		if (scan != null) {
			scan.stop();
		}
		clear();
	}

	/** Forgets the scan without telling the server. */
	private void clear() {
		scan = null;
		results.clear();
	}

	/**
	 * The server did not start the scan (only PeriScan 2.3.0 servers refuse,
	 * see ScanRefusedPayload): the scan ends here, as with /peri scan clear,
	 * and /peri scan reload tries it again once the server's admin has fixed
	 * its config.
	 */
	private void onScanRefused(RemoteScan remote, ScanRefusedPayload refused) {
		if (remote.takes(refused.scanId())) {
			clear();
			ScanNotices.refused(refused.reason());
		}
	}

	private void onChunkLoad(ClientLevel level, LevelChunk chunk) {
		if (scansIn(level)) {
			scan.onChunkLoad(level, chunk);
		}
	}

	/**
	 * Called for every block state change on the client (server updates and the
	 * player's own predicted changes; see ClientLevelMixin).
	 */
	public void onBlockChanged(ClientLevel level, BlockPos pos) {
		if (scansIn(level)) {
			scan.onBlockChanged(pos);
		}
	}

	private void onTick(Minecraft client) {
		if (client.level == null || !scansIn(client.level)) {
			return;
		}
		scan.tick(client.level);
		tickCounter++;
		if (!results.pendingChunks().isEmpty() && tickCounter % PENDING_MESSAGE_INTERVAL_TICKS == 0) {
			ScanNotices.pendingChunks(scan.pendingMessageKey(), results.pendingChunks().size());
		}
	}

	private boolean scansIn(ClientLevel level) {
		return scan != null && level.dimension() == scan.region().dimension();
	}
}
