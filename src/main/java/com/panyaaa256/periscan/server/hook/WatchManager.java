package com.panyaaa256.periscan.server.hook;

import com.panyaaa256.periscan.persist.PeriProfile;
import com.panyaaa256.periscan.server.ServerConfig;
import com.panyaaa256.periscan.server.profile.ServerProfile;
import com.panyaaa256.periscan.server.profile.ServerProfileStore;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Watches the profiles the server watches, whoever is online: TNT being
 * primed and obsidian forming inside them. Fires the scenes of the server
 * config, at the end of the tick rather than inside the game code that
 * reported the event.
 * <p>
 * TNT is only reported as stopped after some was seen since the server
 * started (or the profile started being watched): a machine that is not
 * running when the server starts is not a stopped one.
 */
public final class WatchManager {
	private static final class Watch {
		final PeriProfile area;
		// Server tick of the last TNT primed in the profile, or -1 for none yet.
		long lastTntTick = -1;
		boolean tntStopped;
		final ObsidianClusters obsidian = new ObsidianClusters();

		Watch(PeriProfile area) {
			this.area = area;
		}
	}

	private record Fired(String profile, Scene scene, Map<String, String> vars) {
	}

	private static final Map<String, Watch> WATCHES = new HashMap<>();
	private static final List<Fired> FIRED = new ArrayList<>();

	private WatchManager() {
	}

	public static void init() {
		ServerTickEvents.END_SERVER_TICK.register(WatchManager::tick);
		TaskRunner.init();
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			WATCHES.clear();
			FIRED.clear();
		});
	}

	/** Called for every entity added to a level; reacts to primed TNT. */
	public static void onTntPrimed(ServerLevel level, double x, double z) {
		if (!ServerConfig.hooks().enabled()) {
			return;
		}
		long tick = level.getServer().getTickCount();
		for (Watch watch : watchesAt(level, x, z)) {
			if (watch.tntStopped) {
				FIRED.add(new Fired(watch.area.name(), Scene.TNT_RESUMED,
						elapsed(tick - watch.lastTntTick)));
				watch.tntStopped = false;
			}
			watch.lastTntTick = tick;
		}
	}

	/** Called when a lava source turns to obsidian next to water. */
	public static void onObsidianFormed(ServerLevel level, BlockPos pos) {
		HookConfig config = ServerConfig.hooks();
		if (!config.enabled()) {
			return;
		}
		long tick = level.getServer().getTickCount();
		for (Watch watch : watchesAt(level, pos.getX() + 0.5, pos.getZ() + 0.5)) {
			watch.obsidian.add(pos, tick, config.obsidian());
		}
	}

	/** The watches of the watched profiles in the level that contain the column. */
	private static List<Watch> watchesAt(ServerLevel level, double x, double z) {
		List<Watch> found = new ArrayList<>(1);
		String dimension = null;
		for (ServerProfile profile : ServerProfileStore.profiles().values()) {
			if (!profile.watch()) {
				continue;
			}
			PeriProfile area = profile.area();
			if (x < area.minBlockX() || x >= area.maxBlockX() + 1 || z < area.minBlockZ() || z >= area.maxBlockZ() + 1) {
				continue;
			}
			if (dimension == null) {
				dimension = level.dimension().identifier().toString();
			}
			if (area.dimension().equals(dimension)) {
				found.add(watchOf(profile));
			}
		}
		return found;
	}

	/** The watch of the profile; a new one when the profile is new or its area changed. */
	private static Watch watchOf(ServerProfile profile) {
		Watch watch = WATCHES.get(profile.name());
		if (watch == null || !watch.area.equals(profile.area())) {
			watch = new Watch(profile.area());
			WATCHES.put(profile.name(), watch);
		}
		return watch;
	}

	private static void tick(MinecraftServer server) {
		HookConfig config = ServerConfig.hooks();
		long tick = server.getTickCount();
		for (Iterator<Map.Entry<String, Watch>> it = WATCHES.entrySet().iterator(); it.hasNext(); ) {
			Map.Entry<String, Watch> entry = it.next();
			ServerProfile profile = ServerProfileStore.get(entry.getKey());
			Watch watch = entry.getValue();
			// Forget profiles no longer watched (or replaced), so watching them again starts afresh.
			if (!config.enabled() || profile == null || !profile.watch() || !watch.area.equals(profile.area())) {
				it.remove();
				continue;
			}
			if (!watch.tntStopped && watch.lastTntTick >= 0 && tick - watch.lastTntTick >= config.tntStoppedTicks()) {
				watch.tntStopped = true;
				FIRED.add(new Fired(profile.name(), Scene.TNT_STOPPED,
						elapsed(tick - watch.lastTntTick)));
			}
			for (ObsidianClusters.Report report : watch.obsidian.poll(tick, config.obsidian())) {
				FIRED.add(new Fired(profile.name(), Scene.OBSIDIAN_APPEARED, Map.of(
						"count", Integer.toString(report.count()),
						"center", format(report.center()),
						"min", format(report.min()),
						"max", format(report.max()))));
			}
		}
		if (FIRED.isEmpty()) {
			return;
		}
		// Copied first: a task's command may prime TNT, which adds to FIRED.
		List<Fired> fired = List.copyOf(FIRED);
		FIRED.clear();
		for (Fired event : fired) {
			ServerProfile profile = ServerProfileStore.get(event.profile());
			if (profile != null && profile.watch()) {
				TaskRunner.run(server, profile, event.scene(), event.vars());
			}
		}
	}

	/** {elapsed} in seconds (at 20 ticks a second, rounded up so it is never 0) and {elapsed_ticks}. */
	private static Map<String, String> elapsed(long ticks) {
		return Map.of("elapsed", Long.toString(Math.ceilDiv(ticks, 20L)), "elapsed_ticks", Long.toString(ticks));
	}

	private static String format(BlockPos pos) {
		return pos.getX() + " " + pos.getY() + " " + pos.getZ();
	}
}
