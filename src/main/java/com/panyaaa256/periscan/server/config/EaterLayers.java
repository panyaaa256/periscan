package com.panyaaa256.periscan.server.config;

import com.google.gson.JsonObject;

import java.util.function.Consumer;

/**
 * The layers of the world eater the server config is for: where its sweeper
 * clears the liquids, and how many layers it digs in one pass. They are in
 * the obsidian prediction's part of the config (see
 * {@link ObsidianPredictionConfig}), and are read whether or not the
 * prediction is on, for the addons that check the eater (see
 * {@link com.panyaaa256.periscan.api.PeriScanServer#eater}).
 *
 * @param sweeperY      the highest Y of the layers whose liquids the eater's
 *                      sweeper clears: the top layer of its first pass
 * @param layersPerPass layers the eater digs in one pass
 */
public record EaterLayers(int sweeperY, int layersPerPass) {
	public static final EaterLayers DEFAULT = new EaterLayers(63, 2);
	// More layers per pass widen the margin of chunks each area needs, and so the memory it takes.
	static final int MAX_LAYERS_PER_PASS = 8;
	// The highest and lowest Y a dimension can have.
	static final int MIN_Y = -2032;
	static final int MAX_Y = 2031;

	/**
	 * Reads the eater's layers from the obsidian prediction's object.
	 *
	 * @param warn receives a message for each value that is skipped
	 */
	static EaterLayers parse(JsonObject prediction, Consumer<String> warn) {
		String where = ObsidianPredictionConfig.KEY;
		int layersPerPass = ConfigJson.integer(prediction, "layers_per_pass", DEFAULT.layersPerPass, 1,
				MAX_LAYERS_PER_PASS, where, warn);
		int sweeperY = ConfigJson.integer(prediction, "sweeper_y", DEFAULT.sweeperY, MIN_Y, MAX_Y, where, warn);
		return new EaterLayers(sweeperY, layersPerPass);
	}
}
