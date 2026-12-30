package com.panyaaa256.periscan.server;

import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.network.ScanChangePayload;
import com.panyaaa256.periscan.network.ScanChangedPayload;
import com.panyaaa256.periscan.network.ScanStartPayload;
import com.panyaaa256.periscan.network.ScanStopPayload;
import com.panyaaa256.periscan.server.config.ObsidianPredictionConfig;
import com.panyaaa256.periscan.server.config.ServerConfig;
import com.panyaaa256.periscan.server.profile.ServerProfileStore;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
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
	// Ticks between checks of the server config and profiles for the shared scans to keep.
	private static final int SHARED_SCAN_CHECK_TICKS = 20;

	// Only touched on the server thread: payload handlers, ticks and connection events run there.
	private static final Map<UUID, ServerScanSession> SESSIONS = new LinkedHashMap<>();
	private static final ScanScheduler SCHEDULER = new ScanScheduler();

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
			SCHEDULER.resetTiming();
		});
	}

	private static void start(MinecraftServer server, ServerPlayer player, ScanStartPayload request) {
		ObsidianPredictionConfig risk = ServerConfig.obsidianPrediction();
		ScanMessages.warnOfInvalidPrediction(player, request, risk);
		// Ended first, so the player is not told to scan again of the shared scan
		// the old session looked at when the check below makes it again.
		ServerScanSession replaced = SESSIONS.remove(player.getUUID());
		if (replaced != null) {
			replaced.close(server);
		}
		// A config edited since takes effect before the scan picks its shared scan.
		SharedScans.reconcile(server);
		ScanArea area = ScanArea.of(request);
		SharedScan shared = SharedScans.find(area);
		ServerScanSession session = new ServerScanSession(player.getUUID(), request, risk, shared);
		SESSIONS.put(player.getUUID(), session);
		if (shared != null) {
			shared.attach(session);
			if (request.settings().eater().enabled()) {
				ScanMessages.tellShared(player, shared);
			}
		}
		touchProfiles(area);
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
		ScanArea area = ScanArea.of(request);
		SharedScan shared = SharedScans.find(area);
		boolean kept = session != null && session.canChangeTo(request, shared);
		ServerPlayNetworking.send(player, new ScanChangedPayload(request.scanId(), kept));
		if (!kept) {
			start(server, player, request);
			return;
		}
		ScanMessages.warnOfInvalidPrediction(player, request, ServerConfig.obsidianPrediction());
		boolean eaterWasShown = session.eaterShown();
		session.change(request);
		if (request.settings().eater().enabled() && !eaterWasShown) {
			ScanMessages.tellShared(player, shared);
		}
		touchProfiles(area);
		PeriScan.LOGGER.debug("PeriScan: {} changed the settings of their scan of server profile {}; only the eater zone is sent again",
				player.getName().getString(), shared.name());
	}

	/** Keeps the server profiles of the area, as they are scanned (see ServerProfile#expired). */
	private static void touchProfiles(ScanArea area) {
		ServerProfileStore.touchArea(area.dimension().identifier().toString(), area.minChunkX(), area.minChunkZ(),
				area.maxChunkX(), area.maxChunkZ());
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
		SCHEDULER.run(server, scanning, background);
		for (SharedScan scan : shared) {
			scan.publishRisk();
		}
		for (ServerScanSession session : SESSIONS.values()) {
			session.sendSharedRisk(server);
		}
		SharedScans.dropUnwatched(server);
	}
}
