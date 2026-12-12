package com.panyaaa256.periscan.server.profile;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Set;
import java.util.function.Consumer;

/**
 * The server config: who may keep profiles on the server, and how long
 * unused profiles are kept. Keys it does not know are reported, so a misspelt
 * one does not go unnoticed.
 *
 * <pre>
 * "permissions": { "sync": 0 },
 * "profiles": { "expire_after_days": 20, "max_count": 100 }
 * </pre>
 *
 * @param syncLevel       permission level for adding profiles to the server,
 *                        listing and downloading them from /peri
 * @param expireAfterDays days an unused profile is kept (see
 *                        {@link ServerProfile#expired}); 0 keeps them forever
 * @param maxCount        the most profiles /peri add may fill the server with;
 *                        0 for no limit. Addons adding profiles are not limited.
 */
public record ProfileSettings(int syncLevel, int expireAfterDays, int maxCount) {
	public static final ProfileSettings DEFAULT = new ProfileSettings(0, 20, 100);
	private static final Set<String> ROOT_KEYS = Set.of("permissions", "profiles");
	private static final Set<String> PERMISSION_KEYS = Set.of("sync");
	private static final Set<String> PROFILE_KEYS = Set.of("expire_after_days", "max_count");
	// More profiles than this would make /peri list and the profiles file unwieldy.
	private static final int MAX_COUNT = 100_000;
	// Vanilla's permission levels: 0 everyone, 2 game masters (command blocks), 4 owners.
	private static final int MAX_LEVEL = 4;
	// A hundred years: longer is the same as never.
	private static final int MAX_DAYS = 36500;

	/**
	 * Reads the profile part of the config's root object.
	 *
	 * @param warn receives a message for each part that is skipped
	 */
	public static ProfileSettings parse(JsonObject root, Consumer<String> warn) {
		warnUnknownKeys(root, ROOT_KEYS, null, warn);
		JsonObject permissions = object(root, "permissions", warn);
		warnUnknownKeys(permissions, PERMISSION_KEYS, "permissions", warn);
		JsonObject profiles = object(root, "profiles", warn);
		warnUnknownKeys(profiles, PROFILE_KEYS, "profiles", warn);
		return new ProfileSettings(
				integer(permissions, "sync", DEFAULT.syncLevel, MAX_LEVEL, "permissions", warn),
				integer(profiles, "expire_after_days", DEFAULT.expireAfterDays, MAX_DAYS, "profiles", warn),
				integer(profiles, "max_count", DEFAULT.maxCount, MAX_COUNT, "profiles", warn));
	}

	/**
	 * Reports the keys of the object that are not among the known ones.
	 *
	 * @param where the object's path in the config, or null for the root
	 */
	private static void warnUnknownKeys(JsonObject object, Set<String> known, String where, Consumer<String> warn) {
		for (String key : object.keySet()) {
			if (!known.contains(key)) {
				warn.accept((where == null ? "" : where + ": ") + "unknown key \"" + key + "\"; ignored");
			}
		}
	}

	private static JsonObject object(JsonObject root, String key, Consumer<String> warn) {
		JsonElement element = root.get(key);
		if (element == null) {
			return new JsonObject();
		}
		if (!element.isJsonObject()) {
			warn.accept("\"" + key + "\" is not an object; using the defaults");
			return new JsonObject();
		}
		return element.getAsJsonObject();
	}

	private static int integer(JsonObject object, String key, int fallback, int max, String where,
			Consumer<String> warn) {
		JsonElement element = object.get(key);
		if (element == null) {
			return fallback;
		}
		if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()) {
			double value = element.getAsDouble();
			if (value == Math.floor(value) && value >= 0 && value <= max) {
				return (int) value;
			}
		}
		warn.accept(where + "." + key + " must be a whole number from 0 to " + max + "; using " + fallback);
		return fallback;
	}
}
