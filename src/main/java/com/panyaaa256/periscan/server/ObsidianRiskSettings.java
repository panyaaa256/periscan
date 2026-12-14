package com.panyaaa256.periscan.server;

import com.google.gson.JsonObject;

import java.util.Set;
import java.util.function.Consumer;

/**
 * The obsidian prediction's part of the server config: whether the server
 * works it out for the players who ask, and the world eater it works it out
 * for. It is the server's, not the players': the prediction only exists on a
 * server with PeriScan, and what it costs the server depends on these values.
 *
 * <pre>
 * "obsidian_prediction": { "enabled": false, "layers_per_pass": 2, "origin_y": 63, "tnt_height": 75 }
 * </pre>
 *
 * @param enabled       whether the server works the prediction out at all
 * @param layersPerPass layers the eater digs in one pass
 * @param originY       the highest layer of the eater's first pass
 * @param tntHeight     height of the eater's TNT, when primed, above the top
 *                      of the layers it digs (the TNT block's bottom)
 */
public record ObsidianRiskSettings(boolean enabled, int layersPerPass, int originY, int tntHeight) {
	public static final ObsidianRiskSettings DEFAULT = new ObsidianRiskSettings(false, 2, 63, 75);
	static final String KEY = "obsidian_prediction";
	private static final Set<String> KEYS = Set.of("enabled", "layers_per_pass", "origin_y", "tnt_height");
	// More layers per pass widen the margin of chunks each area needs, and so the memory it takes.
	public static final int MAX_LAYERS_PER_PASS = 8;
	// The highest and lowest Y a dimension can have.
	public static final int MIN_Y = -2032;
	public static final int MAX_Y = 2031;
	public static final int MAX_TNT_HEIGHT = 384;

	/**
	 * Reads the obsidian prediction's part of the config's root object.
	 *
	 * @param warn receives a message for each part that is skipped
	 */
	public static ObsidianRiskSettings parse(JsonObject root, Consumer<String> warn) {
		JsonObject object = ConfigJson.object(root, KEY, warn);
		ConfigJson.warnUnknownKeys(object, KEYS, KEY, warn);
		return new ObsidianRiskSettings(
				ConfigJson.bool(object, "enabled", DEFAULT.enabled, KEY, warn),
				ConfigJson.integer(object, "layers_per_pass", DEFAULT.layersPerPass, 1, MAX_LAYERS_PER_PASS, KEY, warn),
				ConfigJson.integer(object, "origin_y", DEFAULT.originY, MIN_Y, MAX_Y, KEY, warn),
				ConfigJson.integer(object, "tnt_height", DEFAULT.tntHeight, 1, MAX_TNT_HEIGHT, KEY, warn));
	}
}
