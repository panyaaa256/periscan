package com.panyaaa256.periscan.server.profile;

import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.server.ServerConfig;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * The profiles of the world the server runs, read from
 * {@code <world>/periscan/profiles.json} when the server starts and written
 * back on every change. Only touched on the server thread.
 * <p>
 * Profiles left unused for the days of the server config are removed when
 * the server starts and once a day while it runs; see {@link ServerProfile#expired}.
 */
public final class ServerProfileStore {
	// How often to check whether the day changed: a minute.
	private static final int EXPIRY_CHECK_TICKS = 20 * 60;

	private static Path file;
	private static ServerProfileFile.Data data = new ServerProfileFile.Data();
	// The day expired profiles were last removed, or null before the first time.
	private static LocalDate expiredOn;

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
		data.put(profile);
		return save();
	}

	/**
	 * Removes the profile and saves.
	 *
	 * @return whether the change was saved
	 */
	public static boolean remove(String name) {
		data.profiles.remove(name);
		return save();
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

	/** Removes the profiles unused for the days of the server config. */
	static void removeExpired(LocalDate today) {
		expiredOn = today;
		int days = ServerConfig.profiles().expireAfterDays();
		List<String> expired = new ArrayList<>();
		for (ServerProfile profile : data.profiles.values()) {
			if (profile.expired(today, days)) {
				expired.add(profile.name());
			}
		}
		if (expired.isEmpty()) {
			return;
		}
		expired.forEach(data.profiles::remove);
		save();
		PeriScan.LOGGER.info("PeriScan: removed server profiles unused for {} days: {}", days, String.join(", ", expired));
	}

	private static boolean save() {
		return file != null && ServerProfileFile.write(file, data);
	}
}
