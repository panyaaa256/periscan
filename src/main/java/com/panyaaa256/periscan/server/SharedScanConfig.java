package com.panyaaa256.periscan.server;

import com.google.gson.JsonObject;
import com.panyaaa256.periscan.scan.ScanSettings;
import com.panyaaa256.periscan.scan.ZoneDefaults;
import com.panyaaa256.periscan.server.profile.ServerProfile;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The shared scans' part of the server config: the server profiles whose
 * eater area the server keeps scanned for every player, from the time it
 * starts, and the blocks it highlights there (see {@link SharedScan}).
 *
 * <pre>
 * "shared_scan": {
 *   "profiles": [],
 *   "blocks": ["minecraft:obsidian", ...],
 *   "waterlogged": true,
 *   "waterlogged_exclude_push_destroy": true,
 *   "waterlogged_blacklist": []
 * }
 * </pre>
 *
 * <p>The blocks are the server's, not the players': a shared scan is the same
 * for every player who looks at it. Each player's own settings still decide
 * the trenches, the scanned height and which zones are shown.
 *
 * @param profiles                      names of the server profiles to keep scanned, without repeats
 * @param blocks                        what the eater zone highlights: block ids and tags, as in the
 *                                      players' settings
 * @param waterlogged                   whether waterlogged blocks are highlighted too
 * @param waterloggedExcludePushDestroy whether waterlogged blocks a piston push destroys are left out
 * @param waterloggedBlacklist          waterlogged blocks left out
 */
public record SharedScanConfig(List<String> profiles, List<String> blocks, boolean waterlogged,
		boolean waterloggedExcludePushDestroy, List<String> waterloggedBlacklist) {
	public static final String KEY = "shared_scan";
	/**
	 * The blocks of the players' default eater zone but kelp: an ocean has
	 * kelp in most of its columns, and a shared scan keeps every block it
	 * finds for as long as the server runs.
	 */
	private static final List<String> DEFAULT_BLOCKS = ZoneDefaults.EATER_BLOCKS.stream()
			.filter(block -> !block.equals("minecraft:kelp") && !block.equals("minecraft:kelp_plant"))
			.toList();
	public static final SharedScanConfig DEFAULT = new SharedScanConfig(List.of(), DEFAULT_BLOCKS,
			ZoneDefaults.EATER_WATERLOGGED, ZoneDefaults.WATERLOGGED_EXCLUDE_PUSH_DESTROY, List.of());
	private static final Set<String> KEYS = Set.of("profiles", "blocks", "waterlogged",
			"waterlogged_exclude_push_destroy", "waterlogged_blacklist");
	// Not used: the eater zone of a shared scan covers the whole region, trenches included.
	private static final int TRENCH_WIDTH = 3;

	/**
	 * Reads the shared scans' part of the config's root object.
	 *
	 * @param warn receives a message for each part that is skipped
	 */
	static SharedScanConfig parse(JsonObject root, Consumer<String> warn) {
		JsonObject object = ConfigJson.object(root, KEY, warn);
		ConfigJson.warnUnknownKeys(object, KEYS, KEY, warn);
		Set<String> profiles = new LinkedHashSet<>();
		for (String name : ConfigJson.strings(object, "profiles", DEFAULT.profiles, KEY, warn)) {
			if (ServerProfile.isValidName(name)) {
				profiles.add(name);
			} else {
				warn.accept(KEY + ".profiles holds \"" + name + "\", which cannot be a profile name; ignored");
			}
		}
		return new SharedScanConfig(List.copyOf(profiles),
				ConfigJson.strings(object, "blocks", DEFAULT.blocks, KEY, warn),
				ConfigJson.bool(object, "waterlogged", DEFAULT.waterlogged, KEY, warn),
				ConfigJson.bool(object, "waterlogged_exclude_push_destroy", DEFAULT.waterloggedExcludePushDestroy,
						KEY, warn),
				ConfigJson.strings(object, "waterlogged_blacklist", DEFAULT.waterloggedBlacklist, KEY, warn));
	}

	/**
	 * The scan settings of a shared scan: the eater zone alone, over the whole
	 * region (trenches included) and every layer of the dimension. A player's
	 * session cuts out what the player's own settings show.
	 */
	public ScanSettings scanSettings() {
		ScanSettings.BlockZone off = new ScanSettings.BlockZone(false, List.of(), false);
		return new ScanSettings(TRENCH_WIDTH, TRENCH_WIDTH, ObsidianPredictionConfig.MAX_Y, ObsidianPredictionConfig.MIN_Y,
				off, off, false, new ScanSettings.BlockZone(true, blocks, waterlogged),
				List.of(), 0, true, waterloggedExcludePushDestroy, waterloggedBlacklist, false);
	}
}
