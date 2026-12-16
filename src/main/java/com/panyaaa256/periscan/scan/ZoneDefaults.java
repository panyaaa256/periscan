package com.panyaaa256.periscan.scan;

import java.util.List;

/**
 * Defaults of zone settings that both sides use: the client's settings, and
 * the server config's shared scans (see ServerConfig).
 */
public final class ZoneDefaults {
	/** The blocks the eater zone highlights: those no TNT blast breaks, and kelp. */
	public static final List<String> EATER_BLOCKS = List.of(
			"#periscan:unblastable",
			"minecraft:kelp",
			"minecraft:kelp_plant");

	/** Whether the eater zone highlights waterlogged blocks. */
	public static final boolean EATER_WATERLOGGED = true;

	private ZoneDefaults() {
	}
}
