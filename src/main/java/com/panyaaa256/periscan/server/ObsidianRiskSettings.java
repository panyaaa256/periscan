package com.panyaaa256.periscan.server;

import com.google.gson.JsonObject;
import com.panyaaa256.periscan.obsidian.TntBlast;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The obsidian prediction's part of the server config: whether the server
 * works it out for the players who ask, and the world eater it works it out
 * for. It is the server's, not the players': the prediction only exists on a
 * server with PeriScan, and what it costs the server depends on these values.
 *
 * <pre>
 * "obsidian_prediction": { "enabled": false, "layers_per_pass": 2, "origin_y": 63, "tnt_y": null }
 * </pre>
 *
 * <p>The TNT has no default once the prediction is on: where it is primed
 * depends on how the eater is built, and a prediction for some other eater's
 * TNT would mislead, so the template leaves {@code tnt_y} null. Without a
 * usable {@code tnt_y}, the scans that ask for the prediction are refused
 * (see {@link #error}).
 *
 * @param enabled       whether the server works the prediction out at all
 * @param layersPerPass layers the eater digs in one pass
 * @param originY       the highest layer of the eater's first pass
 * @param tntY          the Y of the block the eater's TNT is primed in, in
 *                      the first pass (the TNT's bottom). The eater lowers it
 *                      with its layers, so it stays the same height above them.
 *                      Means nothing when there is an error.
 * @param error         why the prediction cannot be worked out although it
 *                      is on (tnt_y not set or out of its range), or null
 */
public record ObsidianRiskSettings(boolean enabled, int layersPerPass, int originY, int tntY, String error) {
	// Where the TNT is taken to be while the prediction is off, which needs no tnt_y.
	private static final int DEFAULT_TNT_HEIGHT = 75;
	public static final ObsidianRiskSettings DEFAULT =
			new ObsidianRiskSettings(false, 2, 63, 63 + 1 + DEFAULT_TNT_HEIGHT, null);
	static final String KEY = "obsidian_prediction";
	private static final Set<String> KEYS = Set.of("enabled", "layers_per_pass", "origin_y", "tnt_y");
	// More layers per pass widen the margin of chunks each area needs, and so the memory it takes.
	public static final int MAX_LAYERS_PER_PASS = 8;
	// The highest and lowest Y a dimension can have.
	public static final int MIN_Y = -2032;
	public static final int MAX_Y = 2031;
	// Primed lower than this above the layers, the TNT lands on them before its fuse runs out.
	public static final int MIN_TNT_HEIGHT = (int) Math.ceil(TntBlast.fallDistance());
	// Primed higher than this above the layers, the blast breaks none of their
	// blocks, not even those with no resistance: the eater would dig nothing.
	public static final int MAX_TNT_HEIGHT = highestBreakingHeight();

	/**
	 * Height of the TNT, when primed, above the top of the layers being dug
	 * (the TNT block's bottom), as {@link TntBlast#explosionHeight} takes it.
	 */
	public int tntHeight() {
		return tntY - (originY + 1);
	}

	/** The highest TNT height from MIN_TNT_HEIGHT up whose blast still breaks blocks of no resistance in the top layer. */
	private static int highestBreakingHeight() {
		int height = MIN_TNT_HEIGHT;
		while (TntBlast.deepestLayer(TntBlast.explosionHeight(height + 1), 0.0F) >= 0) {
			height++;
		}
		return height;
	}

	/**
	 * Reads the obsidian prediction's part of the config's root object.
	 *
	 * @param warn receives a message for each part that is skipped, and for
	 *             the error, if any
	 */
	public static ObsidianRiskSettings parse(JsonObject root, Consumer<String> warn) {
		JsonObject object = ConfigJson.object(root, KEY, warn);
		ConfigJson.warnUnknownKeys(object, KEYS, KEY, warn);
		boolean enabled = ConfigJson.bool(object, "enabled", DEFAULT.enabled, KEY, warn);
		int layersPerPass = ConfigJson.integer(object, "layers_per_pass", DEFAULT.layersPerPass, 1,
				MAX_LAYERS_PER_PASS, KEY, warn);
		int originY = ConfigJson.integer(object, "origin_y", DEFAULT.originY, MIN_Y, MAX_Y, KEY, warn);
		// The TNT's range follows the origin, which keeps it within what a dimension can be.
		int top = originY + 1;
		List<String> problems = new ArrayList<>(1);
		Integer tntY = ConfigJson.optionalInteger(object, "tnt_y", top + MIN_TNT_HEIGHT, top + MAX_TNT_HEIGHT, KEY,
				problem -> problems.add(problem + " (" + MIN_TNT_HEIGHT + " to " + MAX_TNT_HEIGHT
						+ " blocks above the top of the origin_y layer)"));
		if (tntY != null) {
			return new ObsidianRiskSettings(enabled, layersPerPass, originY, tntY, null);
		}
		if (problems.isEmpty() && enabled) {
			problems.add(KEY + ".tnt_y is not set");
		}
		if (problems.isEmpty()) {
			return new ObsidianRiskSettings(false, layersPerPass, originY, top + DEFAULT_TNT_HEIGHT, null);
		}
		String error = problems.get(0);
		if (!enabled) {
			warn.accept(error + "; ignored while the prediction is off");
			return new ObsidianRiskSettings(false, layersPerPass, originY, top + DEFAULT_TNT_HEIGHT, null);
		}
		warn.accept(error + "; scans that ask for the obsidian prediction are refused until it is fixed");
		return new ObsidianRiskSettings(true, layersPerPass, originY, top + DEFAULT_TNT_HEIGHT, error);
	}
}
