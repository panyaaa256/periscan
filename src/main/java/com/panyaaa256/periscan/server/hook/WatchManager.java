package com.panyaaa256.periscan.server.hook;

import com.panyaaa256.periscan.PeriScan;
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
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Watches the profiles the server watches, whoever is online: TNT being
 * primed and obsidian forming inside them. Fires the scenes of the server
 * config, at the end of the tick rather than inside the game code that
 * reported the event.
 * <p>
 * TNT is only reported as stopped after some was seen since the server
 * started (or the profile started being watched): a machine that is not
 * running when the server starts is not a stopped one.
 * <p>
 * The scenes of verify.on also compare the profile's schematic with the world
 * through Servux, which takes ticks. A profile runs one verify at a time; a
 * scene that asks for one meanwhile is kept, and the latest of those starts
 * the next verify. The result fires verify_passed, verify_failed or
 * verify_error at the end of a tick, like the other scenes, and only for the
 * watch that started the verify: a profile no longer watched, or watched anew
 * (its area changed, watching turned off and on, the server restarted), drops
 * it.
 */
public final class WatchManager {
	/**
	 * A verify that runs longer than this (20 minutes) is taken for lost, so
	 * that one Servux never ends does not stop the profile's verifying for good.
	 */
	private static final long VERIFY_TIMEOUT_TICKS = 20 * 60 * 20;

	private static final class Watch {
		final PeriProfile area;
		// Server tick of the last TNT primed in the profile, or -1 for none yet.
		long lastTntTick = -1;
		boolean tntStopped;
		final ObsidianClusters obsidian = new ObsidianClusters();
		// The verify running, by number, so a late result of a timed out one is told apart; 0 for none.
		int verifying;
		int lastVerify;
		long verifyStartTick;
		// The latest scene that asked for a verify while one ran, or null.
		Scene verifyNext;

		Watch(PeriProfile area) {
			this.area = area;
		}
	}

	private record Fired(String profile, Scene scene, Map<String, String> vars) {
	}

	/** How a verify of a watch ended; the placement is the profile's schematic when it started. */
	private record Verified(String profile, Watch watch, int verify, String placement, Scene trigger,
			ServuxVerify.Outcome outcome) {
	}

	private static final Map<String, Watch> WATCHES = new HashMap<>();
	private static final List<Fired> FIRED = new ArrayList<>();
	// Filled by Servux, maybe from another thread; emptied at the end of each tick.
	private static final Queue<Verified> VERIFIED = new ConcurrentLinkedQueue<>();

	private WatchManager() {
	}

	public static void init() {
		ServerTickEvents.END_SERVER_TICK.register(WatchManager::tick);
		TaskRunner.init();
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			WATCHES.clear();
			FIRED.clear();
			// Results arriving later are for watches no longer in WATCHES, and are dropped.
			VERIFIED.clear();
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
		// After the loop above, so the watches left are those of profiles still watched as they were.
		for (Verified verified; (verified = VERIFIED.poll()) != null; ) {
			finishVerify(server, verified);
		}
		if (FIRED.isEmpty()) {
			return;
		}
		// Copied first: a task's command may prime TNT, which adds to FIRED.
		List<Fired> fired = List.copyOf(FIRED);
		FIRED.clear();
		for (Fired event : fired) {
			ServerProfile profile = ServerProfileStore.get(event.profile());
			if (profile == null || !profile.watch()) {
				continue;
			}
			TaskRunner.run(server, profile, event.scene(), event.vars());
			Watch watch = WATCHES.get(profile.name());
			if (watch != null && config.verify().on().contains(event.scene())) {
				startVerify(server, profile, watch, event.scene());
			}
		}
	}

	/** Compares the profile's schematic with the world, unless it has none or a verify is running. */
	private static void startVerify(MinecraftServer server, ServerProfile profile, Watch watch, Scene trigger) {
		String placement = profile.schematic();
		if (placement == null) {
			// The schematic is what turns verifying on for a profile.
			return;
		}
		long tick = server.getTickCount();
		if (watch.verifying != 0) {
			if (tick - watch.verifyStartTick < VERIFY_TIMEOUT_TICKS) {
				watch.verifyNext = trigger;
				return;
			}
			PeriScan.LOGGER.warn("PeriScan: the verify of profile '{}' has had no result for {} ticks; starting another",
					profile.name(), tick - watch.verifyStartTick);
		}
		int verify = ++watch.lastVerify;
		watch.verifying = verify;
		watch.verifyStartTick = tick;
		watch.verifyNext = null;
		String name = profile.name();
		ServuxVerify.start(server, placement, ServerConfig.hooks().verify(),
				outcome -> VERIFIED.add(new Verified(name, watch, verify, placement, trigger, outcome)));
	}

	/** Fires the scene of a verify's outcome, then starts the verify asked for meanwhile, if any. */
	private static void finishVerify(MinecraftServer server, Verified verified) {
		Watch watch = verified.watch();
		if (WATCHES.get(verified.profile()) != watch || watch.verifying != verified.verify()) {
			// The profile is no longer watched as it was when the verify started, or the verify timed out.
			return;
		}
		watch.verifying = 0;
		ServerProfile profile = ServerProfileStore.get(verified.profile());
		if (profile == null) {
			return;
		}
		Scene next = watch.verifyNext;
		ServuxVerify.Outcome outcome = verified.outcome();
		if (!verified.placement().equals(profile.schematic())) {
			// The schematic was changed meanwhile: the result is for the old one. Verify again.
			PeriScan.LOGGER.info("PeriScan: dropped the verify of profile '{}': its schematic changed", profile.name());
			next = verified.trigger();
		} else if (!outcome.cancelled()) {
			FIRED.add(new Fired(profile.name(), verifyScene(profile, outcome), verifyVars(verified.trigger(), outcome)));
		}
		if (next != null) {
			startVerify(server, profile, watch, next);
		}
	}

	private static Scene verifyScene(ServerProfile profile, ServuxVerify.Outcome outcome) {
		if (outcome.error() != null) {
			PeriScan.LOGGER.warn("PeriScan: could not verify the schematic of profile '{}': {}", profile.name(),
					outcome.error());
			return Scene.VERIFY_ERROR;
		}
		return ServerConfig.hooks().verify().passes(outcome.counts()) ? Scene.VERIFY_PASSED : Scene.VERIFY_FAILED;
	}

	/** {trigger}, the counts (empty when there are none) and {error} (empty when there is none). */
	private static Map<String, String> verifyVars(Scene trigger, ServuxVerify.Outcome outcome) {
		Map<String, String> vars = new HashMap<>();
		vars.put("trigger", trigger.id());
		for (String count : VerifySettings.COUNTS) {
			Integer value = outcome.counts().get(count);
			vars.put(count, value != null ? value.toString() : "");
		}
		for (String chunks : List.of("unloaded", "ungenerated")) {
			Integer value = outcome.counts().get(chunks);
			vars.put(chunks, value != null ? value.toString() : "");
		}
		vars.put("error", outcome.error() != null ? outcome.error() : "");
		return vars;
	}

	/** {elapsed} in seconds (at 20 ticks a second, rounded up so it is never 0) and {elapsed_ticks}. */
	private static Map<String, String> elapsed(long ticks) {
		return Map.of("elapsed", Long.toString(Math.ceilDiv(ticks, 20L)), "elapsed_ticks", Long.toString(ticks));
	}

	private static String format(BlockPos pos) {
		return pos.getX() + " " + pos.getY() + " " + pos.getZ();
	}
}
