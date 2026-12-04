package com.panyaaa256.periscan.server.hook;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The "verify" part of the server config: which scenes compare a watched
 * profile's schematic with the world, and how many differences still pass.
 *
 * @param on  the scenes that start a verify; only scenes that {@link Scene#startsVerify()}
 * @param max the most of each count that passes; a count not listed is not limited
 */
public record VerifySettings(Set<Scene> on, Map<String, Integer> max) {
	/**
	 * The counts of a verify, in the order of the messages: missing and extra
	 * blocks, blocks of the wrong kind or state, and the sums of those.
	 */
	public static final List<String> COUNTS =
			List.of("missing", "extra", "wrong_block", "wrong_state", "wrong", "mismatches");

	/** Without "max": the world must match the schematic exactly. */
	public static final Map<String, Integer> EXACT = Map.of("mismatches", 0);

	/** Without "verify": nothing is verified. */
	public static final VerifySettings NONE = new VerifySettings(Set.of(), EXACT);

	/** Whether every count is at most its {@link #max} (a count the verify lacks is 0). */
	public boolean passes(Map<String, Integer> counts) {
		for (Map.Entry<String, Integer> limit : max.entrySet()) {
			if (counts.getOrDefault(limit.getKey(), 0) > limit.getValue()) {
				return false;
			}
		}
		return true;
	}
}
