package com.panyaaa256.periscan.server.profile;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.function.Consumer;

/**
 * The profile part of the server config: who may use which commands, and how
 * long unused profiles are kept.
 *
 * <pre>
 * "permissions": { "sync": 0, "manage": 2 },
 * "profiles": { "expire_after_days": 20, "max_count": 100 }
 * </pre>
 *
 * @param syncLevel       permission level for adding profiles to the server,
 *                        listing and downloading them from /peri
 * @param manageLevel     permission level for /periserver: watching,
 *                        schematics, removing, reloading
 * @param expireAfterDays days an unused profile is kept (see
 *                        {@link ServerProfile#expired}); 0 keeps them forever
 * @param maxCount        the most profiles /peri add may fill the server with;
 *                        0 for no limit. /periserver add is not limited.
 */
public record ProfileSettings(int syncLevel, int manageLevel, int expireAfterDays, int maxCount) {
	public static final ProfileSettings DEFAULT = new ProfileSettings(0, 2, 20, 100);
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
		JsonObject permissions = object(root, "permissions", warn);
		JsonObject profiles = object(root, "profiles", warn);
		return new ProfileSettings(
				integer(permissions, "sync", DEFAULT.syncLevel, MAX_LEVEL, "permissions", warn),
				integer(permissions, "manage", DEFAULT.manageLevel, MAX_LEVEL, "permissions", warn),
				integer(profiles, "expire_after_days", DEFAULT.expireAfterDays, MAX_DAYS, "profiles", warn),
				integer(profiles, "max_count", DEFAULT.maxCount, MAX_COUNT, "profiles", warn));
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
