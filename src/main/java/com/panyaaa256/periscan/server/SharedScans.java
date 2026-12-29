package com.panyaaa256.periscan.server;

import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.persist.PeriProfile;
import com.panyaaa256.periscan.scan.ObsidianRiskTracker;
import com.panyaaa256.periscan.server.config.ObsidianPredictionConfig;
import com.panyaaa256.periscan.server.config.ServerConfig;
import com.panyaaa256.periscan.server.config.SharedScanConfig;
import com.panyaaa256.periscan.server.profile.ServerProfile;
import com.panyaaa256.periscan.server.profile.ServerProfileStore;
import com.panyaaa256.periscan.zone.ScanSettings;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The shared scans the server keeps: one for each profile the server config
 * lists (see {@link SharedScanConfig}) that the server has. They are started
 * when the server starts, and made again whenever the config or the profile
 * changes. A scan made again does not take over the sessions of the old one:
 * those keep it until their players scan again, as a player's scan keeps the
 * settings it started with. Only touched on the server thread.
 */
final class SharedScans {
	// The scans of the listed profiles, by profile name.
	private static final Map<String, SharedScan> CURRENT = new LinkedHashMap<>();
	// Scans made again or no longer listed, kept while sessions take their results from them.
	private static final List<SharedScan> RETIRED = new ArrayList<>();
	// Listed names whose profile could not be scanned, reported once until it can be.
	private static final Set<String> REPORTED = new HashSet<>();

	private SharedScans() {
	}

	/** Keeps the listed profiles from expiring. Call once, when the mod starts. */
	static void init() {
		ServerProfileStore.keep(name -> ServerConfig.sharedScan().profiles().contains(name));
	}

	/**
	 * Brings the scans in line with the server config and the server's
	 * profiles: starts the scans of the profiles listed since, and makes again
	 * those whose profile, blocks or obsidian prediction changed.
	 */
	static void reconcile(MinecraftServer server) {
		reconcile(server, false);
	}

	/**
	 * Makes every scan again after the data packs were reloaded: tags may now
	 * match another set of blocks. The scans already running are told apart
	 * from the new ones like an edited config's (see retire).
	 */
	static void recompile(MinecraftServer server) {
		if (!CURRENT.isEmpty()) {
			reconcile(server, true);
		}
	}

	private static void reconcile(MinecraftServer server, boolean recompile) {
		SharedScanConfig config = ServerConfig.sharedScan();
		ObsidianPredictionConfig prediction = ServerConfig.obsidianPrediction();
		ScanSettings settings = config.scanSettings();
		for (Iterator<Map.Entry<String, SharedScan>> it = CURRENT.entrySet().iterator(); it.hasNext(); ) {
			Map.Entry<String, SharedScan> entry = it.next();
			if (!config.profiles().contains(entry.getKey())) {
				it.remove();
				retire(server, entry.getValue());
			}
		}
		REPORTED.retainAll(config.profiles());
		for (String name : config.profiles()) {
			ServerProfile profile = ServerProfileStore.get(name);
			ServerLevel level = profile == null || !ServerProfileStore.isValid(server, profile.area())
					? null : ServerProfileStore.levelOf(server, profile.area());
			if (level == null) {
				SharedScan old = CURRENT.remove(name);
				if (old != null) {
					retire(server, old);
				}
				if (REPORTED.add(name)) {
					PeriScan.LOGGER.warn("PeriScan: {}.profiles lists {}, which is not a server profile that can be scanned; "
							+ "it is scanned once a profile of that name is added", SharedScanConfig.KEY, name);
				}
				continue;
			}
			REPORTED.remove(name);
			ObsidianPredictionConfig.On eater = ObsidianRiskTracker.appliesTo(level.dimension())
					&& prediction instanceof ObsidianPredictionConfig.On on ? on : null;
			SharedScan scan = CURRENT.get(name);
			if (scan != null && !recompile && scan.sameAs(level, profile.area(), settings, eater)) {
				continue;
			}
			if (scan != null) {
				retire(server, scan);
			}
			CURRENT.put(name, start(name, profile.area(), level, settings, eater));
		}
	}

	private static SharedScan start(String name, PeriProfile area, ServerLevel level, ScanSettings settings,
			ObsidianPredictionConfig.On eater) {
		List<String> invalid = new ArrayList<>();
		SharedScan scan = new SharedScan(name, area, level, settings, eater, invalid);
		PeriScan.LOGGER.info("PeriScan: scanning server profile {} for everyone: {} chunks{}", name,
				scan.chunkCount(), eater != null ? ", with the obsidian prediction" : "");
		return scan;
	}

	/** Ends the scan, or keeps it for the sessions that take their results from it, telling their players. */
	private static void retire(MinecraftServer server, SharedScan scan) {
		if (!scan.watched()) {
			scan.close(server);
			return;
		}
		RETIRED.add(scan);
		scan.retire(server);
	}

	/** Ends the retired scans no session takes results from any more. */
	static void dropUnwatched(MinecraftServer server) {
		RETIRED.removeIf(scan -> {
			if (scan.watched()) {
				return false;
			}
			scan.close(server);
			return true;
		});
	}

	/** The scan of a listed profile of exactly this area, or null. */
	static SharedScan find(ScanArea area) {
		for (SharedScan scan : CURRENT.values()) {
			if (scan.area().equals(area)) {
				return scan;
			}
		}
		return null;
	}

	/** Every scan the server keeps: those of the listed profiles, and the retired ones still used. */
	static List<SharedScan> all() {
		List<SharedScan> all = new ArrayList<>(CURRENT.values());
		all.addAll(RETIRED);
		return all;
	}

	/**
	 * Whether a scan of a listed profile has not been done once yet (see
	 * SharedScan#caughtUp). The retired ones are not counted: a player looks
	 * at each, so the server is not empty.
	 */
	static boolean catchingUp() {
		for (SharedScan scan : CURRENT.values()) {
			if (!scan.caughtUp()) {
				return true;
			}
		}
		return false;
	}

	static boolean isEmpty() {
		return CURRENT.isEmpty() && RETIRED.isEmpty();
	}

	static void onBlockChanged(ResourceKey<Level> level, BlockPos pos) {
		for (SharedScan scan : CURRENT.values()) {
			scan.onBlockChanged(level, pos);
		}
		for (SharedScan scan : RETIRED) {
			scan.onBlockChanged(level, pos);
		}
	}

	static void onChunkLoadFailure(ResourceKey<Level> level, ChunkPos pos) {
		for (SharedScan scan : all()) {
			scan.onChunkLoadFailure(level, pos);
		}
	}

	/** Forgets the scans of the server that stopped: their chunks' tickets went with it. */
	static void clear() {
		CURRENT.clear();
		RETIRED.clear();
		REPORTED.clear();
	}
}
