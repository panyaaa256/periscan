package com.panyaaa256.periscan.server.config;

import com.google.gson.JsonObject;
import com.panyaaa256.periscan.network.TranslatableMessage;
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
 * "obsidian_prediction": { "enabled": false, "layers_per_pass": 2, "sweeper_y": 63, "tnt_y": null }
 * </pre>
 *
 * <p>The config is in one of three states: {@link Off}, {@link On} with a
 * usable eater, or {@link Invalid} when it is on without a usable
 * {@code tnt_y}. The TNT has no default: where it is primed depends on how the
 * eater is built, and a prediction for some other eater's TNT would mislead,
 * so the template leaves {@code tnt_y} null and the scans that ask for the
 * prediction go on without it until it is set.
 *
 * <p>The eater's layers, {@code layers_per_pass} and {@code sweeper_y}, are
 * also kept on their own, whatever the state (see {@link EaterLayers}).
 */
public sealed interface ObsidianPredictionConfig {
	/** The server does not work the prediction out. */
	ObsidianPredictionConfig OFF = new Off();

	String KEY = "obsidian_prediction";
	// Primed lower than this above the layers, the TNT lands on them before its fuse runs out.
	int MIN_TNT_HEIGHT = (int) Math.ceil(TntBlast.fallDistance());
	// Primed higher than this above the layers, the blast breaks none of their
	// blocks, not even those with no resistance: the eater would dig nothing.
	int MAX_TNT_HEIGHT = highestBreakingHeight();
	// Heights this far past either end are taken with a warning, not left invalid:
	// an eater built a little off still gets a prediction.
	int TNT_HEIGHT_LEEWAY = 5;

	/** The prediction is off. */
	record Off() implements ObsidianPredictionConfig {
	}

	/**
	 * The prediction is on, for this eater.
	 *
	 * @param layersPerPass layers the eater digs in one pass
	 * @param sweeperY      the highest Y of the layers whose liquids the
	 *                      eater's sweeper clears: the top layer of its first pass
	 * @param tntY          the Y of the block the eater's TNT is primed in, in
	 *                      the first pass (the TNT's bottom). The eater lowers it
	 *                      with its layers, so it stays the same height above them.
	 */
	record On(int layersPerPass, int sweeperY, int tntY) implements ObsidianPredictionConfig {
		/**
		 * Height of the TNT, when primed, above the top of the layers being dug
		 * (the TNT block's bottom), as {@link TntBlast#explosionHeight} takes it.
		 */
		public int tntHeight() {
			return tntY - (sweeperY + 1);
		}
	}

	/**
	 * The prediction is on, but cannot be worked out: tnt_y is not set or out
	 * of its range, leeway included.
	 *
	 * @param error  what is wrong, for the server's log (English)
	 * @param reason the same for the players whose scans go on without the
	 *               prediction, in their language
	 */
	record Invalid(String error, TranslatableMessage reason) implements ObsidianPredictionConfig {
	}

	/**
	 * The obsidian prediction's part of the config as read: the prediction's
	 * state, and the eater's layers, which are kept whatever the state.
	 */
	record Parsed(ObsidianPredictionConfig prediction, EaterLayers eater) {
	}

	/**
	 * Reads the obsidian prediction's part of the config's root object.
	 *
	 * @param warn receives a message for each part that is skipped, and for
	 *             the error, if any
	 */
	static Parsed parse(JsonObject root, Consumer<String> warn) {
		JsonObject object = ConfigJson.object(root, KEY, warn);
		ConfigJson.warnUnknownKeys(object, Set.of("enabled", "layers_per_pass", "sweeper_y", "tnt_y"), KEY, warn);
		boolean enabled = ConfigJson.bool(object, "enabled", false, KEY, warn);
		EaterLayers eater = EaterLayers.parse(object, warn);
		return new Parsed(state(object, enabled, eater, warn), eater);
	}

	/** The prediction's state, from its object and the eater's layers already read from it. */
	private static ObsidianPredictionConfig state(JsonObject object, boolean enabled, EaterLayers eater,
			Consumer<String> warn) {
		// The TNT's range follows the sweeper's layer, which keeps it within what a dimension can be.
		int top = eater.sweeperY() + 1;
		int lowest = MIN_TNT_HEIGHT - TNT_HEIGHT_LEEWAY;
		int highest = MAX_TNT_HEIGHT + TNT_HEIGHT_LEEWAY;
		List<Invalid> problems = new ArrayList<>(1);
		Integer tntY = ConfigJson.optionalInteger(object, "tnt_y", top + lowest, top + highest, KEY,
				problem -> problems.add(new Invalid(problem + " (" + lowest + " to " + highest
						+ " blocks above the top of the sweeper_y layer)",
						TranslatableMessage.of("periscan.msg.obsidian_risk.tnt_y_out_of_range",
								top + lowest, top + highest, lowest, highest))));
		if (tntY != null) {
			warnUnusualTnt(tntY - top, warn);
		}
		if (tntY == null && problems.isEmpty() && enabled) {
			problems.add(new Invalid(KEY + ".tnt_y is not set",
					TranslatableMessage.of("periscan.msg.obsidian_risk.tnt_y_not_set")));
		}
		if (!problems.isEmpty()) {
			Invalid invalid = problems.get(0);
			if (!enabled) {
				warn.accept(invalid.error() + "; ignored while the prediction is off");
				return OFF;
			}
			warn.accept(invalid.error() + "; scans go on without the obsidian prediction until it is fixed");
			return invalid;
		}
		return enabled ? new On(eater.layersPerPass(), eater.sweeperY(), tntY) : OFF;
	}

	/**
	 * Warns when the TNT's height, within the leeway, is outside the heights
	 * the eater works from.
	 */
	private static void warnUnusualTnt(int height, Consumer<String> warn) {
		String where = KEY + ".tnt_y is " + height + " blocks above the top of the sweeper_y layer, ";
		if (height < MIN_TNT_HEIGHT) {
			warn.accept(where + "below " + MIN_TNT_HEIGHT
					+ ": the TNT lands before it explodes, so it is taken as exploding where it lands");
		} else if (height > MAX_TNT_HEIGHT) {
			warn.accept(where + "above " + MAX_TNT_HEIGHT
					+ ": the blast reaches none of the layers, so it is taken as breaking no blocks");
		}
	}

	/** The highest TNT height from MIN_TNT_HEIGHT up whose blast still breaks blocks of no resistance in the top layer. */
	private static int highestBreakingHeight() {
		int height = (int) Math.ceil(TntBlast.fallDistance());
		while (TntBlast.deepestLayer(TntBlast.explosionHeight(height + 1), 0.0F) >= 0) {
			height++;
		}
		return height;
	}
}
