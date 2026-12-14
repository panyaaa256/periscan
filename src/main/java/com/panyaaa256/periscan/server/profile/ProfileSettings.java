package com.panyaaa256.periscan.server.profile;

import com.google.gson.JsonObject;
import com.panyaaa256.periscan.server.ConfigJson;

import java.util.Set;
import java.util.function.Consumer;

/**
 * The profiles' part of the server config: who may keep profiles on the
 * server, and how long unused profiles are kept.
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
	private static final Set<String> PERMISSION_KEYS = Set.of("sync");
	private static final Set<String> PROFILE_KEYS = Set.of("expire_after_days", "max_count");
	// More profiles than this would make /peri list and the profiles file unwieldy.
	private static final int MAX_COUNT = 100_000;
	// Vanilla's permission levels: 0 everyone, 2 game masters (command blocks), 4 owners.
	private static final int MAX_LEVEL = 4;
	// A hundred years: longer is the same as never.
	private static final int MAX_DAYS = 36500;

	/**
	 * Reads the profiles' part of the config's root object.
	 *
	 * @param warn receives a message for each part that is skipped
	 */
	public static ProfileSettings parse(JsonObject root, Consumer<String> warn) {
		JsonObject permissions = ConfigJson.object(root, "permissions", warn);
		ConfigJson.warnUnknownKeys(permissions, PERMISSION_KEYS, "permissions", warn);
		JsonObject profiles = ConfigJson.object(root, "profiles", warn);
		ConfigJson.warnUnknownKeys(profiles, PROFILE_KEYS, "profiles", warn);
		return new ProfileSettings(
				ConfigJson.integer(permissions, "sync", DEFAULT.syncLevel, 0, MAX_LEVEL, "permissions", warn),
				ConfigJson.integer(profiles, "expire_after_days", DEFAULT.expireAfterDays, 0, MAX_DAYS, "profiles", warn),
				ConfigJson.integer(profiles, "max_count", DEFAULT.maxCount, 0, MAX_COUNT, "profiles", warn));
	}
}
