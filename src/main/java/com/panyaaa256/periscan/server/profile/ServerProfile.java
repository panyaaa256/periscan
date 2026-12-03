package com.panyaaa256.periscan.server.profile;

import com.panyaaa256.periscan.persist.PeriProfile;

/**
 * A profile kept by the server: the perimeter itself, whether the server
 * watches it (TNT and obsidian; see the hook tasks), and the Syncmatica
 * placement the tasks verify for it.
 *
 * @param area      the perimeter, as the client stores it
 * @param watch     whether the server watches this profile. Off for new
 *                  profiles, as watching runs the configured commands.
 * @param schematic the name of the Syncmatica placement the tasks refer to as
 *                  {schematic}, or null when none is set
 */
public record ServerProfile(PeriProfile area, boolean watch, String schematic) {
	public String name() {
		return area.name();
	}

	public ServerProfile withWatch(boolean watch) {
		return new ServerProfile(area, watch, schematic);
	}

	public ServerProfile withSchematic(String schematic) {
		return new ServerProfile(area, watch, schematic);
	}
}
