package com.panyaaa256.periscan.scan;

import java.util.List;

/**
 * Defaults of zone settings that both sides use: the client's settings, and
 * the server config's shared scans (see ServerConfig).
 */
public final class ZoneDefaults {
	/** The blocks the eater zone highlights: those the world eater's blast does not break, and kelp. */
	public static final List<String> EATER_BLOCKS = List.of(
			"minecraft:obsidian",
			"minecraft:ender_chest",
			"minecraft:vault",
			"minecraft:trial_spawner",
			"minecraft:reinforced_deepslate",
			"minecraft:kelp",
			"minecraft:kelp_plant");

	/** Whether the eater zone highlights waterlogged blocks. */
	public static final boolean EATER_WATERLOGGED = true;

	/** Whether waterlogged blocks a piston push destroys are left out of every zone. */
	public static final boolean WATERLOGGED_EXCLUDE_PUSH_DESTROY = true;

	private ZoneDefaults() {
	}
}
