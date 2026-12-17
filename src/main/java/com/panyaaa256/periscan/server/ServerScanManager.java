package com.panyaaa256.periscan.server;

import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.compat.ChunkPosCompat;
import com.panyaaa256.periscan.network.ObsidianRiskErrorPayload;
import com.panyaaa256.periscan.network.ScanChangePayload;
import com.panyaaa256.periscan.network.ScanChangedPayload;
import com.panyaaa256.periscan.network.ScanStartPayload;
import com.panyaaa256.periscan.network.ScanStopPayload;
import com.panyaaa256.periscan.server.profile.ServerProfileStore;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The scans players asked the server for, at most one per player, and the
 * shared scans the server config asks for (see {@link SharedScans}). A
 * player's scan ends when its player stops it, starts another one or leaves;
 * a player coming back starts it again with /peri scan reload. A player's scan
 * of exactly the area of a shared scan takes its eater zone and obsidian
 * prediction from it, and goes on when the player changes only what it takes
 * from there (see change).
 */
public final class ServerScanManager {
	// Share of the time left until the next tick that scanning may use, shared
	// by all sessions. The rest stays for what the server does while it waits
	// (packets, chunk loading for the players).
	private static final double SCAN_BUDGET_SHARE = 0.6;
	// Time scanning may use when there is none left (an overloaded server, or
	// /tick sprint), so a scan still gets through.
	private static final long MIN_SCAN_BUDGET_NANOS = 1_000_000;
	// Ticks summed up in each timing line of the debug log.
	private static final int TIMING_LOG_TICKS = 20;
	// Ticks between checks of the server config and profiles for the shared scans to keep.
	private static final int SHARED_SCAN_CHECK_TICKS = 20;

	// Only touched on the server thread: payload handlers, ticks and connection events run there.
	private static final Map<UUID, ServerScanSession> SESSIONS = new LinkedHashMap<>();

	// Scan timing since the last debug log line (see logTiming).
	private static int timingTicks;
	private static long timingBudgetNanos;
	private static long timingUsedNanos;
	private static int timingChunks;

	private ServerScanManager() {
	}

	public static void init() {
		ChunkReader.register();
		ServerPlayNetworking.registerGlobalReceiver(ScanStartPayload.TYPE,
				(payload, context) -> start(context.server(), context.player(), payload));
		ServerPlayNetworking.registerGlobalReceiver(ScanChangePayload.TYPE,
				(payload, context) -> change(context.server(), context.player(), payload.scan()));
		ServerPlayNetworking.registerGlobalReceiver(ScanStopPayload.TYPE,
				(payload, context) -> stop(context.server(), context.player()));
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> stop(server, handler.getPlayer()));
		ServerTickEvents.END_SERVER_TICK.register(ServerScanManager::onTick);
		SharedScans.init();
		// After SERVER_STARTING, so the config and the profiles are loaded.
		ServerLifecycleEvents.SERVER_STARTED.register(SharedScans::reconcile);
		// Tags can match other blocks after a data pack reload, so the shared scans are made again.
		ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, manager, success) -> {
			if (success) {
				SharedScans.recompile(server);
			}
		});
		// Singleplayer starts a new integrated server for every world it opens.
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			SESSIONS.clear();
			SharedScans.clear();
			ChunkReader.serverStopped();
			ObsidianRiskWork.stopAll();
			resetTiming();
		});
	}

	private static void start(MinecraftServer server, ServerPlayer player, ScanStartPayload request) {
		ObsidianPredictionConfig risk = ServerConfig.obsidianPrediction();
		warnOfInvalidPrediction(player, request, risk);
		// Ended first, so the player is not told to scan again of the shared scan
		// the old session looked at when the check below makes it again.
		ServerScanSession replaced = SESSIONS.remove(player.getUUID());
		if (replaced != null) {
			replaced.close(server);
		}
		// A config edited since takes effect before the scan picks its shared scan.
		SharedScans.reconcile(server);
		Area area = Area.of(request);
		SharedScan shared = area.sharedScan();
		ServerScanSession session = new ServerScanSession(player.getUUID(), request, risk, shared);
		SESSIONS.put(player.getUUID(), session);
		if (shared != null) {
			shared.attach(session);
			if (request.settings().eater().enabled()) {
				tellShared(player, shared);
			}
		}
		area.touch();
		PeriScan.LOGGER.debug("PeriScan: {} started a scan of chunks {} to {} in {}{}", player.getName().getString(),
				request.cornerA(), request.cornerB(), request.dimension(),
				shared != null ? ", shared with server profile " + shared.name() : "");
	}

	/**
	 * The player changed settings of their scan other than the trenches and
	 * the scanned height (see ScanChangePayload). When the session takes the eater
	 * zone and the prediction from the shared scan and has sent every chunk,
	 * it goes on with the new settings and only cuts those again; otherwise the
	 * scan starts anew. The player is told which before anything of the scan.
	 *
	 * <p>The shared scans are not brought in line with the server config
	 * first, as start does: that would tell the player to scan again of the
	 * shared scan the session takes its results from when the config changed
	 * it, just before the scan starts anew. The check every
	 * SHARED_SCAN_CHECK_TICKS tells them so instead.
	 */
	private static void change(MinecraftServer server, ServerPlayer player, ScanStartPayload request) {
		ServerScanSession session = SESSIONS.get(player.getUUID());
		Area area = Area.of(request);
		SharedScan shared = area.sharedScan();
		boolean kept = session != null && session.canChangeTo(request, shared);
		ServerPlayNetworking.send(player, new ScanChangedPayload(request.scanId(), kept));
		if (!kept) {
			start(server, player, request);
			return;
		}
		warnOfInvalidPrediction(player, request, ServerConfig.obsidianPrediction());
		boolean eaterWasShown = session.eaterShown();
		session.change(request);
		if (request.settings().eater().enabled() && !eaterWasShown) {
			tellShared(player, shared);
		}
		area.touch();
		PeriScan.LOGGER.debug("PeriScan: {} changed the settings of their scan of server profile {}; only the eater zone is sent again",
				player.getName().getString(), shared.name());
	}

	/**
	 * Tells the player when the scan asks for the obsidian prediction and the
	 * server config has it set wrong: the prediction would be for some other
	 * eater's TNT, so the scan goes on without it. A client that does not know
	 * the payload tells the player that the server does not work the
	 * prediction out (see ScanFinishedPayload).
	 */
	private static void warnOfInvalidPrediction(ServerPlayer player, ScanStartPayload request, ObsidianPredictionConfig risk) {
		if (ServerScanSession.asksForObsidianPrediction(request) && risk instanceof ObsidianPredictionConfig.Invalid invalid) {
			if (ServerPlayNetworking.canSend(player, ObsidianRiskErrorPayload.TYPE)) {
				ServerPlayNetworking.send(player, new ObsidianRiskErrorPayload(request.scanId(), invalid.reason()));
			}
			PeriScan.LOGGER.debug("PeriScan: {}'s scan asks for the obsidian prediction, which is set wrong, so it goes on without it: {}",
					player.getName().getString(), invalid.error());
		}
	}

	/** Tells the player that the eater zone of their scan comes from the shared scan, and of its config's problems. */
	private static void tellShared(ServerPlayer player, SharedScan shared) {
		player.sendSystemMessage(SharedScans.sharedMessage(shared.name()));
		for (Component warning : shared.warnings()) {
			player.sendSystemMessage(warning);
		}
	}

	/** The chunks of a scan request's area (chunk coordinates, inclusive) in its dimension. */
	private record Area(ResourceKey<Level> dimension, int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ) {

		static Area of(ScanStartPayload request) {
			return new Area(request.dimension(),
					Math.min(ChunkPosCompat.chunkX(request.cornerA()), ChunkPosCompat.chunkX(request.cornerB())),
					Math.min(ChunkPosCompat.chunkZ(request.cornerA()), ChunkPosCompat.chunkZ(request.cornerB())),
					Math.max(ChunkPosCompat.chunkX(request.cornerA()), ChunkPosCompat.chunkX(request.cornerB())),
					Math.max(ChunkPosCompat.chunkZ(request.cornerA()), ChunkPosCompat.chunkZ(request.cornerB())));
		}

		/** The shared scan of exactly this area, or null. */
		SharedScan sharedScan() {
			return SharedScans.find(dimension, minChunkX, minChunkZ, maxChunkX, maxChunkZ);
		}

		/** Keeps the server profiles of this area, as they are scanned (see ServerProfile#expired). */
		void touch() {
			ServerProfileStore.touchArea(dimension.identifier().toString(), minChunkX, minChunkZ, maxChunkX, maxChunkZ);
		}
	}

	private static void stop(MinecraftServer server, ServerPlayer player) {
		ServerScanSession session = SESSIONS.remove(player.getUUID());
		if (session != null) {
			session.close(server);
			PeriScan.LOGGER.debug("PeriScan: {} stopped their scan", player.getName().getString());
		}
	}

	/**
	 * Whether the server should keep ticking while no player is on: a
	 * shared scan has not been done once yet. A server empty for
	 * pause-when-empty-seconds (60 by default) stops ticking, and with it the
	 * scans (see onTick), so the shared scans started when the server starts
	 * would otherwise wait for the first player. Called by MinecraftServerMixin.
	 */
	public static boolean keepsServerAwake() {
		return SharedScans.catchingUp();
	}

	/**
	 * Called when the server could not load a chunk from the save (see
	 * MinecraftServerMixin): it logs why and goes on with an empty chunk, so
	 * the sessions reading it count it as unreadable instead of ungenerated.
	 */
	public static void onChunkLoadFailure(MinecraftServer server, RegionStorageInfo storage, ChunkPos pos) {
		if (SESSIONS.isEmpty() && SharedScans.isEmpty() || !server.isSameThread() || !"chunk".equals(storage.type())) {
			return;
		}
		for (ServerScanSession session : SESSIONS.values()) {
			session.onChunkLoadFailure(storage.dimension(), pos);
		}
		SharedScans.onChunkLoadFailure(storage.dimension(), pos);
	}

	/**
	 * Called for every block change of the server's loaded chunks (see
	 * LevelChunkMixin). Changes made off the server thread (by other mods) are
	 * not seen, as the sessions are only touched there.
	 */
	public static void onBlockChanged(ServerLevel level, BlockPos pos) {
		if (SESSIONS.isEmpty() && SharedScans.isEmpty() || !level.getServer().isSameThread()) {
			return;
		}
		for (ServerScanSession session : SESSIONS.values()) {
			session.onBlockChanged(level.dimension(), pos);
		}
		SharedScans.onBlockChanged(level.dimension(), pos);
	}

	private static void onTick(MinecraftServer server) {
		if (server.getTickCount() % SHARED_SCAN_CHECK_TICKS == 0) {
			SharedScans.reconcile(server);
		}
		// Before the sessions: they read the shared scans' blocks as of this tick.
		List<SharedScan> shared = SharedScans.all();
		for (SharedScan scan : shared) {
			scan.applyBlockChanges(server);
		}
		// Before scanning: a chunk scanned below already shows this tick's changes.
		// The players' scans and the shared scans they wait for go first, and the
		// shared scans no one looks at get the time left.
		List<ScanWork> scanning = new ArrayList<>();
		List<ScanWork> background = new ArrayList<>();
		for (ServerScanSession session : SESSIONS.values()) {
			session.sendBlockUpdates(server);
			session.sendObsidianRiskProgress(server);
			if (!session.done()) {
				scanning.add(session);
			}
		}
		for (SharedScan scan : shared) {
			if (!scan.done()) {
				(scan.watched() ? scanning : background).add(scan);
			}
		}
		if (!scanning.isEmpty() || !background.isEmpty()) {
			// The server has already moved its next tick time on when this event runs
			// (after the tick time is measured), and it compares it with Util.getNanos(),
			// which is System.nanoTime() unless something replaces it.
			long start = System.nanoTime();
			long budget = Math.max(MIN_SCAN_BUDGET_NANOS,
					(long) ((server.getNextTickTime() - start) * SCAN_BUDGET_SHARE));
			long end = start + budget;
			int chunks = scanShares(server, scanning, end) + scanShares(server, background, end);
			logTiming(budget, System.nanoTime() - start, chunks);
		}
		for (SharedScan scan : shared) {
			scan.publishRisk();
		}
		for (ServerScanSession session : SESSIONS.values()) {
			session.sendSharedRisk(server);
		}
		SharedScans.dropUnwatched(server);
	}

	/**
	 * Gives each scan an even share of what is left of the time until end, so
	 * one large region does not keep the others waiting.
	 *
	 * @return the number of chunks scanned
	 */
	private static int scanShares(MinecraftServer server, List<ScanWork> scans, long end) {
		int left = scans.size();
		int chunks = 0;
		for (ScanWork scan : scans) {
			long now = System.nanoTime();
			if (now >= end) {
				break;
			}
			chunks += scan.scanSome(server, now + (end - now) / left--);
		}
		return chunks;
	}

	/** Sums up the scan timing of the ticks that scanned, and logs it every TIMING_LOG_TICKS of them. */
	private static void logTiming(long budget, long used, int chunks) {
		timingTicks++;
		timingBudgetNanos += budget;
		timingUsedNanos += used;
		timingChunks += chunks;
		if (timingTicks < TIMING_LOG_TICKS) {
			return;
		}
		if (PeriScan.LOGGER.isDebugEnabled()) {
			PeriScan.LOGGER.debug("PeriScan: last {} ticks: {} ms budget, {} ms used, {} chunks per tick on average",
					timingTicks,
					String.format(Locale.ROOT, "%.2f", timingBudgetNanos / 1e6 / timingTicks),
					String.format(Locale.ROOT, "%.2f", timingUsedNanos / 1e6 / timingTicks),
					String.format(Locale.ROOT, "%.1f", (double) timingChunks / timingTicks));
		}
		resetTiming();
	}

	private static void resetTiming() {
		timingTicks = 0;
		timingBudgetNanos = 0;
		timingUsedNanos = 0;
		timingChunks = 0;
	}
}
