package com.panyaaa256.periscan.server.profile;

import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.persist.PeriProfile;
import com.panyaaa256.periscan.persist.ProfileNames;
import com.panyaaa256.periscan.server.config.ServerConfig;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

/**
 * The profiles of the world the server runs, read from
 * {@code <world>/periscan/profiles.json} when the server starts and written
 * back on every change. Only touched on the server thread.
 * <p>
 * Profiles left unused for the days of the server config are removed when
 * the server starts and once a day while it runs (see {@link ServerProfile#expired}),
 * unless an addon keeps them (see {@link #keep}).
 */
public final class ServerProfileStore {
	/** Hears of profiles being added and removed, on the server thread, after the change is saved. */
	public interface Listener {
		/** The profile was added, or its name got this new area. */
		void profileAdded(PeriProfile profile);

		/** The profile was removed or expired, or its name got a new area. */
		void profileRemoved(PeriProfile profile);
	}

	// How often to check whether the day changed: a minute.
	private static final int EXPIRY_CHECK_TICKS = 20 * 60;

	private static Path file;
	private static ServerProfileFile.Data data = new ServerProfileFile.Data();
	// The day expired profiles were last removed, or null before the first time.
	private static LocalDate expiredOn;
	// Registered by addons when they start, so they outlive a server.
	private static final List<Predicate<String>> KEEPERS = new CopyOnWriteArrayList<>();
	private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();

	private ServerProfileStore() {
	}

	public static void init() {
		ServerLifecycleEvents.SERVER_STARTING.register(ServerProfileStore::load);
		// After SERVER_STARTING, so the config (and its expiry days) is loaded.
		ServerLifecycleEvents.SERVER_STARTED.register(server -> removeExpired(LocalDate.now()));
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (server.getTickCount() % EXPIRY_CHECK_TICKS == 0 && !LocalDate.now().equals(expiredOn)) {
				removeExpired(LocalDate.now());
			}
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			file = null;
			data = new ServerProfileFile.Data();
			expiredOn = null;
		});
	}

	/** The file the profiles of this world are kept in. */
	public static Path fileOf(MinecraftServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve("periscan").resolve("profiles.json").normalize();
	}

	private static void load(MinecraftServer server) {
		file = fileOf(server);
		data = ServerProfileFile.read(file, LocalDate.now());
	}

	/** The profiles, in the order they were added. */
	public static Map<String, ServerProfile> profiles() {
		return Collections.unmodifiableMap(data.profiles);
	}

	/** The named profile, or null. */
	public static ServerProfile get(String name) {
		return data.profiles.get(name);
	}

	/**
	 * Adds or replaces the profile and saves. A profile of the same name that
	 * is invalid in the file is replaced too.
	 *
	 * @return whether the change was saved; it holds until the server stops either way
	 */
	public static boolean put(ServerProfile profile) {
		ServerProfile before = data.profiles.get(profile.name());
		data.put(profile);
		boolean saved = save();
		if (before == null || !before.area().equals(profile.area())) {
			if (before != null) {
				fireRemoved(before.area());
			}
			LISTENERS.forEach(listener -> listener.profileAdded(profile.area()));
		}
		return saved;
	}

	/**
	 * Removes the profile and saves.
	 *
	 * @return whether the change was saved
	 */
	public static boolean remove(String name) {
		ServerProfile removed = data.profiles.remove(name);
		boolean saved = save();
		if (removed != null) {
			fireRemoved(removed.area());
		}
		return saved;
	}

	public static void keep(Predicate<String> keeper) {
		KEEPERS.add(keeper);
	}

	public static void addListener(Listener listener) {
		LISTENERS.add(listener);
	}

	private static void fireRemoved(PeriProfile area) {
		LISTENERS.forEach(listener -> listener.profileRemoved(area));
	}

	/**
	 * Whether the area can be a server profile: a valid name, coordinates
	 * inside the world, not too large, and a dimension of the server other
	 * than the end (peris are never built there). The client is not trusted
	 * to have checked.
	 */
	public static boolean isValid(MinecraftServer server, PeriProfile area) {
		if (!ProfileNames.isValid(area.name()) || area.minX() > area.maxX() || area.minZ() > area.maxZ()
				|| Math.abs((long) area.minX()) > PeriProfile.MAX_CHUNK_COORD
				|| Math.abs((long) area.minZ()) > PeriProfile.MAX_CHUNK_COORD
				|| Math.abs((long) area.maxX()) > PeriProfile.MAX_CHUNK_COORD
				|| Math.abs((long) area.maxZ()) > PeriProfile.MAX_CHUNK_COORD
				|| area.exceedsMaxSize()) {
			return false;
		}
		ServerLevel level = levelOf(server, area);
		return level != null && level.dimension() != Level.END;
	}

	/** The server's level of the area's dimension, or null when it has none. */
	public static ServerLevel levelOf(MinecraftServer server, PeriProfile area) {
		for (ServerLevel level : server.getAllLevels()) {
			if (level.dimension().identifier().toString().equals(area.dimension())) {
				return level;
			}
		}
		return null;
	}

	/** Marks the profile as used today, saving only when that changes it. */
	public static void touch(String name) {
		ServerProfile profile = data.profiles.get(name);
		LocalDate today = LocalDate.now();
		if (profile != null && !today.equals(profile.lastUsed())) {
			put(profile.withLastUsed(today));
		}
	}

	/** Marks the profiles of exactly this area as used today (a scan names no profile). */
	public static void touchArea(String dimension, int minX, int minZ, int maxX, int maxZ) {
		for (ServerProfile profile : List.copyOf(data.profiles.values())) {
			var area = profile.area();
			if (area.dimension().equals(dimension) && area.minX() == minX && area.minZ() == minZ
					&& area.maxX() == maxX && area.maxZ() == maxZ) {
				touch(profile.name());
			}
		}
	}

	/** Removes the profiles unused for the days of the server config that no addon keeps. */
	static void removeExpired(LocalDate today) {
		expiredOn = today;
		int days = ServerConfig.profiles().expireAfterDays();
		List<ServerProfile> expired = new ArrayList<>();
		for (ServerProfile profile : data.profiles.values()) {
			if (profile.expired(today, days) && KEEPERS.stream().noneMatch(keeper -> keeper.test(profile.name()))) {
				expired.add(profile);
			}
		}
		if (expired.isEmpty()) {
			return;
		}
		expired.forEach(profile -> data.profiles.remove(profile.name()));
		save();
		expired.forEach(profile -> fireRemoved(profile.area()));
		PeriScan.LOGGER.info("PeriScan: removed server profiles unused for {} days: {}", days, String.join(", ", expired.stream().map(ServerProfile::name).toList()));
	}

	private static boolean save() {
		return file != null && ServerProfileFile.write(file, data);
	}
}
