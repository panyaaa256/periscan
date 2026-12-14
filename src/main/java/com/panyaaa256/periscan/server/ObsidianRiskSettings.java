package com.panyaaa256.periscan.server;

import com.google.gson.JsonObject;
import com.panyaaa256.periscan.obsidian.TntBlast;

import java.util.Set;
import java.util.function.Consumer;

/**
 * The obsidian prediction's part of the server config: whether the server
 * works it out for the players who ask, and the world eater it works it out
 * for. It is the server's, not the players': the prediction only exists on a
 * server with PeriScan, and what it costs the server depends on these values.
 *
 * <pre>
 * "obsidian_prediction": { "enabled": false, "layers_per_pass": 2, "origin_y": 63, "tnt_y": 139 }
 * </pre>
 *
 * @param enabled       whether the server works the prediction out at all
 * @param layersPerPass layers the eater digs in one pass
 * @param originY       the highest layer of the eater's first pass
 * @param tntY          the Y of the block the eater's TNT is primed in, in
 *                      the first pass (the TNT's bottom). The eater lowers it
 *                      with its layers, so it stays the same height above them.
 */
public record ObsidianRiskSettings(boolean enabled, int layersPerPass, int originY, int tntY) {
	// The TNT is primed this high above the top of the layers being dug unless the config says otherwise.
	private static final int DEFAULT_TNT_HEIGHT = 75;
	public static final ObsidianRiskSettings DEFAULT = new ObsidianRiskSettings(false, 2, 63, 63 + 1 + DEFAULT_TNT_HEIGHT);
	static final String KEY = "obsidian_prediction";
	private static final Set<String> KEYS = Set.of("enabled", "layers_per_pass", "origin_y", "tnt_y");
	// More layers per pass widen the margin of chunks each area needs, and so the memory it takes.
	public static final int MAX_LAYERS_PER_PASS = 8;
	// The highest and lowest Y a dimension can have.
	public static final int MIN_Y = -2032;
	public static final int MAX_Y = 2031;
	// Primed lower than this above the layers, the TNT lands on them before its fuse runs out.
	public static final int MIN_TNT_HEIGHT = (int) Math.ceil(TntBlast.fallDistance());
	public static final int MAX_TNT_HEIGHT = 384;

	/**
	 * Height of the TNT, when primed, above the top of the layers being dug
	 * (the TNT block's bottom), as {@link TntBlast#explosionHeight} takes it.
	 */
	public int tntHeight() {
		return tntY - (originY + 1);
	}

	/**
	 * Reads the obsidian prediction's part of the config's root object.
	 *
	 * @param warn receives a message for each part that is skipped
	 */
	public static ObsidianRiskSettings parse(JsonObject root, Consumer<String> warn) {
		JsonObject object = ConfigJson.object(root, KEY, warn);
		ConfigJson.warnUnknownKeys(object, KEYS, KEY, warn);
		boolean enabled = ConfigJson.bool(object, "enabled", DEFAULT.enabled, KEY, warn);
		int layersPerPass = ConfigJson.integer(object, "layers_per_pass", DEFAULT.layersPerPass, 1,
				MAX_LAYERS_PER_PASS, KEY, warn);
		int originY = ConfigJson.integer(object, "origin_y", DEFAULT.originY, MIN_Y, MAX_Y, KEY, warn);
		// The TNT's bounds follow the origin, so a lone origin_y keeps the TNT at the default height above it.
		int top = originY + 1;
		int tntY = ConfigJson.integer(object, "tnt_y", top + DEFAULT_TNT_HEIGHT, top + MIN_TNT_HEIGHT,
				top + MAX_TNT_HEIGHT, KEY, warn);
		return new ObsidianRiskSettings(enabled, layersPerPass, originY, tntY);
	}
}
