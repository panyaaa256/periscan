package com.panyaaa256.periscan.server.profile;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;

/**
 * The profiles of the world the server runs, read from
 * {@code <world>/periscan/profiles.json} when the server starts and written
 * back on every change. Only touched on the server thread.
 */
public final class ServerProfileStore {
	private static Path file;
	private static ServerProfileFile.Data data = new ServerProfileFile.Data();

	private ServerProfileStore() {
	}

	public static void init() {
		ServerLifecycleEvents.SERVER_STARTING.register(ServerProfileStore::load);
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			file = null;
			data = new ServerProfileFile.Data();
		});
	}

	/** The file the profiles of this world are kept in. */
	public static Path fileOf(MinecraftServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve("periscan").resolve("profiles.json").normalize();
	}

	private static void load(MinecraftServer server) {
		file = fileOf(server);
		data = ServerProfileFile.read(file);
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

	private static boolean save() {
		return file != null && ServerProfileFile.write(file, data);
	}
}
