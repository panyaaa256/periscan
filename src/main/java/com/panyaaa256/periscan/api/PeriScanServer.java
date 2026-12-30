package com.panyaaa256.periscan.api;

import com.panyaaa256.periscan.persist.PeriProfile;
import com.panyaaa256.periscan.persist.ProfileNames;
import com.panyaaa256.periscan.server.config.EaterLayers;
import com.panyaaa256.periscan.server.config.ServerConfig;
import com.panyaaa256.periscan.server.profile.ServerProfile;
import com.panyaaa256.periscan.server.profile.ServerProfileStore;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * The profiles the server keeps, and the world eater its config describes,
 * for addons such as PeriWatch. Not a public API: it changes with PeriScan,
 * and an addon pins the PeriScan versions it was built against. Addons use
 * this package and {@link PeriProfile}, nothing else of PeriScan.
 * <p>
 * Call it on the server thread. The profiles are read when the server starts
 * (in SERVER_STARTING) and dropped when it stops; in between, every change is
 * saved to the world folder at once.
 */
public final class PeriScanServer {
	private PeriScanServer() {
	}

	/** Hears of profiles being added and removed, on the server thread, after the change is saved. */
	public interface ProfileListener {
		/** The profile was added: by /peri add, by an addon, or as a new area for a name. */
		default void profileAdded(PeriProfile profile) {
		}

		/** The profile was removed: by an addon, by expiring, or because its name got a new area. */
		default void profileRemoved(PeriProfile profile) {
		}
	}

	public enum AddResult {
		ADDED,
		/** Added, but it could not be written to the world folder; it holds until the server stops. */
		NOT_SAVED,
		/** The server already has a profile of that name. */
		EXISTS,
		/** See {@link #canAdd}. */
		INVALID
	}

	public enum RemoveResult {
		REMOVED,
		/** Removed, but it could not be written to the world folder; it comes back after a restart. */
		NOT_SAVED,
		/** The server has no profile of that name. */
		NOT_FOUND
	}

	/**
	 * The outcome of reading the server config again.
	 *
	 * @param read     whether the file was read; when not, the settings in use stay
	 * @param file     the config file
	 * @param warnings the parts of the file that were skipped, in English
	 */
	public record ReloadResult(boolean read, Path file, List<String> warnings) {
	}

	/**
	 * The world eater the server config describes, in the obsidian
	 * prediction's part of it.
	 *
	 * @param sweeperY      {@code obsidian_prediction.sweeper_y}: the Y of the
	 *                      highest of the layers whose liquids the eater's
	 *                      sweeper clears, that is the top layer of its first pass
	 * @param layersPerPass {@code obsidian_prediction.layers_per_pass}: the
	 *                      layers the eater digs in one pass
	 */
	public record Eater(int sweeperY, int layersPerPass) {
	}

	/** The server's profiles by name, in the order they were added. */
	public static Map<String, PeriProfile> profiles() {
		Map<String, PeriProfile> profiles = new LinkedHashMap<>();
		ServerProfileStore.profiles().forEach((name, profile) -> profiles.put(name, profile.area()));
		return profiles;
	}

	/** The named profile, or null. */
	public static PeriProfile profile(String name) {
		ServerProfile profile = ServerProfileStore.get(name);
		return profile != null ? profile.area() : null;
	}

	/**
	 * Whether the text can be a profile name: the characters of an unquoted
	 * command argument, so it can be put into a command as it is.
	 */
	public static boolean isValidName(String name) {
		return ProfileNames.isValid(name);
	}

	/**
	 * Whether the area can be a server profile: a valid name, inside the world,
	 * not larger than {@link PeriProfile#MAX_SIDE_CHUNKS}, and in a dimension
	 * of the server other than the end.
	 */
	public static boolean canAdd(MinecraftServer server, PeriProfile area) {
		return ServerProfileStore.isValid(server, area);
	}

	/** Adds the profile, as used today. Unlike /peri add, not limited by profiles.max_count. */
	public static AddResult add(MinecraftServer server, PeriProfile area) {
		if (!canAdd(server, area)) {
			return AddResult.INVALID;
		}
		if (ServerProfileStore.get(area.name()) != null) {
			return AddResult.EXISTS;
		}
		return ServerProfileStore.put(new ServerProfile(area, LocalDate.now())) ? AddResult.ADDED : AddResult.NOT_SAVED;
	}

	public static RemoveResult remove(String name) {
		if (ServerProfileStore.get(name) == null) {
			return RemoveResult.NOT_FOUND;
		}
		return ServerProfileStore.remove(name) ? RemoveResult.REMOVED : RemoveResult.NOT_SAVED;
	}

	/** Marks the profile as used today, which puts off its expiry. Does nothing for a name the server lacks. */
	public static void markUsed(String name) {
		ServerProfileStore.touch(name);
	}

	/**
	 * Keeps the profiles the predicate holds for from expiring. Register it
	 * once, when the addon starts; it is asked on the server thread, each time
	 * the expired profiles are removed.
	 */
	public static void keepProfiles(Predicate<String> keep) {
		ServerProfileStore.keep(keep);
	}

	/** Register once, when the addon starts. */
	public static void addProfileListener(ProfileListener listener) {
		ServerProfileStore.addListener(new ServerProfileStore.Listener() {
			@Override
			public void profileAdded(PeriProfile profile) {
				listener.profileAdded(profile);
			}

			@Override
			public void profileRemoved(PeriProfile profile) {
				listener.profileRemoved(profile);
			}
		});
	}

	/**
	 * The world eater the server config describes, read whether or not the
	 * obsidian prediction is on, with the defaults for what the config leaves
	 * out or gets wrong. Read again first if the file changed.
	 */
	public static Eater eater() {
		EaterLayers layers = ServerConfig.eaterLayers();
		return new Eater(layers.sweeperY(), layers.layersPerPass());
	}

	/**
	 * Reads {@code config/periscan-server.json} again now, even if it did not
	 * change, e.g. for an addon's reload command that shows the warnings.
	 * Without it, an edit applies anyway the next time a setting is used.
	 */
	public static ReloadResult reloadConfig() {
		ServerConfig.LoadResult result = ServerConfig.load();
		return new ReloadResult(result.read(), ServerConfig.file(), result.warnings());
	}
}
